"""Tira fotos reais do caminho até a chave do Gemini (usado pelo CI no Linux).

Sobe o agente a partir do código, com um token de uso único e um cofre de teste
vazio, abre a interface no Chromium e salva três imagens: a tela principal com o
botão DESENVOLVEDOR RMD, a área do Desenvolvedor pedindo a senha e a área já
aberta com CHAVE DO GEMINI, GUARDAR CHAVE e TESTAR. A senha digitada é a inicial
de fábrica, num cofre descartável; ela nunca aparece nas imagens nem no log.

Uso: python tools/preview_developer.py --out DIR [--port 8791]
"""
from __future__ import annotations

import argparse
import os
import secrets
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright

AGENT = Path(__file__).resolve().parents[1]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True)
    parser.add_argument("--port", type=int, default=8791)
    options = parser.parse_args()
    out = Path(options.out)
    out.mkdir(parents=True, exist_ok=True)
    token = secrets.token_hex(32)
    data = tempfile.mkdtemp(prefix="jarvis-preview-")
    env = dict(os.environ, JARVIS_CONTROL_TOKEN=token, JARVIS_DESKTOP_PORT=str(options.port),
               JARVIS_COFRE_TESTE="1", JARVIS_DATA_DIR=data)
    agent = subprocess.Popen([sys.executable, "main.py"], cwd=AGENT, env=env)
    try:
        for _ in range(120):
            try:
                urllib.request.urlopen(f"http://127.0.0.1:{options.port}/status", timeout=2)
                break
            except Exception:
                time.sleep(0.5)
        with sync_playwright() as p:
            browser = p.chromium.launch(args=["--hide-scrollbars"])
            page = browser.new_page(viewport={"width": 1920, "height": 1080})
            errors: list[str] = []
            page.on("pageerror", lambda e: errors.append(str(e)))
            page.goto(f"http://127.0.0.1:{options.port}/")
            page.fill("#token", token)
            page.click("#btn-connect")
            page.wait_for_selector("#btn-dev", state="visible", timeout=30_000)
            time.sleep(4)
            page.screenshot(path=str(out / "01-tela-principal.png"), timeout=90_000)
            page.click("#btn-dev")
            page.wait_for_selector("input[aria-label='Senha do Desenvolvedor RMD']", timeout=15_000)
            time.sleep(1.5)
            page.screenshot(path=str(out / "02-senha-desenvolvedor.png"), timeout=90_000)
            page.fill("input[aria-label='Senha do Desenvolvedor RMD']", "1234")
            page.keyboard.press("Enter")
            page.wait_for_selector("input[aria-label='Chave do Gemini']", timeout=15_000)
            time.sleep(1.5)
            page.screenshot(path=str(out / "03-chave-gemini.png"), timeout=90_000)
            buttons = page.locator("button").all_inner_texts()
            for wanted in ("GUARDAR CHAVE", "TESTAR"):
                if not any(wanted in b for b in buttons):
                    raise SystemExit(f"Botão {wanted} não apareceu")
            # Segunda vez: sai, fecha, abre de novo pelo botão, erra a senha e entra de novo.
            page.click("text=SAIR DO DESENVOLVEDOR RMD")
            page.wait_for_selector("input[aria-label='Senha do Desenvolvedor RMD']", timeout=15_000)
            page.keyboard.press("Escape")
            time.sleep(0.6)
            page.click("#btn-dev")
            senha = "input[aria-label='Senha do Desenvolvedor RMD']"
            page.wait_for_selector(senha, timeout=15_000)
            if page.input_value(senha):
                raise SystemExit("O campo da senha veio preenchido sozinho")
            page.fill(senha, "0000")
            page.keyboard.press("Enter")
            page.wait_for_selector("text=Senha incorreta.", timeout=15_000)
            time.sleep(1)
            page.screenshot(path=str(out / "04-senha-errada.png"), timeout=90_000)
            page.fill(senha, "1234")
            page.keyboard.press("Enter")
            page.wait_for_selector("input[aria-label='Chave do Gemini']", timeout=15_000)
            print("Segunda entrada no Desenvolvedor RMD: OK")
            body = page.inner_text("body")
            if "1234" in body:
                raise SystemExit("A senha apareceu na tela")
            print("Erros da página:", errors or "nenhum")
            browser.close()
            return 1 if errors else 0
    finally:
        agent.terminate()


if __name__ == "__main__":
    raise SystemExit(main())
