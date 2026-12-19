"""Casa do JARVIS: luzes e tomadas da automação residencial (Home Assistant).

A chave do Home Assistant fica no cofre do Windows ("casa" = {url, token}); ela é criada
por um script local e nunca aparece na tela nem vai para a internet. Os nomes amigáveis
vêm do sistema RM Automação (config-dispositivos.json), quando existir.
"""
from __future__ import annotations

import base64
import json
import os
import re
import threading
import time
import unicodedata
import urllib.error
import urllib.parse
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


RESERVAS = ("http://127.0.0.1:18123", "http://192.168.0.20")   # caminho interno do PC (NAT da VM) e o endereço de casa
_viva = {"url": ""}


def _pedir_em(url: str, token: str, metodo: str, caminho: str, corpo: dict | None = None):
    pedido = urllib.request.Request(url + caminho, method=metodo,
                                    data=json.dumps(corpo).encode() if corpo is not None else None,
                                    headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(pedido, timeout=TEMPO) as r:
            return json.loads(r.read().decode("utf-8") or "null")
    except urllib.error.HTTPError as e:
        raise CasaIndisponivel("chave recusada" if e.code in (401, 403) else f"erro {e.code}") from None
    except (urllib.error.URLError, OSError, ValueError):
        raise CasaIndisponivel("central fora do ar") from None


def enderecos(cfg: dict | None = None) -> list[str]:
    """Endereços para tentar, na ordem: o que respondeu por último, o do cofre, o do RM Automação e as reservas."""
    lista = [_viva["url"], (cfg or {}).get("url", ""), str(config_rm().get("base", "")).rstrip("/"), *RESERVAS]
    vistos = []
    for u in lista:
        if u and u.startswith("http") and u not in vistos:
            vistos.append(u)
    return vistos


def _pedir(cfg: dict, metodo: str, caminho: str, corpo: dict | None = None):
    """Fala com a central. Se a rede Wi-Fi da central cair, tenta o caminho interno do computador."""
    ultimo = CasaIndisponivel("central fora do ar")
    for url in enderecos(cfg):
        try:
            r = _pedir_em(url, cfg["token"], metodo, caminho, corpo)
            _viva["url"] = url
            return r
        except CasaIndisponivel as erro:
            if str(erro) != "central fora do ar":
                raise
            ultimo = erro
    _viva["url"] = ""
    raise ultimo


def config_rm() -> dict:
    """Configuração do sistema RM Automação neste computador (endereço da central e acesso de renovação)."""
    arq = Path(os.environ.get("USERPROFILE", str(Path.home()))) / "RM-Automacao" / "config-central.json"
    try:
        dados = json.loads(arq.read_text(encoding="utf-8-sig"))
        return dados if isinstance(dados, dict) else {}
    except (OSError, ValueError):
        return {}


# ------------------------------------------------------------------ conectar a central (sem digitar nada)
def _ws_trocar(url: str, mensagens: list[dict], tempo: float = 15) -> list[dict]:
    """Cliente WebSocket mínimo (só texto, sem extensões) para a API do Home Assistant.
    Manda cada mensagem depois de ler uma resposta; devolve todas as respostas lidas."""
    import os as _os
    import socket
    import struct
    from urllib.parse import urlsplit
    partes = urlsplit(url)
    if partes.scheme != "http":
        raise CasaIndisponivel("só a central local (http) é aceita")
    porta = partes.port or 80
    s = socket.create_connection((partes.hostname, porta), timeout=tempo)
    try:
        chave = base64.b64encode(_os.urandom(16)).decode()
        s.sendall((f"GET /api/websocket HTTP/1.1\r\nHost: {partes.hostname}:{porta}\r\nUpgrade: websocket\r\n"
                   f"Connection: Upgrade\r\nSec-WebSocket-Key: {chave}\r\nSec-WebSocket-Version: 13\r\n\r\n").encode())
        buf = b""
        while b"\r\n\r\n" not in buf:
            parte = s.recv(4096)
            if not parte:
                raise CasaIndisponivel("central fechou a ligação")
            buf += parte
        cab, buf = buf.split(b"\r\n\r\n", 1)
        if b" 101 " not in cab.split(b"\r\n")[0]:
            raise CasaIndisponivel("central recusou a ligação")

        def ler_exato(n: int) -> bytes:
            nonlocal buf
            while len(buf) < n:
                parte = s.recv(65536)
                if not parte:
                    raise CasaIndisponivel("central fechou a ligação")
                buf += parte
            dado, buf = buf[:n], buf[n:]
            return dado

        def ler() -> dict:
            texto = b""
            while True:
                b0, b1 = ler_exato(2)
                n = b1 & 0x7F
                if n == 126:
                    n = struct.unpack(">H", ler_exato(2))[0]
                elif n == 127:
                    n = struct.unpack(">Q", ler_exato(8))[0]
                mascara = ler_exato(4) if b1 & 0x80 else None
                dado = ler_exato(n)
                if mascara:
                    dado = bytes(c ^ mascara[i % 4] for i, c in enumerate(dado))
                op = b0 & 0x0F
                if op == 8:
                    raise CasaIndisponivel("central fechou a ligação")
                if op in (0, 1):
                    texto += dado
                    if b0 & 0x80:
                        return json.loads(texto.decode("utf-8"))

        def mandar(o: dict) -> None:
            dado = json.dumps(o).encode()
            m = _os.urandom(4)
            n = len(dado)
            cab = bytes([0x81]) + (bytes([0x80 | n]) if n < 126 else bytes([0x80 | 126]) + struct.pack(">H", n))
            s.sendall(cab + m + bytes(c ^ m[i % 4] for i, c in enumerate(dado)))

        respostas = []
        for o in mensagens:
            respostas.append(ler())
            mandar(o)
        respostas.append(ler())
        return respostas
    finally:
        s.close()


def conectar(cofre) -> dict:
    """Cria uma chave do Home Assistant só para o JARVIS, usando o acesso que o RM Automação já tem
    neste computador, e guarda no cofre. Nada é digitado nem aparece na tela."""
    rm = config_rm()
    if not rm.get("refresh") or not rm.get("client_id"):
        raise CasaIndisponivel("não achei o RM Automação configurado neste computador")
    erro_rede = None
    for url in enderecos(config(cofre)):
        corpo = urllib.parse.urlencode({"grant_type": "refresh_token", "refresh_token": rm["refresh"],
                                        "client_id": rm["client_id"]}).encode()
        pedido = urllib.request.Request(url + "/auth/token", data=corpo, method="POST",
                                        headers={"Content-Type": "application/x-www-form-urlencoded"})
        try:
            with urllib.request.urlopen(pedido, timeout=TEMPO) as r:
                acesso = json.loads(r.read().decode())["access_token"]
        except urllib.error.HTTPError as e:
            raise CasaIndisponivel(f"a central recusou o acesso do RM Automação (erro {e.code})") from None
        except (urllib.error.URLError, OSError, ValueError, KeyError) as e:
            erro_rede = e
            continue
        nome = "JARVIS " + time.strftime("%Y-%m-%d %H:%M")
        r = _ws_trocar(url, [{"type": "auth", "access_token": acesso},
                             {"id": 1, "type": "auth/long_lived_access_token", "client_name": nome, "lifespan": 3650}])
        if len(r) < 3 or r[1].get("type") != "auth_ok":
            raise CasaIndisponivel("a central não aceitou a autenticação")
        if not r[2].get("success") or len(str(r[2].get("result", ""))) < 20:
            raise CasaIndisponivel("a central não criou a chave: " + str((r[2].get("error") or {}).get("message", ""))[:80])
        principal = str(rm.get("base", "")).rstrip("/") or url
        cofre.guardar_segredo(NOME_SEGREDO, json.dumps({"url": principal, "token": r[2]["result"]}))
        _viva["url"] = url
        _cache["lista"] = None
        return estado(cofre)
    raise CasaIndisponivel("central fora do ar" + (f" ({type(erro_rede).__name__})" if erro_rede else ""))


def desconectar(cofre) -> None:
    cofre.apagar_segredo(NOME_SEGREDO)
    _cache["lista"] = None
    _viva["url"] = ""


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
        return {"ligada": False, "motivo": "sem chave", "dispositivos": [], "automatico": bool(config_rm().get("refresh"))}
    try:
        lista = dispositivos(cofre)
        return {"ligada": True, "online": True, "dispositivos": lista, "resumo": resumo(lista),
                "caminho": "interno do computador" if _viva["url"].startswith("http://127.") else "rede de casa"}
    except CasaIndisponivel as erro:
        return {"ligada": True, "online": False, "motivo": str(erro), "dispositivos": []}
