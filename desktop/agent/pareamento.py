"""Emparelhamento automático: celular ou tablet na mesma rede Wi-Fi se conecta ao JARVIS do computador sem QR Code.

Como funciona
- Aparelhos na mesma rede de casa saem para a internet pelo mesmo endereço público. O computador e o aparelho
  usam esse endereço para achar o mesmo "ponto de encontro" no ntfy.sh (canal jarvis-par-<hash do endereço>).
- O aparelho manda um pedido com uma chave pública ECDH (P-256). O computador responde com a sua.
  Dos dois lados sai o mesmo segredo e o mesmo código de 6 dígitos, mostrado no aparelho e no computador.
- Nada é entregue sem a pessoa tocar em PERMITIR no computador (conferindo o código). Só então o computador
  manda a chave da ponte, cifrada (AES-256-GCM) com o segredo ECDH. Quem só escuta o canal não consegue ler.
- O mesmo computador pode ter vários aparelhos (celular e tablet) com a mesma chave da ponte.
"""
from __future__ import annotations

import base64
import hashlib
import json
import re
import secrets
import threading
import time
import urllib.request

NTFY = "https://ntfy.sh"
VALIDADE = 180          # segundos que um pedido fica esperando o PERMITIR
AAD = b"jarvis-par"
_RID = re.compile(r"^[0-9a-f]{16}$")

_pedidos: dict[str, dict] = {}
_trava = threading.Lock()
_parar = threading.Event()
_estado = {"canal": "", "ip": "", "erro": "", "ouvindo": False}
_ponte = None           # módulo ponte (injetado em iniciar)


# ------------------------------------------------------------------ protocolo (igual ao do Android)
def canal_de(ip: str) -> str:
    return "jarvis-par-" + hashlib.sha256(("jarvis-rmd|" + ip.strip()).encode()).hexdigest()[:24]


def codigo(pub_pc: bytes, pub_aparelho: bytes) -> str:
    d = hashlib.sha256(pub_pc + pub_aparelho).digest()
    return f"{int.from_bytes(d[:4], 'big') % 1_000_000:06d}"


def nova_chave():
    from cryptography.hazmat.primitives.asymmetric import ec
    return ec.generate_private_key(ec.SECP256R1())


def pub_der(privada) -> bytes:
    from cryptography.hazmat.primitives import serialization
    return privada.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)


def segredo(privada, pub_outro: bytes) -> bytes:
    from cryptography.hazmat.primitives import serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    outro = serialization.load_der_public_key(pub_outro)
    if not isinstance(outro, ec.EllipticCurvePublicKey) or outro.curve.name != "secp256r1":
        raise ValueError("chave do aparelho inválida")
    return hashlib.sha256(privada.exchange(ec.ECDH(), outro) + AAD).digest()


def fechar(chave: bytes, dados: dict) -> str:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    nonce = secrets.token_bytes(12)
    return base64.b64encode(nonce + AESGCM(chave).encrypt(nonce, json.dumps(dados).encode(), AAD)).decode()


def abrir(chave: bytes, texto: str) -> dict:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    b = base64.b64decode(texto)
    return json.loads(AESGCM(chave).decrypt(b[:12], b[12:], AAD))


# ------------------------------------------------------------------ rede
def ip_publico() -> str:
    for url in ("https://api.ipify.org", "https://ipv4.icanhazip.com"):
        try:
            with urllib.request.urlopen(url, timeout=10) as r:
                ip = r.read().decode().strip()
                if re.fullmatch(r"\d{1,3}(\.\d{1,3}){3}", ip):
                    return ip
        except Exception:
            continue
    return ""


def _mandar(canal: str, dados: dict) -> bool:
    pedido = urllib.request.Request(f"{NTFY}/{canal}", data=json.dumps({"j": "par", **dados}).encode(), method="POST",
                                    headers={"Cache": "yes"})
    try:
        with urllib.request.urlopen(pedido, timeout=15) as r:
            return 200 <= r.status < 300
    except Exception as erro:
        _estado["erro"] = f"canal: {type(erro).__name__}"
        return False


def receber(canal: str, mensagem: dict, agora: float | None = None) -> dict | None:
    """Trata um pedido que chegou pelo ponto de encontro. Devolve o pedido guardado (ou None se for ignorado)."""
    agora = time.time() if agora is None else agora
    if mensagem.get("j") != "par" or mensagem.get("tipo") != "pedido":
        return None
    rid = str(mensagem.get("rid", ""))
    nome = re.sub(r"[^\w .\-()]", "", str(mensagem.get("nome", "Aparelho")), flags=re.UNICODE)[:40].strip() or "Aparelho"
    try:
        pub_ap = base64.b64decode(str(mensagem.get("pub", "")))
    except Exception:
        return None
    if not _RID.match(rid) or not 60 <= len(pub_ap) <= 200:
        return None
    with _trava:
        if rid in _pedidos or len(_pedidos) >= 5:
            return None
    privada = nova_chave()
    try:
        chave = segredo(privada, pub_ap)
    except Exception:
        return None
    meu = pub_der(privada)
    pedido = {"rid": rid, "nome": nome, "codigo": codigo(meu, pub_ap), "chave": chave, "canal": canal, "criado": agora}
    with _trava:
        _pedidos[rid] = pedido
    _mandar(canal, {"tipo": "oferta", "rid": rid, "pub": base64.b64encode(meu).decode(), "pc": _nome_pc()})
    return pedido


def _nome_pc() -> str:
    import os
    return os.environ.get("COMPUTERNAME", "Computador")[:40]


def _limpar(agora: float | None = None) -> None:
    agora = time.time() if agora is None else agora
    with _trava:
        for rid, p in list(_pedidos.items()):
            if agora - p["criado"] > VALIDADE:
                _pedidos.pop(rid, None)


def pendentes() -> list[dict]:
    _limpar()
    with _trava:
        return [{"rid": p["rid"], "nome": p["nome"], "codigo": p["codigo"],
                 "segundos": max(0, int(VALIDADE - (time.time() - p["criado"])))} for p in _pedidos.values()]


def responder(rid: str, permitir: bool) -> dict:
    _limpar()
    with _trava:
        p = _pedidos.pop(rid, None)
    if not p:
        return {"ok": False, "motivo": "O pedido expirou. Peça de novo no aparelho."}
    if not permitir:
        _mandar(p["canal"], {"tipo": "recusado", "rid": rid})
        return {"ok": True, "permitido": False}
    cfg = _ponte.config()
    if not cfg:
        cfg = _ponte.parear()
        _ponte.parar_tunel()       # o túnel reabre e anuncia o endereço no canal desta chave
    carga = {"k": cfg["k"], "t": cfg["t"], "id": cfg["id"], "n": cfg.get("nome", _nome_pc())}
    ok = _mandar(p["canal"], {"tipo": "chave", "rid": rid, "c": fechar(p["chave"], carga)})
    return {"ok": ok, "permitido": True, "nome": p["nome"],
            "motivo": "" if ok else "Sem internet para entregar a chave. Tente de novo."}


# ------------------------------------------------------------------ escuta
def _escutar() -> None:
    espera = 5
    desde = str(int(time.time()) - 5)   # o ntfy só aceita duração, data ou id (não "now")
    ip_em = 0.0
    while not _parar.is_set():
        if time.time() - ip_em > 600 or not _estado["ip"]:
            ip = ip_publico()
            ip_em = time.time()
            if ip and ip != _estado["ip"]:
                _estado.update(ip=ip, canal=canal_de(ip))
                desde = str(int(time.time()) - 5)   # o ntfy só aceita duração, data ou id (não "now")
        if not _estado["canal"]:
            _estado["ouvindo"] = False
            _parar.wait(30)
            continue
        try:
            url = f"{NTFY}/{_estado['canal']}/json?since={desde}"
            with urllib.request.urlopen(url, timeout=75) as r:
                _estado.update(ouvindo=True, erro="")
                espera = 5
                inicio = time.time()
                for linha in r:
                    if _parar.is_set() or time.time() - inicio > 600:
                        break
                    try:
                        o = json.loads(linha)
                    except ValueError:
                        continue
                    if o.get("event") != "message":
                        continue
                    desde = o.get("id") or desde
                    try:
                        msg = json.loads(o.get("message", ""))
                    except ValueError:
                        continue
                    if isinstance(msg, dict) and time.time() - float(o.get("time", 0)) < VALIDADE:
                        receber(_estado["canal"], msg)
        except Exception as erro:
            _estado.update(ouvindo=False, erro=f"escuta: {type(erro).__name__}")
            _parar.wait(espera)
            espera = min(espera * 2, 120)


def estado() -> dict:
    return {"ouvindo": _estado["ouvindo"], "erro": _estado["erro"]}


def iniciar(modulo_ponte) -> None:
    global _ponte
    _ponte = modulo_ponte
    threading.Thread(target=_escutar, daemon=True, name="pareamento-auto").start()


def encerrar() -> None:
    _parar.set()
