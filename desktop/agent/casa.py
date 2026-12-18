"""Casa do JARVIS: luzes e tomadas da automação residencial (Home Assistant).

A chave do Home Assistant fica no cofre do Windows ("casa" = {url, token}); ela é criada
por um script local e nunca aparece na tela nem vai para a internet. Os nomes amigáveis
vêm do sistema RM Automação (config-dispositivos.json), quando existir.
"""
from __future__ import annotations

import json
import os
import re
import threading
import time
import unicodedata
import urllib.error
import urllib.request
from pathlib import Path

NOME_SEGREDO = "casa"
DOMINIOS = ("light", "switch", "fan")
TEMPO = 8
_cache = {"em": 0.0, "lista": None}
_trava = threading.Lock()


class CasaIndisponivel(Exception):
    pass


def normalizar(texto: str) -> str:
    t = unicodedata.normalize("NFKD", str(texto or "").lower())
    t = "".join(c for c in t if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9 ]+", " ", t).strip()


def config(cofre) -> dict | None:
    bruto = cofre.ler_segredo(NOME_SEGREDO)
    try:
        dados = json.loads(bruto) if bruto else None
    except ValueError:
        return None
    if not dados or not str(dados.get("url", "")).startswith("http") or len(str(dados.get("token", ""))) < 20:
        return None
    return {"url": dados["url"].rstrip("/"), "token": dados["token"]}


def _pedir(cfg: dict, metodo: str, caminho: str, corpo: dict | None = None):
    pedido = urllib.request.Request(cfg["url"] + caminho, method=metodo,
                                    data=json.dumps(corpo).encode() if corpo is not None else None,
                                    headers={"Authorization": "Bearer " + cfg["token"], "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(pedido, timeout=TEMPO) as r:
            return json.loads(r.read().decode("utf-8") or "null")
    except urllib.error.HTTPError as e:
        raise CasaIndisponivel("chave recusada" if e.code in (401, 403) else f"erro {e.code}") from None
    except (urllib.error.URLError, OSError, ValueError):
        raise CasaIndisponivel("central fora do ar") from None


def nomes_locais() -> dict:
    arq = Path(os.environ.get("USERPROFILE", str(Path.home()))) / "RM-Automacao" / "config-dispositivos.json"
    try:
        dados = json.loads(arq.read_text(encoding="utf-8-sig"))
        return dados if isinstance(dados, dict) else {}
    except (OSError, ValueError):
        return {}


def montar(estados: list, nomes: dict) -> list[dict]:
    lista = []
    for e in estados or []:
        eid = str(e.get("entity_id", ""))
        if eid.split(".")[0] not in DOMINIOS:
            continue
        extra = nomes.get(eid) or {}
        nome = extra.get("name") or (e.get("attributes") or {}).get("friendly_name") or eid
        lista.append({"id": eid, "nome": nome, "comodo": extra.get("room") or "", "tipo": extra.get("type") or
                      ("luz" if eid.startswith("light.") else "tomada"), "ligado": e.get("state") == "on",
                      "disponivel": e.get("state") not in ("unavailable", "unknown")})
    lista.sort(key=lambda d: (d["tipo"] != "luz", d["nome"].lower()))
    return lista


def dispositivos(cofre, novo: bool = False) -> list[dict]:
    cfg = config(cofre)
    if not cfg:
        raise CasaIndisponivel("sem chave")
    with _trava:
        if not novo and _cache["lista"] is not None and time.time() - _cache["em"] < 3:
            return _cache["lista"]
        lista = montar(_pedir(cfg, "GET", "/api/states"), nomes_locais())
        _cache.update(em=time.time(), lista=lista)
        return lista


def comandar(cofre, acao: str, alvos: list[str]) -> None:
    cfg = config(cofre)
    if not cfg:
        raise CasaIndisponivel("sem chave")
    servico = {"ligar": "turn_on", "desligar": "turn_off", "alternar": "toggle"}[acao]
    por_dominio: dict[str, list] = {}
    for eid in alvos:
        por_dominio.setdefault(eid.split(".")[0], []).append(eid)
    for dominio, ids in por_dominio.items():
        if dominio in DOMINIOS:
            _pedir(cfg, "POST", f"/api/services/{dominio}/{servico}", {"entity_id": ids})
    _cache["lista"] = None


# ------------------------------------------------------------------ entender a fala
LIGAR = re.compile(r"\b(acend\w*|lig(a|ar|ue|ando|ou)|liguem)\b")
DESLIGAR = re.compile(r"\b(apag\w*|deslig\w*)\b")
CASA = re.compile(r"\b(luz|luzes|lampada\w*|abajur|tomada\w*|ventilador\w*|casa)\b")
CONSULTA = re.compile(r"(o que|quais|qual|tem (alguma|algum|luz|coisa|algo)|ficou|esta|estao|ta|tao)\b.*\b(acend|aces|ligad|lig)|"
                      r"\b(como esta|estado|situacao|status) (da|das) (casa|luzes)\b")
TODAS = re.compile(r"\b(todas|todos|tudo|toda a casa|casa toda|da casa|geral)\b")
PALAVRAS_VAZIAS = {"de", "da", "do", "das", "dos", "o", "a", "e", "luz", "meu", "minha"}


def _palavras(texto: str) -> set:
    return {p for p in normalizar(texto).split() if p not in PALAVRAS_VAZIAS and len(p) > 1}


def achar(texto: str, lista: list[dict]) -> list[dict]:
    """Dispositivos citados na fala (pelo nome ou pelo cômodo)."""
    t = " " + normalizar(texto) + " "
    achados = []
    for d in lista:
        for nome in (d["nome"], d["comodo"]):
            n = normalizar(nome)
            if n and (" " + n + " ") in t:
                achados.append(d)
                break
    if not achados:   # tentativa por palavra: "quarto 2", "suite"
        falas = _palavras(texto)
        for d in lista:
            if _palavras(d["nome"]) & falas or (_palavras(d["comodo"]) and _palavras(d["comodo"]) <= falas):
                achados.append(d)
    # "quarto 2" casa com "Quarto 2" e não com "Meu quarto" se houver nome exato
    exatos = [d for d in achados if (" " + normalizar(d["nome"]) + " ") in t]
    return exatos or achados


def interpretar(texto: str, lista: list[dict]) -> dict | None:
    n = normalizar(texto)
    if not n:
        return None
    citados = achar(texto, lista)
    if re.search(r"\b(o que|quais|qual|tem|ficou|alguma|algum|ainda)\b.*\baces[ao]s?\b", n) and not (DESLIGAR.search(n) or LIGAR.search(n)):
        return {"acao": "consultar"}
    outra_coisa = re.search(r"\b(arquivo|pasta|mensage\w*|texto|programa|computador|tela|janela|foto|video|musica|email|conversa)\b", n)
    fala_de_casa = bool(CASA.search(n)) or (bool(citados) and not outra_coisa)
    if not fala_de_casa:
        return None
    desligar, ligar = DESLIGAR.search(n), LIGAR.search(n)
    if CONSULTA.search(n) and not (desligar and not re.search(r"\b(o que|quais|tem)\b", n)):
        return {"acao": "consultar"}
    if not (ligar or desligar):
        return {"acao": "consultar"} if re.search(r"\b(luzes|casa)\b", n) and "?" in str(texto) else None
    acao = "desligar" if desligar else "ligar"
    if citados and not TODAS.search(n):
        alvos = citados
    elif TODAS.search(n) or re.search(r"\bas luzes\b|\bluzes\b", n):
        alvos = [d for d in lista if d["tipo"] == "luz"] or lista
    else:
        return {"acao": "perguntar", "verbo": acao}
    return {"acao": acao, "alvos": [d["id"] for d in alvos], "nomes": [d["nome"] for d in alvos]}


def _juntar(nomes: list[str]) -> str:
    return nomes[0] if len(nomes) == 1 else ", ".join(nomes[:-1]) + " e " + nomes[-1]


def resumo(lista: list[dict]) -> str:
    acesos = [d["nome"] for d in lista if d["ligado"]]
    fora = [d["nome"] for d in lista if not d["disponivel"]]
    if not lista:
        return "Não encontrei luzes na central da casa, senhor."
    txt = ("Tudo apagado na casa, senhor." if not acesos else
           f"Está aceso: {_juntar(acesos)}." if len(acesos) == 1 else f"Estão acesos: {_juntar(acesos)}.")
    if fora:
        txt += f" Sem resposta: {_juntar(fora)}."
    return txt


def executar(cofre, texto: str) -> dict | None:
    """Se a fala for sobre a casa, faz e devolve a resposta. Se não for, devolve None."""
    if not config(cofre):
        if CASA.search(normalizar(texto)) and (LIGAR.search(normalizar(texto)) or DESLIGAR.search(normalizar(texto))):
            return {"resposta": "A casa ainda não está ligada ao JARVIS, senhor. Falta a chave da central.", "feito": False, "casa": True}
        return None
    try:
        lista = dispositivos(cofre)
    except CasaIndisponivel as erro:
        if CASA.search(normalizar(texto)):
            return {"resposta": f"A central da casa não respondeu, senhor ({erro}).", "feito": False, "casa": True}
        return None
    pedido = interpretar(texto, lista)
    if not pedido:
        return None
    if pedido["acao"] == "consultar":
        return {"resposta": resumo(lista), "feito": True, "casa": True, "dispositivos": lista}
    if pedido["acao"] == "perguntar":
        verbo = "acender" if pedido["verbo"] == "ligar" else "apagar"
        return {"resposta": f"Qual luz devo {verbo}, senhor? Tenho {_juntar([d['nome'] for d in lista])}.", "feito": False, "casa": True}
    try:
        comandar(cofre, pedido["acao"], pedido["alvos"])
        lista = dispositivos(cofre, novo=True)
    except CasaIndisponivel as erro:
        return {"resposta": f"Não consegui falar com a central da casa, senhor ({erro}).", "feito": False, "casa": True}
    todas = len(pedido["alvos"]) > 1 and len(pedido["alvos"]) == len([d for d in lista if d["tipo"] == "luz"])
    if pedido["acao"] == "desligar":
        fala = "Apaguei todas as luzes, senhor." if todas else f"Apaguei {_juntar(pedido['nomes'])}, senhor."
    else:
        fala = "Acendi todas as luzes, senhor." if todas else f"Acendi {_juntar(pedido['nomes'])}, senhor."
    return {"resposta": fala, "feito": True, "casa": True, "dispositivos": lista}


def estado(cofre) -> dict:
    if not config(cofre):
        return {"ligada": False, "motivo": "sem chave", "dispositivos": []}
    try:
        lista = dispositivos(cofre)
        return {"ligada": True, "online": True, "dispositivos": lista, "resumo": resumo(lista)}
    except CasaIndisponivel as erro:
        return {"ligada": True, "online": False, "motivo": str(erro), "dispositivos": []}
