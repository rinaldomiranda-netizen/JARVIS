"""Vigia da casa: sabe se o dono está em casa (pelo celular) e avisa o que acontece com as luzes quando ele sai.

- O celular manda, de tempos em tempos e sempre que troca de rede, o endereço público da internet dele.
  Igual ao do computador = está no Wi-Fi de casa. Diferente = saiu. (O tablet, que fica em casa, não conta.)
- Ao sair com luz acesa: aviso no celular com o botão APAGAR AS LUZES.
- Fora de casa, uma luz que acende: aviso "movimento em casa", com o mesmo botão.
- Sem notícia do celular há muito tempo (desligado, sem internet), não dá aviso: não dá para saber.
Só o celular do dono, com o JARVIS conectado, é contado: outras pessoas da casa não aparecem aqui.
"""
from __future__ import annotations

import json
import os
import threading
import time
from pathlib import Path

VELHO = 45 * 60          # sem notícia do celular por 45 min: presença desconhecida
INTERVALO = 30           # olha as luzes a cada 30 s
REPETE_LUZ = 10 * 60     # a mesma luz só gera aviso de novo depois de 10 min

_trava = threading.Lock()
_parar = threading.Event()
_estado = {"em_casa": None, "desde": 0.0, "visto": 0.0, "ip_pc": "", "ip_pc_em": 0.0, "erro": ""}
_luzes: dict[str, bool] = {}
_avisada: dict[str, float] = {}
_mods = {"casa": None, "ponte": None, "cofre": None, "ip": None}


def _arquivo() -> Path:
    base = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "JARVIS" / "dados"
    base.mkdir(parents=True, exist_ok=True)
    return base / "presenca.json"


def _guardar() -> None:
    try:
        _arquivo().write_text(json.dumps({k: _estado[k] for k in ("em_casa", "desde", "visto")}), encoding="utf-8")
    except OSError:
        pass


def _carregar() -> None:
    try:
        d = json.loads(_arquivo().read_text(encoding="utf-8"))
        _estado.update(em_casa=d.get("em_casa"), desde=float(d.get("desde", 0)), visto=float(d.get("visto", 0)))
    except (OSError, ValueError):
        pass


def ip_do_computador() -> str:
    if time.time() - _estado["ip_pc_em"] > 300 or not _estado["ip_pc"]:
        ip = _mods["ip"]() if _mods["ip"] else ""
        if ip:
            _estado.update(ip_pc=ip, ip_pc_em=time.time())
    return _estado["ip_pc"]


def estado(agora: float | None = None) -> dict:
    agora = time.time() if agora is None else agora
    conhecido = _estado["em_casa"] is not None and agora - _estado["visto"] < VELHO
    return {"em_casa": _estado["em_casa"] if conhecido else None, "desde": int(_estado["desde"]),
            "visto": int(_estado["visto"]), "texto": texto(agora)}


def texto(agora: float | None = None) -> str:
    agora = time.time() if agora is None else agora
    if _estado["em_casa"] is None or agora - _estado["visto"] >= VELHO:
        return "sem notícia do celular"
    minutos = int((agora - _estado["desde"]) // 60)
    tempo = "agora" if minutos < 1 else (f"há {minutos} min" if minutos < 120 else f"há {minutos // 60} h")
    return ("em casa " if _estado["em_casa"] else "fora de casa ") + tempo


def _acesas(lista: list[dict]) -> list[str]:
    return [d["nome"] for d in lista if d.get("ligado") and d.get("tipo") == "luz"] or \
           [d["nome"] for d in lista if d.get("ligado")]


def _avisar(titulo: str, texto_: str, apagar: bool) -> None:
    p = _mods["ponte"]
    if p is None:
        return
    try:
        p.publicar("aviso", {"titulo": titulo[:80], "texto": texto_[:400], **({"acao": "apagar_luzes"} if apagar else {})})
    except Exception:
        pass


def informar(ip_celular: str, agora: float | None = None) -> dict:
    """O celular contou o endereço público dele. Decide em casa / fora e avisa se acabou de sair com luz acesa."""
    agora = time.time() if agora is None else agora
    ip_pc = ip_do_computador()
    if not ip_pc or not ip_celular:
        return estado(agora)
    em_casa = ip_celular.strip() == ip_pc
    with _trava:
        antes = _estado["em_casa"] if agora - _estado["visto"] < VELHO else None
        _estado["visto"] = agora
        if antes != em_casa:
            _estado.update(em_casa=em_casa, desde=agora)
        _guardar()
    if antes is True and em_casa is False:
        _saiu()
    return estado(agora)


def _saiu() -> None:
    try:
        lista = _mods["casa"].dispositivos(_mods["cofre"](), novo=True)
    except Exception:
        return
    acesas = _acesas(lista)
    if acesas:
        _avisar("Você saiu e ficou luz acesa",
                "Ficou aceso: " + ", ".join(acesas) + ". Toque em APAGAR AS LUZES se quiser que eu apague.", True)


def olhar(lista: list[dict], agora: float | None = None) -> list[str]:
    """Compara as luzes com a última olhada. Fora de casa, uma luz que acende vira aviso. Devolve as que acenderam."""
    agora = time.time() if agora is None else agora
    acenderam = []
    for d in lista:
        antes = _luzes.get(d["id"])
        if antes is False and d.get("ligado"):
            acenderam.append(d)
        _luzes[d["id"]] = bool(d.get("ligado"))
    fora = estado(agora)["em_casa"] is False
    novas = [d for d in acenderam if agora - _avisada.get(d["id"], 0) > REPETE_LUZ]
    if fora and novas:
        for d in novas:
            _avisada[d["id"]] = agora
        nomes = ", ".join(d["nome"] for d in novas)
        _avisar("Movimento em casa", f"Acendeu agora: {nomes}, e você não está em casa. Toque em APAGAR AS LUZES se quiser apagar.", True)
    return [d["nome"] for d in acenderam]


def _laco() -> None:
    while not _parar.wait(INTERVALO):
        casa, cofre = _mods["casa"], _mods["cofre"]
        try:
            if casa.config(cofre()):
                olhar(casa.dispositivos(cofre(), novo=True))
                _estado["erro"] = ""
        except Exception as erro:
            _estado["erro"] = type(erro).__name__


def iniciar(modulo_casa, modulo_ponte, obter_cofre, ip_publico) -> None:
    _mods.update(casa=modulo_casa, ponte=modulo_ponte, cofre=obter_cofre, ip=ip_publico)
    _carregar()
    threading.Thread(target=_laco, daemon=True, name="vigia-casa").start()


def encerrar() -> None:
    _parar.set()
