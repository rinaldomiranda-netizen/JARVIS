"""JARVIS Desktop Control - local-only Windows agent.

This service deliberately binds to 127.0.0.1. It does not expose remote control
on the network. Start it with Iniciar-JARVIS.cmd, which generates a one-time
JARVIS_CONTROL_TOKEN for this process only.
"""
from __future__ import annotations

import ctypes
import io
import os
import secrets
import subprocess
import sys
import time
import webbrowser
from pathlib import Path
from typing import Literal
from urllib.parse import urlsplit

import mss
import psutil
import pyautogui
from fastapi import BackgroundTasks, FastAPI, Header, HTTPException, Request, Response
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel, Field
from starlette.middleware.trustedhost import TrustedHostMiddleware

APP_NAME = "JARVIS Desktop Control"
APP_VERSION = "0.3.0"
HOST = "127.0.0.1"
PORT = int(os.getenv("JARVIS_DESKTOP_PORT", "8765"))
TOKEN = os.getenv("JARVIS_CONTROL_TOKEN", "")
MIN_RECOMMENDED_TOKEN_LENGTH = 32

# When packaged by PyInstaller (--onefile), bundled data lives in sys._MEIPASS.
BASE_DIR = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
DASHBOARD_FILE = BASE_DIR / "dashboard.html"
UI_DIR = BASE_DIR / "ui"
# Only these file types are served from the interface folder.
UI_MEDIA_TYPES = {
    ".css": "text/css; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".svg": "image/svg+xml",
    ".woff2": "font/woff2",
    ".ttf": "font/ttf",
    ".txt": "text/plain; charset=utf-8",
}
STARTED_AT = time.time()

app = FastAPI(title=APP_NAME, version=APP_VERSION, docs_url=None, redoc_url=None, openapi_url=None)
# Only answer requests addressed to this computer (protects against DNS rebinding).
app.add_middleware(TrustedHostMiddleware, allowed_hosts=["127.0.0.1", "localhost"])
app.state.server = None

pyautogui.FAILSAFE = True
pyautogui.PAUSE = 0.15

FailSafeException = getattr(pyautogui, "FailSafeException", RuntimeError)


class PointAction(BaseModel):
    x: int = Field(ge=0)
    y: int = Field(ge=0)
    button: Literal["left", "right", "middle"] = "left"
    clicks: int = Field(default=1, ge=1, le=2)


class ItemAction(BaseModel):
    path: str = Field(min_length=1, max_length=1000)


class DirectoryAction(BaseModel):
    path: str = Field(default=".", max_length=1000)


class UrlAction(BaseModel):
    url: str = Field(min_length=8, max_length=2048)


class LaunchAction(BaseModel):
    app: Literal["notepad", "calculator", "explorer", "paint", "word", "excel", "powerpoint"]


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
    "d", "e", "f", "n", "p", "t",
    "f2", "f5", "f11",
}

# Programs started directly by executable name (no shell).
DIRECT_APPS = {
    "notepad": ["notepad.exe"],
    "calculator": ["calc.exe"],
    "explorer": ["explorer.exe"],
    "paint": ["mspaint.exe"],
}
# Office programs are resolved by Windows through the registered App Paths.
REGISTERED_APPS = {
    "word": "winword.exe",
    "excel": "excel.exe",
    "powerpoint": "powerpnt.exe",
}

ALLOWED_OPEN_EXTENSIONS = {
    ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
    ".txt", ".md", ".csv", ".png", ".jpg", ".jpeg", ".webp",
    ".mp3", ".wav", ".mp4",
}

SECURITY_HEADERS = {
    "Cache-Control": "no-store",
    "X-Frame-Options": "DENY",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "Content-Security-Policy": (
        "default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline'; "
        "script-src 'self'; font-src 'self'; media-src 'self' blob:; connect-src 'self'; "
        "object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
    ),
    # The microphone is only used locally to draw the voice waveform; nothing is recorded.
    "Permissions-Policy": "microphone=(self), camera=(), geolocation=(), payment=(), usb=()",
}


def authorize(token: str | None) -> None:
    if not TOKEN:
        raise HTTPException(status_code=503, detail="Token de controle não configurado. Inicie o JARVIS pelo Iniciar-JARVIS.cmd.")
    if not token or not secrets.compare_digest(token.encode("utf-8"), TOKEN.encode("utf-8")):
        raise HTTPException(status_code=401, detail="Token inválido ou ausente.")


def user_home() -> Path:
    return Path.home().resolve()


def resolve_inside_home(raw_path: str, what: str) -> tuple[Path, Path]:
    home = user_home()
    target = (home / raw_path).resolve()
    if not target.is_relative_to(home):
        raise HTTPException(status_code=403, detail=f"{what} fora da pasta do usuário não é permitido.")
    return home, target


@app.exception_handler(FailSafeException)
def failsafe_triggered(_request: Request, _error: Exception):
    return JSONResponse(
        status_code=423,
        content={"detail": "Failsafe acionado: o ponteiro está no canto superior esquerdo. Mova o mouse e tente de novo."},
    )


# ---------------------------------------------------------------------------
# Unicode typing for Windows (SendInput + KEYEVENTF_UNICODE).
# pyautogui.write() skips characters such as "ç", "ã" and "é", so on Windows the
# agent sends each character as a Unicode keystroke instead.
# ---------------------------------------------------------------------------
INPUT_KEYBOARD = 1
KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_UNICODE = 0x0004
VK_RETURN = 0x0D
VK_TAB = 0x09
ULONG_PTR = ctypes.c_size_t


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [
        ("dx", ctypes.c_int32), ("dy", ctypes.c_int32), ("mouseData", ctypes.c_uint32),
        ("dwFlags", ctypes.c_uint32), ("time", ctypes.c_uint32), ("dwExtraInfo", ULONG_PTR),
    ]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [
        ("wVk", ctypes.c_uint16), ("wScan", ctypes.c_uint16), ("dwFlags", ctypes.c_uint32),
        ("time", ctypes.c_uint32), ("dwExtraInfo", ULONG_PTR),
    ]


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [("uMsg", ctypes.c_uint32), ("wParamL", ctypes.c_uint16), ("wParamH", ctypes.c_uint16)]


class _INPUTUNION(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", ctypes.c_uint32), ("union", _INPUTUNION)]


def keyboard_events_for(char: str) -> list[tuple[int, int, int]]:
    """Return (virtual key, scan code, flags) events for one character."""
    if char == "\n":
        return [(VK_RETURN, 0, 0), (VK_RETURN, 0, KEYEVENTF_KEYUP)]
    if char == "\t":
        return [(VK_TAB, 0, 0), (VK_TAB, 0, KEYEVENTF_KEYUP)]
    events = []
    data = char.encode("utf-16-le")
    for index in range(0, len(data), 2):
        unit = int.from_bytes(data[index:index + 2], "little")
        events.append((0, unit, KEYEVENTF_UNICODE))
        events.append((0, unit, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP))
    return events


def _send_windows_unicode(text: str) -> None:
    user32 = ctypes.WinDLL("user32", use_last_error=True)
    user32.SendInput.argtypes = (ctypes.c_uint, ctypes.POINTER(INPUT), ctypes.c_int)
    user32.SendInput.restype = ctypes.c_uint
    for char in text:
        pyautogui.failSafeCheck()
        events = keyboard_events_for(char)
        batch = (INPUT * len(events))()
        for slot, (vk, scan, flags) in zip(batch, events):
            slot.type = INPUT_KEYBOARD
            slot.union.ki = KEYBDINPUT(vk, scan, flags, 0, 0)
        sent = user32.SendInput(len(events), batch, ctypes.sizeof(INPUT))
        if sent != len(events):
            raise OSError(ctypes.get_last_error(), "SendInput bloqueado pelo Windows")
        time.sleep(0.008)


def type_unicode_text(text: str) -> None:
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    if sys.platform == "win32":
        _send_windows_unicode(text)
    else:
        pyautogui.write(text, interval=0.01)


# ---------------------------------------------------------------------------
# Routes
# ---------------------------------------------------------------------------
@app.get("/")
def dashboard():
    if not DASHBOARD_FILE.exists():
        raise HTTPException(status_code=500, detail="Painel não encontrado no pacote do JARVIS.")
    return FileResponse(DASHBOARD_FILE, media_type="text/html", headers=SECURITY_HEADERS)


@app.get("/ui/{asset_path:path}")
def interface_asset(asset_path: str):
    """Serves the interface files (styles, scripts, fonts) bundled with the agent."""
    root = UI_DIR.resolve()
    candidate = (root / asset_path).resolve()
    if root != candidate and root not in candidate.parents:
        raise HTTPException(status_code=404, detail="Arquivo da interface não encontrado.")
    media_type = UI_MEDIA_TYPES.get(candidate.suffix.lower())
    if media_type is None or not candidate.is_file():
        raise HTTPException(status_code=404, detail="Arquivo da interface não encontrado.")
    return FileResponse(candidate, media_type=media_type, headers=SECURITY_HEADERS)


@app.get("/status")
def status():
    return {"name": APP_NAME, "version": APP_VERSION,
            "host": HOST, "port": PORT, "authenticated": bool(TOKEN),
            "token_configured": bool(TOKEN),
            "failsafe": True, "scope": "local computer only"}


@app.get("/session")
def session(x_jarvis_token: str | None = Header(default=None)):
    """Confirms the token and returns what the dashboard needs to start."""
    authorize(x_jarvis_token)
    width, height = pyautogui.size()
    return {"ok": True, "version": APP_VERSION, "screen": {"width": width, "height": height},
            "apps": sorted([*DIRECT_APPS, *REGISTERED_APPS]), "keys": sorted(ALLOWED_KEYS),
            "open_extensions": sorted(ALLOWED_OPEN_EXTENSIONS)}


def _disk_usage_percent(path: Path) -> float | None:
    try:
        return round(psutil.disk_usage(str(path)).percent, 1)
    except OSError:
        return None


@app.get("/telemetry")
def telemetry(x_jarvis_token: str | None = Header(default=None)):
    """Real readings of this computer for the interface's system panel."""
    authorize(x_jarvis_token)
    memory = psutil.virtual_memory()
    network = psutil.net_io_counters()
    try:
        cores = psutil.cpu_percent(interval=None, percpu=True)
    except Exception:  # some sandboxes hide per-core counters
        cores = []
    return {
        "time": time.time(),
        "cpu": {"percent": psutil.cpu_percent(interval=None), "cores": cores,
                "count": psutil.cpu_count(logical=True) or len(cores) or 1},
        "memory": {"percent": round(memory.percent, 1), "used": memory.used, "total": memory.total},
        "disk": {"percent": _disk_usage_percent(user_home())},
        "network": {"sent": network.bytes_sent, "received": network.bytes_recv},
        "uptime": {"system": max(0, int(time.time() - psutil.boot_time())),
                   "agent": max(0, int(time.time() - STARTED_AT))},
    }


@app.get("/screen")
def screen(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    try:
        with mss.mss() as capture:
            monitor = capture.monitors[1]
            shot = capture.grab(monitor)
            from PIL import Image
            image = Image.frombytes("RGB", shot.size, shot.rgb)
            output = io.BytesIO()
            image.save(output, format="JPEG", quality=80)
    except Exception as error:  # mss raises its own error types
        raise HTTPException(status_code=500, detail=f"Não foi possível capturar a tela: {error}") from error
    return Response(content=output.getvalue(), media_type="image/jpeg",
                    headers={"Cache-Control": "no-store"})


@app.post("/click")
def click(action: PointAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    width, height = pyautogui.size()
    if action.x >= width or action.y >= height:
        raise HTTPException(status_code=422, detail="Coordenadas fora da tela.")
    pyautogui.click(action.x, action.y, clicks=action.clicks, button=action.button)
    return {"ok": True, "action": "click", "x": action.x, "y": action.y,
            "button": action.button, "clicks": action.clicks}


@app.post("/type")
def type_text(action: TypeAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    try:
        type_unicode_text(action.text)
    except OSError as error:
        raise HTTPException(status_code=500, detail=f"Digitação não executada: {error}") from error
    return {"ok": True, "action": "type", "characters": len(action.text)}


@app.post("/hotkey")
def hotkey(action: HotkeyAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    keys = [key.lower() for key in action.keys]
    if any(key not in ALLOWED_KEYS for key in keys):
        raise HTTPException(status_code=422, detail="O atalho contém uma tecla fora da lista permitida.")
    pyautogui.hotkey(*keys)
    return {"ok": True, "action": "hotkey", "keys": keys}


@app.post("/open-item")
def open_item(action: ItemAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    _home, target = resolve_inside_home(action.path, "Item")
    if not target.exists():
        raise HTTPException(status_code=404, detail="Item não encontrado.")
    if not target.is_dir() and target.suffix.lower() not in ALLOWED_OPEN_EXTENSIONS:
        raise HTTPException(status_code=415, detail="Este tipo de arquivo não pode ser aberto pelo JARVIS.")
    try:
        os.startfile(str(target))
    except (OSError, AttributeError) as error:
        raise HTTPException(status_code=500, detail=f"Não foi possível abrir o item: {error}") from error
    return {"ok": True, "action": "open-item", "name": target.name}


@app.post("/list-dir")
def list_directory(action: DirectoryAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    home, target = resolve_inside_home(action.path or ".", "Pasta")
    if not target.exists() or not target.is_dir():
        raise HTTPException(status_code=404, detail="Pasta não encontrada.")
    entries = []
    try:
        for child in sorted(target.iterdir(), key=lambda item: (not item.is_dir(), item.name.lower())):
            if child.name.startswith("."):
                continue
            is_dir = child.is_dir()
            entries.append({
                "name": child.name,
                "kind": "folder" if is_dir else "file",
                "openable": is_dir or child.suffix.lower() in ALLOWED_OPEN_EXTENSIONS,
            })
            if len(entries) >= 200:
                break
    except OSError as error:
        raise HTTPException(status_code=403, detail=f"Não foi possível listar a pasta: {error}") from error
    relative = target.relative_to(home).as_posix() or "."
    parent = None if target == home else (target.parent.relative_to(home).as_posix() or ".")
    return {"ok": True, "path": relative, "parent": parent, "entries": entries}


@app.post("/open-url")
def open_url(action: UrlAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    parsed = urlsplit(action.url)
    if parsed.scheme not in {"http", "https"} or not parsed.hostname:
        raise HTTPException(status_code=422, detail="Somente endereços http/https válidos são permitidos.")
    opened = webbrowser.open(action.url, new=2, autoraise=True)
    if not opened:
        raise HTTPException(status_code=500, detail="Não foi possível abrir o navegador padrão.")
    return {"ok": True, "action": "open-url", "host": parsed.hostname}


@app.post("/open-app")
def open_app(action: LaunchAction, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    try:
        if action.app in DIRECT_APPS:
            subprocess.Popen(DIRECT_APPS[action.app], shell=False)
        else:
            system_dir = Path(os.environ.get("SystemRoot", r"C:\Windows")) / "System32"
            os.startfile(REGISTERED_APPS[action.app], cwd=str(system_dir))
    except FileNotFoundError as error:
        raise HTTPException(status_code=404, detail=f"Programa não encontrado neste computador: {action.app}") from error
    except (OSError, AttributeError) as error:
        raise HTTPException(status_code=500, detail=f"Não foi possível abrir {action.app}: {error}") from error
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
        raise HTTPException(status_code=422, detail="Coordenadas fora da tela.")
    pyautogui.moveTo(action.x, action.y)
    return {"ok": True, "action": "move", "x": action.x, "y": action.y}


def _request_exit(server) -> None:
    time.sleep(0.2)
    server.should_exit = True


@app.post("/shutdown")
def shutdown(background: BackgroundTasks, x_jarvis_token: str | None = Header(default=None)):
    """Stops the agent. Used by the dashboard and by Iniciar-JARVIS.ps1."""
    authorize(x_jarvis_token)
    server = app.state.server
    if server is None:
        raise HTTPException(status_code=409, detail="O encerramento remoto só funciona com o JARVIS iniciado pelo executável.")
    background.add_task(_request_exit, server)
    return {"ok": True, "action": "shutdown"}


def _pause_if_interactive() -> None:
    try:
        if sys.stdin and sys.stdin.isatty():
            input("Pressione Enter para fechar...")
    except (EOFError, OSError):
        pass


def run() -> int:
    if not TOKEN:
        print("JARVIS Desktop: nenhum token de controle foi definido.")
        print("Inicie pelo arquivo Iniciar-JARVIS.cmd, que cria um token seguro a cada execução.")
        _pause_if_interactive()
        return 2
    if len(TOKEN) < MIN_RECOMMENDED_TOKEN_LENGTH:
        print(f"Aviso: o token tem menos de {MIN_RECOMMENDED_TOKEN_LENGTH} caracteres. Use o Iniciar-JARVIS.cmd para gerar um token forte.")

    import uvicorn

    config = uvicorn.Config(app, host=HOST, port=PORT, access_log=False, log_level="warning")
    server = uvicorn.Server(config)
    app.state.server = server
    print(f"JARVIS Desktop {APP_VERSION} ouvindo somente em http://{HOST}:{PORT}")
    server.run()
    return 0 if server.started else 1


if __name__ == "__main__":
    sys.exit(run())
