"""JARVIS Desktop Control - local-only Windows prototype.

This service deliberately binds to 127.0.0.1. It does not expose remote control
on the network. Set JARVIS_CONTROL_TOKEN before starting it.
"""
from __future__ import annotations

import io
import os
import secrets
import subprocess
import webbrowser
from urllib.parse import urlsplit
from pathlib import Path
from typing import Literal

import mss
import pyautogui
from fastapi import FastAPI, Header, HTTPException, Response
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field

HOST = "127.0.0.1"
PORT = int(os.getenv("JARVIS_DESKTOP_PORT", "8765"))
TOKEN = os.getenv("JARVIS_CONTROL_TOKEN", "")

app = FastAPI(title="JARVIS Desktop Control", version="0.1.0")
pyautogui.FAILSAFE = True
pyautogui.PAUSE = 0.15

class PointAction(BaseModel):
    x: int = Field(ge=0)
    y: int = Field(ge=0)
    button: Literal["left", "right", "middle"] = "left"

class ItemAction(BaseModel):
    path: str = Field(min_length=1, max_length=1000)

class DirectoryAction(BaseModel):
    path: str = Field(default=".", max_length=1000)

class UrlAction(BaseModel):
    url: str = Field(min_length=8, max_length=2048)

class LaunchAction(BaseModel):
    app: Literal["notepad", "calculator", "explorer"]

class ScrollAction(BaseModel):
    clicks: int = Field(ge=-20, le=20)

class TypeAction(BaseModel):
    text: str = Field(min_length=1, max_length=2000)

class HotkeyAction(BaseModel):
    keys: list[str] = Field(min_length=1, max_length=4)

ALLOWED_KEYS = {
    "enter", "tab", "esc", "space", "backspace", "delete",
    "up", "down", "left", "right", "home", "end", "pageup", "pagedown",
    "ctrl", "alt", "shift", "win", "c", "v", "x", "a", "s", "z", "y",
    "f2", "f5"
}

def authorize(token: str | None) -> None:
    if not TOKEN:
        raise HTTPException(status_code=503, detail="Configure JARVIS_CONTROL_TOKEN before use.")
    if not token or not secrets.compare_digest(token, TOKEN):
        raise HTTPException(status_code=401, detail="Unauthorized")

@app.get("/")
def dashboard():
    return FileResponse(Path(__file__).with_name("dashboard.html"))

@app.get("/status")
def status():
    return {"name": "JARVIS Desktop Control", "version": "0.1.0",
            "host": HOST, "port": PORT, "authenticated": bool(TOKEN),
            "failsafe": True, "scope": "local computer only"}

@app.get("/screen")
def screen(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    with mss.mss() as capture:
        monitor = capture.monitors[1]
        shot = capture.grab(monitor)
        from PIL import Image
        image = Image.frombytes("RGB", shot.size, shot.rgb)
        output = io.BytesIO()
        image.save(output, format="JPEG", quality=80)
    return Response(content=output.getvalue(), media_type="image/jpeg",
                    headers={"Cache-Control": "no-store"})

@app.post("/click")
def click(action: PointAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    width, height = pyautogui.size()
    if action.x >= width or action.y >= height:
        raise HTTPException(status_code=422, detail="Coordinates are outside the screen.")
    pyautogui.click(action.x, action.y, button=action.button)
    return {"ok": True, "action": "click", "x": action.x, "y": action.y}

@app.post("/type")
def type_text(action: TypeAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    pyautogui.write(action.text, interval=0.01)
    return {"ok": True, "action": "type", "characters": len(action.text)}

@app.post("/hotkey")
def hotkey(action: HotkeyAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    keys = [key.lower() for key in action.keys]
    if any(key not in ALLOWED_KEYS for key in keys):
        raise HTTPException(status_code=422, detail="Hotkey contains a key not in the allowlist.")
    pyautogui.hotkey(*keys)
    return {"ok": True, "action": "hotkey", "keys": keys}

@app.post("/open-item")
def open_item(action: ItemAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    home = Path.home().resolve()
    target = (home / action.path).resolve()
    if not target.is_relative_to(home):
        raise HTTPException(status_code=403, detail="Item is outside the user home folder.")
    if not target.exists():
        raise HTTPException(status_code=404, detail="Item not found.")
    if not target.is_dir() and target.suffix.lower() not in {
        ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
        ".txt", ".md", ".csv", ".png", ".jpg", ".jpeg", ".webp",
        ".mp3", ".wav", ".mp4"
    }:
        raise HTTPException(status_code=415, detail="This file type is not allowed to open through JARVIS.")
    try:
        os.startfile(str(target))
    except (OSError, AttributeError) as error:
        raise HTTPException(status_code=500, detail=f"Could not open item: {error}") from error
    return {"ok": True, "action": "open-item", "name": target.name}

@app.post("/list-dir")
def list_directory(action: DirectoryAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    home = Path.home().resolve()
    target = (home / action.path).resolve()
    if not target.is_relative_to(home):
        raise HTTPException(status_code=403, detail="Directory is outside the user home folder.")
    if not target.exists() or not target.is_dir():
        raise HTTPException(status_code=404, detail="Directory not found.")
    entries = []
    try:
        for child in sorted(target.iterdir(), key=lambda item: (not item.is_dir(), item.name.lower())):
            if child.name.startswith("."):
                continue
            entries.append({"name": child.name, "kind": "folder" if child.is_dir() else "file"})
            if len(entries) >= 200:
                break
    except OSError as error:
        raise HTTPException(status_code=403, detail=f"Cannot list directory: {error}") from error
    return {"ok": True, "path": str(target.relative_to(home)) or ".", "entries": entries}

@app.post("/open-url")
def open_url(action: UrlAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    parsed = urlsplit(action.url)
    if parsed.scheme not in {"http", "https"} or not parsed.hostname:
        raise HTTPException(status_code=422, detail="Only valid http/https URLs are allowed.")
    opened = webbrowser.open(action.url, new=2, autoraise=True)
    if not opened:
        raise HTTPException(status_code=500, detail="The default browser could not be opened.")
    return {"ok": True, "action": "open-url", "host": parsed.hostname}

@app.post("/open-app")
def open_app(action: LaunchAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    commands = {
        "notepad": ["notepad.exe"],
        "calculator": ["calc.exe"],
        "explorer": ["explorer.exe"],
    }
    try:
        subprocess.Popen(commands[action.app], shell=False)
    except OSError as error:
        raise HTTPException(status_code=500, detail=f"Could not open {action.app}: {error}") from error
    return {"ok": True, "action": "open-app", "app": action.app}

@app.post("/scroll")
def scroll(action: ScrollAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    pyautogui.scroll(action.clicks)
    return {"ok": True, "action": "scroll", "clicks": action.clicks}

@app.post("/move")
def move(action: PointAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    width, height = pyautogui.size()
    if action.x >= width or action.y >= height:
        raise HTTPException(status_code=422, detail="Coordinates are outside the screen.")
    pyautogui.moveTo(action.x, action.y)
    return {"ok": True, "action": "move", "x": action.x, "y": action.y}

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host=HOST, port=PORT, access_log=False)
