"""Captures a real preview of the JARVIS interface (used by CI on Windows).

Starts the packaged JARVIS-Desktop.exe with a one-time token kept only in this
process, drives the interface in Microsoft Edge (or Chrome) at 1920x1080 and saves
PNG screenshots plus a WebM recording. Every state shown is triggered for real:
LISTENING uses the browser's fake test microphone, THINKING and EXECUTING come
from real commands, ALERT from a request the agent refuses.

Usage: python tools/capture_preview.py --exe PATH --out DIR [--port 8790] [--log-thumbs]
"""
from __future__ import annotations

import argparse
import base64
import io
import json
import os
import secrets
import shutil
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright

WIDTH, HEIGHT = 1920, 1080


def wait_ready(port: int, seconds: int = 90) -> None:
    deadline = time.time() + seconds
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/status", timeout=2) as response:
                if json.load(response).get("name") == "JARVIS Desktop Control":
                    return
        except Exception:
            time.sleep(0.5)
    raise SystemExit("Agent did not start")


def thumb_to_log(path: Path) -> None:
    """Prints a small JPEG of the screenshot as base64, so the CI log carries a viewable copy."""
    try:
        from PIL import Image
    except ImportError:
        return
    image = Image.open(path).convert("RGB")
    image.thumbnail((1280, 720))
    buffer = io.BytesIO()
    image.save(buffer, "JPEG", quality=70)
    data = base64.b64encode(buffer.getvalue()).decode()
    print(f"::group::THUMB {path.name}")
    print(f"THUMB-BEGIN {path.name}")
    for i in range(0, len(data), 4000):
        print(data[i:i + 4000])
    print(f"THUMB-END {path.name}")
    print("::endgroup::")


def launch_browser(playwright):
    args = ["--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream",
            "--hide-scrollbars", "--force-device-scale-factor=1"]
    for channel in ("msedge", "chrome"):
        try:
            return playwright.chromium.launch(channel=channel, headless=True, args=args), channel
        except Exception as error:  # channel not installed
            print(f"{channel} unavailable: {error}".splitlines()[0])
    raise SystemExit("No Edge or Chrome found for the preview")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--exe", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--port", type=int, default=8790)
    parser.add_argument("--log-thumbs", action="store_true")
    options = parser.parse_args()

    out = Path(options.out)
    out.mkdir(parents=True, exist_ok=True)
    token = secrets.token_hex(32)
    env = dict(os.environ, JARVIS_CONTROL_TOKEN=token, JARVIS_DESKTOP_PORT=str(options.port))
    agent = subprocess.Popen([options.exe], env=env)
    shots: list[Path] = []
    report: list[str] = []
    try:
        wait_ready(options.port)
        url = f"http://127.0.0.1:{options.port}/"
        with sync_playwright() as playwright:
            browser, channel = launch_browser(playwright)
            print(f"Browser: {channel}")
            context = browser.new_context(viewport={"width": WIDTH, "height": HEIGHT}, device_scale_factor=1)
            context.grant_permissions(["microphone"], origin=url.rstrip("/"))
            page = context.new_page()
            errors: list[str] = []
            page.on("pageerror", lambda error: errors.append(str(error)))
            console_errors: list[str] = []
            page.on("console", lambda message: console_errors.append(message.text) if message.type == "error" else None)

            def shot(name: str, note: str = "") -> None:
                started = time.time()
                path = out / f"{name}.png"
                # Software rendering on CI runners can be slow: allow 90 s and one retry.
                for attempt in (1, 2):
                    try:
                        page.screenshot(path=str(path), animations="allow", timeout=90_000)
                        break
                    except Exception as error:
                        if attempt == 2:
                            raise
                        print(f"{path.name}: screenshot retry after {str(error).splitlines()[0]}", flush=True)
                state = page.get_attribute("#hud", "data-state")
                shots.append(path)
                report.append(f"{path.name}: state after shot={state} ({time.time() - started:.1f} s) {note}".strip())
                print(report[-1], flush=True)
                (out / "preview-report.txt").write_text("\n".join(report), encoding="utf-8")
                if options.log_thumbs:
                    thumb_to_log(path)

            def command(text: str) -> None:
                page.fill("#cmd", text)
                page.press("#cmd", "Enter")

            def wait_state(state: str, timeout: float = 4.0) -> bool:
                try:
                    page.wait_for_selector(f"#hud[data-state='{state}']", state="attached", timeout=timeout * 1000)
                    return True
                except Exception:
                    print(f"state {state} not seen within {timeout} s", flush=True)
                    return False

            page.goto(url)
            page.wait_for_selector("#boot.done", state="attached", timeout=20000)
            time.sleep(1.2)
            shot("01-inicio-autorizacao", "boot finished, waiting for the key")

            page.fill("#token", token)
            page.click("#btn-connect")
            page.wait_for_selector("#hud[data-auth='yes']", timeout=10000)
            time.sleep(4.5)   # telemetry fills in
            shot("02-standby", "authorized, idle")

            # THINKING: a real command interpreted locally (help)
            command("ajuda")
            wait_state("thinking", 3)
            shot("03-thinking", "after the 'ajuda' command")
            time.sleep(1.5)

            # EXECUTING: a real scroll on the CI desktop
            command("rolar para baixo 1")
            wait_state("executing", 4)
            shot("04-executing", "after 'rolar para baixo 1'")
            time.sleep(1.5)

            # LISTENING: the browser's fake test microphone feeds the real waveform
            page.click("#btn-mic")
            wait_state("listening", 5)
            time.sleep(1.6)
            shot("05-listening", "browser test microphone (CI has no real microphone)")
            page.click("#btn-mic")
            time.sleep(1.0)

            # ALERT: the agent refuses a click outside the screen
            page.click(".node[data-module='visao']")
            page.wait_for_selector(".win", timeout=5000)
            page.click("text=CAPTURAR TELA")
            page.wait_for_selector("#screen-img:not([hidden])", timeout=15000)
            time.sleep(1.0)
            shot("06-modulo-visao", "real screen capture of the CI desktop")
            page.fill("input[aria-label='Posição X']", "99999")
            page.fill("input[aria-label='Posição Y']", "99999")
            page.click("button:text-is('CLICAR EM X, Y')")
            wait_state("alert", 6)
            page.keyboard.press("Escape")
            shot("07-alert", "agent refused a click outside the screen")
            time.sleep(4.5)

            for module, name in [("arquivos", "08-modulo-arquivos"), ("controle", "09-modulo-controle"),
                                 ("programas", "10-modulo-programas"), ("sessao", "11-modulo-sessao"),
                                 ("ajustes", "12-modulo-ajustes")]:
                page.click(f".node[data-module='{module}']")
                page.wait_for_selector(".win:not(.closing)", timeout=5000)
                time.sleep(1.4)
                shot(name)
                page.keyboard.press("Escape")
                time.sleep(0.6)

            for theme, name in [("MÉDIO", "13-tema-medio"), ("CLARO", "14-tema-claro"), ("ESCURO", None)]:
                page.click(".node[data-module='ajustes']")
                page.wait_for_selector(".win:not(.closing)", timeout=5000)
                page.click(f".win .seg button:text-is('{theme}')")
                page.keyboard.press("Escape")
                time.sleep(1.4)
                if name:
                    shot(name)

            context.close()

            # Short recording of the animated core (smaller size keeps encoding fast on CI).
            # The recording is optional: a failure here never fails the check.
            video_context = None
            try:
                video_context = browser.new_context(viewport={"width": 1280, "height": 720}, device_scale_factor=1,
                                                    record_video_dir=str(out / "video"),
                                                    record_video_size={"width": 1280, "height": 720})
                video_page = video_context.new_page()
                video_page.goto(url, wait_until="domcontentloaded", timeout=60000)
                video_page.wait_for_selector("#boot.done", state="attached", timeout=30000)
                video_page.fill("#token", token)
                video_page.click("#btn-connect")
                video_page.wait_for_selector("#hud[data-auth='yes']", timeout=15000)
                time.sleep(6)
                video_page.fill("#cmd", "rolar para baixo 1")
                video_page.press("#cmd", "Enter")
                time.sleep(4)
            except Exception as error:
                print(f"video not recorded: {error}".splitlines()[0], flush=True)
            finally:
                if video_context is not None:
                    try:
                        video_context.close()
                    except Exception as error:
                        print(f"video context not closed: {error}".splitlines()[0], flush=True)
            browser.close()
            if errors:
                print("Page errors:")
                for error in errors:
                    print("  " + error)
            if console_errors:
                print("Console messages (expected refusals such as 422 are listed, not failures):")
                for message in console_errors:
                    print("  " + message)
            (out / "preview-report.txt").write_text("\n".join(report + ["", "page errors: %d" % len(errors)] + errors
                                                              + ["", "console errors: %d" % len(console_errors)] + console_errors),
                                                    encoding="utf-8")
            videos = list((out / "video").glob("*.webm"))
            if videos:
                try:
                    shutil.copyfile(videos[0], out / "jarvis-interface.webm")
                except OSError as error:
                    print(f"video not copied: {error}", flush=True)
        return 1 if errors else 0
    finally:
        try:
            request = urllib.request.Request(f"http://127.0.0.1:{options.port}/shutdown", method="POST",
                                             headers={"X-Jarvis-Token": token})
            urllib.request.urlopen(request, timeout=5).read()
        except Exception:
            pass
        try:
            agent.wait(20)
        except subprocess.TimeoutExpired:
            agent.kill()


if __name__ == "__main__":
    sys.exit(main())
