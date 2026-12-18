"""Lembretes e despertadores do JARVIS no computador.

- O cérebro devolve o campo "agendar" (quando, texto, tipo, repetir) quando o usuário pede.
- Os agendamentos ficam num arquivo do JARVIS (sem senhas) e sobrevivem a reinícios.
- Um vigia confere a cada 5 segundos. Na hora: toca o alarme do Windows, mostra uma notificação
  do Windows, avisa o celular conectado e a tela do JARVIS fala o lembrete e mostra o botão PARAR.
- Despertador toca até alguém parar (no máximo 5 minutos). Lembrete toca uma vez.
- Se o computador estiver desligado ou dormindo na hora, o aviso sai assim que ele voltar
  (até 12 horas de atraso; depois disso o lembrete é dado como perdido e aparece na lista).
"""
from __future__ import annotations

import datetime as dt
import json
import os
import re
import secrets
import subprocess
import sys
import threading
import time
from pathlib import Path

REPETIR = ("nunca", "todo_dia", "dias_uteis", "fim_de_semana", "toda_semana")
TIPOS = ("despertador", "lembrete")
ATRASO_MAXIMO = 12 * 3600
DURACAO_DESPERTADOR = 300

_trava = threading.RLock()
_arquivo: Path | None = None
_tocando: dict | None = None          # o que está tocando agora (a tela mostra e fala)
_disparos: list[dict] = []            # últimos disparos, para a tela falar uma vez cada
_parar_som = threading.Event()
_vigia_parar = threading.Event()
_avisar_celular = None                # função da ponte (injetada)


def _caminho() -> Path:
    global _arquivo
    if _arquivo is None:
        base = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "JARVIS"
        base.mkdir(parents=True, exist_ok=True)
        _arquivo = base / "agenda.json"
    return _arquivo


def usar_arquivo(caminho: Path) -> None:
    """Para os testes: grava a agenda em outro lugar."""
    global _arquivo
    _arquivo = Path(caminho)


def _ler() -> list[dict]:
    try:
        dados = json.loads(_caminho().read_text(encoding="utf-8"))
        return [d for d in dados if isinstance(d, dict)] if isinstance(dados, list) else []
    except (OSError, ValueError):
        return []


def _gravar(itens: list[dict]) -> None:
    tmp = _caminho().with_suffix(".tmp")
    tmp.write_text(json.dumps(itens, ensure_ascii=False, indent=1), encoding="utf-8")
    os.replace(tmp, _caminho())


def interpretar(pedido: dict | None, agora: dt.datetime | None = None) -> dict | None:
    """Valida o "agendar" vindo do cérebro. Devolve o item pronto ou None se não houver pedido válido."""
    if not isinstance(pedido, dict):
        return None
    quando = str(pedido.get("quando") or "").strip()
    if not quando:
        return None
    agora = agora or dt.datetime.now()
    try:
        momento = dt.datetime.fromisoformat(quando.replace("Z", "")[:16])
    except ValueError:
        return None
    tipo = pedido.get("tipo") if pedido.get("tipo") in TIPOS else "lembrete"
    repetir = pedido.get("repetir") if pedido.get("repetir") in REPETIR else "nunca"
    texto = re.sub(r"\s+", " ", str(pedido.get("texto") or "")).strip()[:200] or ("Hora de acordar" if tipo == "despertador" else "Lembrete")
    if momento <= agora - dt.timedelta(minutes=1):
        if repetir == "nunca":
            # "às 7" dito às 8 da noite: o cérebro às vezes manda o dia de hoje; vale amanhã.
            if agora - momento < dt.timedelta(hours=24):
                momento += dt.timedelta(days=1)
            else:
                return None
        momento = proxima(momento, repetir, agora)
    if momento > agora + dt.timedelta(days=366):
        return None
    return {"id": secrets.token_hex(5), "quando": momento.strftime("%Y-%m-%dT%H:%M"), "texto": texto, "tipo": tipo,
            "repetir": repetir, "criado": agora.strftime("%Y-%m-%dT%H:%M"), "estado": "ativo"}


def proxima(momento: dt.datetime, repetir: str, agora: dt.datetime) -> dt.datetime:
    """Próxima vez que um agendamento repetido deve tocar, depois de agora."""
    passo = dt.timedelta(days=7 if repetir == "toda_semana" else 1)
    while momento <= agora:
        momento += passo
    if repetir == "dias_uteis":
        while momento.weekday() >= 5:
            momento += dt.timedelta(days=1)
    elif repetir == "fim_de_semana":
        while momento.weekday() < 5:
            momento += dt.timedelta(days=1)
    return momento


def adicionar(pedido: dict | None) -> dict | None:
    item = interpretar(pedido)
    if not item:
        return None
    with _trava:
        itens = [i for i in _ler() if i.get("estado") == "ativo" or _recente(i)]
        itens.append(item)
        _gravar(itens[-200:])
    return item


def _recente(item: dict) -> bool:
    try:
        return dt.datetime.now() - dt.datetime.fromisoformat(item["quando"]) < dt.timedelta(days=2)
    except (KeyError, ValueError):
        return False


def listar() -> list[dict]:
    with _trava:
        return sorted(_ler(), key=lambda i: (i.get("estado") != "ativo", i.get("quando", "")))


def cancelar(item_id: str) -> bool:
    with _trava:
        itens = _ler()
        achou = False
        for i in itens:
            if i.get("id") == item_id and i.get("estado") == "ativo":
                i["estado"] = "cancelado"
                achou = True
        _gravar(itens)
    return achou


def descrever(item: dict) -> str:
    momento = dt.datetime.fromisoformat(item["quando"])
    hoje = dt.date.today()
    if momento.date() == hoje:
        dia = "hoje"
    elif momento.date() == hoje + dt.timedelta(days=1):
        dia = "amanhã"
    else:
        dia = f"{momento.day:02d}/{momento.month:02d}"
    rep = {"todo_dia": ", todo dia", "dias_uteis": ", de segunda a sexta", "fim_de_semana": ", nos fins de semana",
           "toda_semana": ", toda semana"}.get(item.get("repetir"), "")
    return f"{'Despertador' if item['tipo'] == 'despertador' else 'Lembrete'} {dia} às {momento:%H:%M}{rep}: {item['texto']}"


# ------------------------------------------------------------------ disparo
def verificar(agora: dt.datetime | None = None) -> list[dict]:
    """Confere o que venceu. Devolve os itens disparados agora (e já reagenda os repetidos)."""
    agora = agora or dt.datetime.now()
    disparados = []
    with _trava:
        itens = _ler()
        mudou = False
        for i in itens:
            if i.get("estado") != "ativo":
                continue
            try:
                momento = dt.datetime.fromisoformat(i["quando"])
            except (KeyError, ValueError):
                i["estado"] = "invalido"; mudou = True
                continue
            if momento > agora:
                continue
            atrasado = (agora - momento).total_seconds() > ATRASO_MAXIMO
            if not atrasado:
                disparados.append(dict(i, atraso=int((agora - momento).total_seconds())))
            if i.get("repetir", "nunca") != "nunca":
                i["quando"] = proxima(momento, i["repetir"], agora).strftime("%Y-%m-%dT%H:%M")
            else:
                i["estado"] = "perdido" if atrasado else "tocou"
            mudou = True
        if mudou:
            _gravar(itens)
    return disparados


def _disparar(item: dict) -> None:
    global _tocando
    with _trava:
        _tocando = dict(item, inicio=time.time())
        _disparos.append(dict(item, em=time.time()))
        del _disparos[:-20]
    titulo = "⏰ Despertador" if item["tipo"] == "despertador" else "🔔 Lembrete"
    _notificacao_windows(titulo, item["texto"])
    if _avisar_celular:
        try:
            _avisar_celular(titulo.split(" ", 1)[1], item["texto"])
        except Exception:
            pass
    _tocar(item["tipo"] == "despertador")


def _tocar(despertador: bool) -> None:
    global _tocando
    _parar_som.clear()
    if sys.platform != "win32":
        return
    import winsound
    som = Path(os.environ.get("WINDIR", "C:/Windows")) / "Media" / ("Alarm01.wav" if despertador else "Alarm05.wav")
    try:
        if despertador and som.exists():
            winsound.PlaySound(str(som), winsound.SND_FILENAME | winsound.SND_ASYNC | winsound.SND_LOOP)
            _parar_som.wait(DURACAO_DESPERTADOR)
            winsound.PlaySound(None, 0)
        elif som.exists():
            winsound.PlaySound(str(som), winsound.SND_FILENAME)
        else:
            for _ in range(3 if not despertador else 30):
                if _parar_som.is_set():
                    break
                winsound.MessageBeep(winsound.MB_ICONEXCLAMATION)
                time.sleep(1)
    finally:
        if despertador:
            with _trava:
                _tocando = None


def parar() -> bool:
    global _tocando
    _parar_som.set()
    if sys.platform == "win32":
        try:
            import winsound
            winsound.PlaySound(None, 0)
        except Exception:
            pass
    with _trava:
        estava = _tocando is not None
        _tocando = None
    return estava


def _notificacao_windows(titulo: str, texto: str) -> None:
    if sys.platform != "win32":
        return
    def xml(s: str) -> str:
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;").replace("'", "&apos;")
    script = (
        "[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null;"
        "[Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] | Out-Null;"
        "$x = New-Object Windows.Data.Xml.Dom.XmlDocument;"
        f"$x.LoadXml('<toast scenario=\"reminder\"><visual><binding template=\"ToastGeneric\"><text>{xml(titulo)}</text><text>{xml(texto)}</text></binding></visual>"
        "<actions><action content=\"OK\" arguments=\"ok\" activationType=\"system\"/></actions></toast>');"
        "$t = New-Object Windows.UI.Notifications.ToastNotification $x;"
        "[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\\WindowsPowerShell\\v1.0\\powershell.exe').Show($t)")
    try:
        subprocess.Popen(["powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script],
                         creationflags=0x08000000, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    except Exception:
        pass


def estado() -> dict:
    with _trava:
        return {"tocando": _tocando, "disparos": [d for d in _disparos if time.time() - d["em"] < 600],
                "proximos": [dict(i, descricao=descrever(i)) for i in listar() if i.get("estado") == "ativo"][:30]}


def _vigiar() -> None:
    while not _vigia_parar.wait(5):
        try:
            for item in verificar():
                threading.Thread(target=_disparar, args=(item,), daemon=True, name="agenda-toque").start()
        except Exception:
            pass


def iniciar(avisar_celular=None) -> None:
    global _avisar_celular
    _avisar_celular = avisar_celular
    threading.Thread(target=_vigiar, daemon=True, name="agenda-vigia").start()


def encerrar() -> None:
    _vigia_parar.set()
    parar()
