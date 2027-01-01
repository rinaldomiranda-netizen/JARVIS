"""JARVIS Desktop Control - local-only Windows agent.

This service deliberately binds to 127.0.0.1. It does not expose remote control
on the network. Start it with Iniciar-JARVIS.cmd, which generates a one-time
JARVIS_CONTROL_TOKEN for this process only.
"""
from __future__ import annotations

import ctypes
import io
import os
import re
import secrets
import subprocess
import sys
import threading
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

import cerebro
import voz as voz_mod
import cofre as cofre_mod
import ponte
import agenda
import casa
import pareamento
import presenca

APP_NAME = "JARVIS Desktop Control"
APP_VERSION = "0.8.6"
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


# ---------------------------------------------------------------------------
# Entrada sem copiar a chave: bilhete de uso único
# ---------------------------------------------------------------------------
# O Iniciar-JARVIS pede um bilhete (com a chave da sessão) e abre a janela com o
# bilhete no fragmento "#t=..." do endereço, que o navegador nunca envia ao
# servidor. A interface troca o bilhete pela chave uma única vez e apaga o
# fragmento. O bilhete vale 60 segundos.
TICKET_TTL = 60
_tickets: dict[str, float] = {}
_ticket_lock = threading.Lock()


class TicketRedeem(BaseModel):
    ticket: str = Field(min_length=20, max_length=100)


@app.post("/session/ticket")
def session_ticket(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    ticket = secrets.token_urlsafe(32)
    with _ticket_lock:
        agora = time.monotonic()
        for velho in [t for t, fim in _tickets.items() if fim < agora]:
            _tickets.pop(velho, None)
        if len(_tickets) >= 5:
            _tickets.clear()
        _tickets[ticket] = agora + TICKET_TTL
    return {"ticket": ticket, "expires_in": TICKET_TTL}


@app.post("/session/redeem")
def session_redeem(body: TicketRedeem):
    if not TOKEN:
        raise HTTPException(status_code=503, detail="Token de controle não configurado.")
    with _ticket_lock:
        fim = _tickets.pop(body.ticket, None)
    if fim is None or fim < time.monotonic():
        raise HTTPException(status_code=401, detail="Bilhete inválido ou vencido. Abra o JARVIS de novo pelo Iniciar-JARVIS.")
    return {"token": TOKEN}


# ---------------------------------------------------------------------------
# Desenvolvedor RMD e cérebro com IA
# ---------------------------------------------------------------------------
DEV_TTL = 30 * 60
_dev_sessions: dict[str, float] = {}
_dev_falhas = {"count": 0, "until": 0.0}
_dev_lock = threading.Lock()


def get_cofre() -> cofre_mod.Cofre:
    if getattr(app.state, "cofre", None) is None:
        app.state.cofre = cofre_mod.Cofre()
    return app.state.cofre


def authorize_dev(token: str | None, dev: str | None) -> None:
    authorize(token)
    with _dev_lock:
        fim = _dev_sessions.get(dev or "")
        if fim is None or fim < time.monotonic():
            _dev_sessions.pop(dev or "", None)
            raise HTTPException(status_code=403, detail="Entre na área Desenvolvedor RMD com a senha.")
        _dev_sessions[dev] = time.monotonic() + DEV_TTL


class DevLogin(BaseModel):
    senha: str = Field(min_length=1, max_length=64)


class DevSenha(BaseModel):
    atual: str = Field(min_length=1, max_length=64)
    nova: str = Field(min_length=4, max_length=64)


class DevChave(BaseModel):
    chave: str = Field(min_length=20, max_length=200, pattern=r"^[A-Za-z0-9_\-\.]+$")


class Conversa(BaseModel):
    quem: Literal["usuario", "jarvis"]
    texto: str = Field(max_length=1000)


class PedidoCerebro(BaseModel):
    texto: str = Field(min_length=1, max_length=1000)
    historico: list[Conversa] = Field(default_factory=list, max_length=24)


class PedidoFala(BaseModel):
    texto: str = Field(min_length=1, max_length=1200)
    voz: str | None = Field(default=None, max_length=30)
    fixa: bool = False      # frase do próprio JARVIS (não é conversa): pode ser guardada


def _erro_cerebro(erro: cerebro.ErroCerebro, status_code: int = 200):
    return JSONResponse(status_code=status_code,
                        content={"resposta": erro.fala, "acao": None, "confirmar": False,
                                 "origem": "offline", "motivo": erro.motivo, "detalhe": erro.detalhe})


@app.post("/dev/login")
def dev_login(body: DevLogin, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    with _dev_lock:
        agora = time.monotonic()
        if _dev_falhas["until"] > agora:
            raise HTTPException(status_code=429, detail="Muitas tentativas. Espere um minuto e tente de novo.")
    ok = get_cofre().conferir_senha(body.senha)
    with _dev_lock:
        if not ok:
            _dev_falhas["count"] += 1
            if _dev_falhas["count"] >= 5:
                _dev_falhas.update(count=0, until=time.monotonic() + 60)
            raise HTTPException(status_code=403, detail="Senha incorreta.")
        _dev_falhas.update(count=0, until=0.0)
        dev = secrets.token_urlsafe(32)
        _dev_sessions.clear()
        _dev_sessions[dev] = time.monotonic() + DEV_TTL
    return {"ok": True, "dev": dev, "senha_inicial": get_cofre().senha_e_inicial()}


@app.post("/dev/logout")
def dev_logout(x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    with _dev_lock:
        _dev_sessions.pop(x_jarvis_dev or "", None)
    return {"ok": True}


@app.post("/dev/senha")
def dev_trocar_senha(body: DevSenha, x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    try:
        get_cofre().trocar_senha(body.atual, body.nova)
    except PermissionError:
        raise HTTPException(status_code=403, detail="A senha atual não confere.") from None
    except ValueError as erro:
        raise HTTPException(status_code=422, detail=str(erro)) from None
    return {"ok": True}


def _estado_dev() -> dict:
    c = get_cofre()
    return {"ajustes": c.ajustes(), "gemini_configurada": c.tem_segredo(cerebro.NOME_CHAVE),
            "azure_configurada": c.tem_segredo(voz_mod.NOME_CHAVE_AZURE), "vozes_azure": list(cofre_mod.VOZES_AZURE),
            "senha_inicial": c.senha_e_inicial(), "vozes_gemini": list(cofre_mod.VOZES_GEMINI),
            "acoes_disponiveis": list(cofre_mod.ACOES), "modulos_disponiveis": list(cofre_mod.MODULOS)}


@app.get("/dev/ajustes")
def dev_ajustes(x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    return _estado_dev()


@app.put("/dev/ajustes")
def dev_salvar_ajustes(body: dict, x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    try:
        get_cofre().salvar_ajustes(body)
    except ValueError as erro:
        raise HTTPException(status_code=422, detail=str(erro)) from None
    return _estado_dev()


@app.post("/dev/gemini-chave")
def dev_guardar_chave(body: DevChave, x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    try:
        get_cofre().guardar_segredo(cerebro.NOME_CHAVE, body.chave)
    except cofre_mod.CofreIndisponivel as erro:
        raise HTTPException(status_code=501, detail=str(erro)) from None
    except OSError:
        raise HTTPException(status_code=500, detail="O Windows não conseguiu proteger a chave.") from None
    return {"ok": True, "gemini_configurada": True}


@app.delete("/dev/gemini-chave")
def dev_apagar_chave(x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    get_cofre().apagar_segredo(cerebro.NOME_CHAVE)
    return {"ok": True, "gemini_configurada": False}


@app.post("/dev/azure-chave")
def dev_guardar_azure(body: DevChave, x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    try:
        get_cofre().guardar_segredo(voz_mod.NOME_CHAVE_AZURE, body.chave)
    except cofre_mod.CofreIndisponivel as erro:
        raise HTTPException(status_code=501, detail=str(erro)) from None
    except OSError:
        raise HTTPException(status_code=500, detail="O Windows não conseguiu proteger a chave.") from None
    return {"ok": True, "azure_configurada": True}


@app.delete("/dev/azure-chave")
def dev_apagar_azure(x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    get_cofre().apagar_segredo(voz_mod.NOME_CHAVE_AZURE)
    return {"ok": True, "azure_configurada": False}


@app.post("/dev/azure-teste")
def dev_testar_azure(x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    c = get_cofre()
    ajustes = c.ajustes()
    try:
        audio = voz_mod.azure("Esta é a minha voz reserva, senhor.", ajustes["azure_voz"], ajustes["azure_regiao"], c.ler_segredo(voz_mod.NOME_CHAVE_AZURE))
    except cerebro.ErroCerebro as erro:
        return _erro_cerebro(erro, status_code=424)
    return Response(content=audio, media_type="audio/wav", headers={"Cache-Control": "no-store"})


@app.post("/dev/gemini-teste")
def dev_testar_gemini(x_jarvis_token: str | None = Header(default=None), x_jarvis_dev: str | None = Header(default=None)):
    authorize_dev(x_jarvis_token, x_jarvis_dev)
    c = get_cofre()
    try:
        resultado = cerebro.conversar("Teste de conexão: cumprimente em uma frase curta.", [], c.ajustes(),
                                      c.ler_segredo(cerebro.NOME_CHAVE), ALLOWED_KEYS)
    except cerebro.ErroCerebro as erro:
        return {"ok": False, "motivo": erro.motivo, "mensagem": erro.fala, "detalhe": erro.detalhe,
                "modelo": c.ajustes()["modelo_ia"]}
    return {"ok": True, "mensagem": resultado["resposta"], "modelo": c.ajustes()["modelo_ia"],
            "modo_simples": resultado.get("modo_simples", False)}


@app.get("/brain/estado")
def brain_estado(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    c = get_cofre()
    ajustes = c.ajustes()
    return {"configurada": c.tem_segredo(cerebro.NOME_CHAVE), "tratamento": ajustes["tratamento"],
            "empresa": ajustes["empresa"], "voz_gemini": ajustes["voz_gemini"],
            "vozes_gemini": list(cofre_mod.VOZES_GEMINI), "modulos_visiveis": ajustes["modulos_visiveis"],
            "memoria": _resumo_memoria(c)}


def _resumo_memoria(c) -> dict:
    try:
        dados = c.memoria()
        c.pasta.mkdir(parents=True, exist_ok=True)
        return {"ativa": True, "fatos": len(dados["fatos"]), "conversa": len(dados["conversa"]) // 2}
    except Exception:   # sem armazenamento protegido: avisa em vez de fingir
        return {"ativa": False, "fatos": 0, "conversa": 0}


@app.post("/brain/conversar")
def brain_conversar(body: PedidoCerebro, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    c = get_cofre()
    historico = [item.model_dump() for item in body.historico]
    try:
        memoria = c.memoria()
    except Exception:
        memoria = {"fatos": [], "conversa": []}
    # Tela recém-aberta (JARVIS reiniciado ou atualizado): continua a conversa guardada.
    if not historico:
        historico = memoria["conversa"]
    # Casa (luzes): resolve aqui mesmo, rápido e sem depender da internet.
    try:
        da_casa = casa.executar(c, body.texto)
    except Exception:
        da_casa = None
    if da_casa:
        try:
            c.registrar_conversa(body.texto, da_casa["resposta"])
        except Exception:
            pass
        return {"resposta": da_casa["resposta"], "acao": None,
                "confirmar": False, "origem": "casa", "modo_simples": False, "lembrou": "", "esqueceu": 0,
                "agendado": None, "casa": da_casa.get("dispositivos")}
    try:
        dados = cerebro.conversar(body.texto, historico, c.ajustes(), c.ler_segredo(cerebro.NOME_CHAVE), ALLOWED_KEYS,
                                  memoria["fatos"])
    except cerebro.ErroCerebro as erro:
        return _erro_cerebro(erro)
    lembrou, esqueceu = "", 0
    try:
        if dados.get("esquecer"):
            esqueceu = c.esquecer(dados["esquecer"])
        if dados.get("lembrar") and c.lembrar(dados["lembrar"], time.strftime("%Y-%m-%d")):
            lembrou = dados["lembrar"]
        c.registrar_conversa(body.texto, dados["resposta"])
    except Exception:
        pass
    dados.pop("lembrar", None)
    dados.pop("esquecer", None)
    agendado = None
    pedido_agenda = dados.pop("agendar", None)
    if pedido_agenda and pedido_agenda.get("quando"):
        try:
            item = agenda.adicionar(pedido_agenda)
        except Exception:
            item = None
        if item:
            agendado = agenda.descrever(item)
        else:
            dados["resposta"] = "Não consegui marcar esse horário, senhor. Pode repetir o dia e a hora?"
    dados.update(lembrou=lembrou, esqueceu=esqueceu, agendado=agendado)
    return dados


@app.get("/memoria")
def memoria_ver(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    try:
        dados = get_cofre().memoria()
    except Exception:
        return {"ativa": False, "fatos": [], "conversa": 0}
    return {"ativa": True, "fatos": [f["texto"] for f in dados["fatos"]], "conversa": len(dados["conversa"]) // 2}


class PedidoLembrar(BaseModel):
    texto: str = Field(min_length=3, max_length=200)


@app.post("/memoria")
def memoria_lembrar(body: PedidoLembrar, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    if cofre_mod.parece_segredo(body.texto):
        raise HTTPException(status_code=422, detail="Senhas, chaves e números de documento não ficam na memória.")
    get_cofre().lembrar(body.texto, time.strftime("%Y-%m-%d"))
    return {"ok": True}


@app.delete("/memoria/{indice}")
def memoria_apagar_um(indice: int, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return {"ok": True, "removidos": get_cofre().esquecer(indice=indice)}


@app.delete("/memoria")
def memoria_apagar_tudo(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    get_cofre().apagar_memoria()
    return {"ok": True}


@app.post("/brain/falar")
def brain_falar(body: PedidoFala, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    c = get_cofre()
    ajustes = c.ajustes()
    voz = body.voz or ajustes["voz_gemini"]
    if voz not in cofre_mod.VOZES_GEMINI:
        raise HTTPException(status_code=422, detail="Voz não permitida.")
    try:
        audio, origem = voz_mod.falar(body.texto, voz, ajustes, c.ler_segredo(cerebro.NOME_CHAVE),
                                      c.ler_segredo(voz_mod.NOME_CHAVE_AZURE), voz_mod.Guardadas(c.pasta / "vozes"), body.fixa)
    except cerebro.ErroCerebro as erro:
        return _erro_cerebro(erro, status_code=424)
    return Response(content=audio, media_type="audio/wav", headers={"Cache-Control": "no-store", "X-Jarvis-Voz": origem})


def _request_exit(server) -> None:
    time.sleep(0.2)
    server.should_exit = True


# ---------------------------------------------------------------------------
# Despertadores e lembretes
@app.get("/agenda")
def agenda_estado(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return agenda.estado()


@app.post("/agenda/parar")
def agenda_parar(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return {"parou": agenda.parar()}


class CancelarAgenda(BaseModel):
    id: str = Field(min_length=4, max_length=20)


@app.post("/agenda/cancelar")
def agenda_cancelar(body: CancelarAgenda, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return {"ok": agenda.cancelar(body.id)}


# ---------------------------------------------------------------------------
# Ponte com o celular (pareamento por QR Code; funciona em casa e fora de casa)
class AvisoPonte(BaseModel):
    titulo: str = Field(default="JARVIS", max_length=80)
    texto: str = Field(min_length=1, max_length=400)


@app.get("/ponte/estado")
def ponte_estado(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return ponte.estado()


class PedidoParear(BaseModel):
    novo: bool = False


@app.post("/ponte/parear")
def ponte_parear(body: PedidoParear | None = None, x_jarvis_token: str | None = Header(default=None)):
    """Devolve o QR Code para o celular ou tablet ler. Se já existe uma chave, mostra a mesma (os aparelhos já
    conectados continuam funcionando). Com novo=true cria outra chave e a anterior deixa de valer."""
    authorize(x_jarvis_token)
    dados = ponte.config()
    if not dados or (body and body.novo):
        dados = ponte.parear()
        ponte.parar_tunel()      # o túnel reabre sozinho e anuncia o endereço no canal novo
    texto = ponte.texto_qr(dados)
    return {"svg": ponte.svg_qr(texto), "codigo": texto, "nome": dados["nome"]}


class RespostaPedido(BaseModel):
    permitir: bool


@app.get("/ponte/pedidos")
def ponte_pedidos(x_jarvis_token: str | None = Header(default=None)):
    """Aparelhos da mesma rede pedindo para se conectar (emparelhamento automático)."""
    authorize(x_jarvis_token)
    return {"pedidos": pareamento.pendentes(), **pareamento.estado()}


@app.post("/ponte/pedidos/{rid}")
def ponte_pedido_responder(rid: str, body: RespostaPedido, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    if not re.fullmatch(r"[0-9a-f]{16}", rid):
        raise HTTPException(422, "Pedido inválido.")
    r = pareamento.responder(rid, body.permitir)
    if not r.get("ok"):
        raise HTTPException(409, r.get("motivo") or "Não foi possível responder.")
    return r


@app.post("/ponte/desparear")
def ponte_desparear(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    ponte.desparear()
    return {"ok": True}


@app.post("/ponte/aviso")
def ponte_aviso(body: AvisoPonte, x_jarvis_token: str | None = Header(default=None)):
    """Outros programas do computador podem mandar avisos para o celular por aqui."""
    authorize(x_jarvis_token)
    return {"ok": ponte.avisar(body.titulo, body.texto)}


# ---------------------------------------------------------------------------
# Casa (Home Assistant do sistema RM Automação)
class ComandoCasa(BaseModel):
    id: str = Field(min_length=3, max_length=120, pattern=r"^(light|switch|fan)\.[a-z0-9_]+$")
    acao: Literal["ligar", "desligar", "alternar"]


class ComandoCasaTodas(BaseModel):
    acao: Literal["ligar", "desligar"]


@app.get("/casa")
def casa_estado(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return {**casa.estado(get_cofre()), "presenca": presenca.estado()}


def _casa_fazer(acao: str, alvos: list[str]) -> dict:
    c = get_cofre()
    try:
        casa.comandar(c, acao, alvos)
    except casa.CasaIndisponivel as erro:
        raise HTTPException(503, f"A central da casa não respondeu ({erro}).") from None
    except KeyError:
        raise HTTPException(422, "Ação inválida.") from None
    return casa.estado(c)


@app.post("/casa/conectar")
def casa_conectar(x_jarvis_token: str | None = Header(default=None)):
    """Liga a casa ao JARVIS sozinho: cria a chave da central usando o acesso do RM Automação deste computador."""
    authorize(x_jarvis_token)
    try:
        return casa.conectar(get_cofre())
    except casa.CasaIndisponivel as erro:
        raise HTTPException(503, f"Não consegui conectar a central: {erro}.") from None


@app.post("/casa/desconectar")
def casa_desconectar(x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    casa.desconectar(get_cofre())
    return casa.estado(get_cofre())


@app.post("/casa/comando")
def casa_comando(body: ComandoCasa, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    return _casa_fazer(body.acao, [body.id])


@app.post("/casa/todas")
def casa_todas(body: ComandoCasaTodas, x_jarvis_token: str | None = Header(default=None)):
    authorize(x_jarvis_token)
    est = casa.estado(get_cofre())
    alvos = [d["id"] for d in est.get("dispositivos", []) if d["tipo"] == "luz"]
    if not alvos:
        raise HTTPException(503, "A central da casa não está respondendo.")
    return _casa_fazer(body.acao, alvos)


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
    try:
        agenda.iniciar(ponte.avisar)
    except Exception as erro:
        print(f"Agenda não iniciou: {erro}")
    try:
        ponte.iniciar(sys.modules[__name__])
    except Exception as erro:   # a ponte nunca impede o JARVIS de abrir
        print(f"Ponte com o celular não iniciou: {erro}")
    try:
        pareamento.iniciar(ponte)
    except Exception as erro:
        print(f"Emparelhamento automático não iniciou: {erro}")
    try:
        presenca.iniciar(casa, ponte, get_cofre, pareamento.ip_publico)
    except Exception as erro:
        print(f"Vigia da casa não iniciou: {erro}")
    try:
        server.run()
    finally:
        agenda.encerrar()
        pareamento.encerrar()
        presenca.encerrar()
        ponte.encerrar()
    return 0 if server.started else 1


if __name__ == "__main__":
    sys.exit(run())
