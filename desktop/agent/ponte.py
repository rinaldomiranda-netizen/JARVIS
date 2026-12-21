"""Ponte do JARVIS: liga o JARVIS do celular ao do computador, em casa ou fora de casa.

Como funciona
- Pareamento: o computador cria uma chave secreta de 256 bits e mostra um QR Code. O celular lê o QR
  e guarda a chave no cofre do Android. A chave nunca passa pela internet.
- Caminho: um servidor pequeno, só da ponte, ouve em 127.0.0.1:8766. Um túnel HTTPS gratuito da
  Cloudflare (cloudflared, "quick tunnel") dá a ele um endereço público temporário.
- Endereço: o computador publica o endereço do túnel CIFRADO (AES-256-GCM com a chave do pareamento)
  num canal do ntfy.sh com nome aleatório. Só quem tem a chave consegue ler.
- Cada pedido do celular é assinado (HMAC-SHA256 com a chave, hora e número único). Sem a assinatura
  certa, nada é feito. Pedidos repetidos ou com mais de 2 minutos são recusados.
- Avisos do computador para o celular vão pelo mesmo canal, cifrados.
- Desconectar o celular apaga a chave: o QR antigo deixa de valer na hora.
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import io
import json
import os
import re
import secrets
import subprocess
import sys
import threading
import time
import unicodedata
import urllib.request
from pathlib import Path

from fastapi import FastAPI, HTTPException, Request, Response
from fastapi.responses import JSONResponse

NTFY = "https://ntfy.sh"
PORTA = int(os.getenv("JARVIS_PONTE_PORT", "8766"))
CLOUDFLARED_URL = "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe"
JANELA_SEGUNDOS = 120
PREFIXO_QR = "JARVIS-PONTE:"
NOME_SEGREDO = "ponte"

_estado = {"url": "", "tunel": "desligado", "erro": "", "ultimo_pedido": 0.0, "pedidos": 0, "publicado": 0.0}
_vistos: dict[str, float] = {}
_trava = threading.Lock()
_processo: subprocess.Popen | None = None
_pendentes: dict[str, dict] = {}
_servidor = None
_main = None          # módulo main (injetado em iniciar), para reaproveitar as ações já validadas
_parar = threading.Event()


# ------------------------------------------------------------------ chaves e cifra
def _cofre():
    global _main
    if _main is None:      # rotas do painel chamadas antes de iniciar() (ou nos testes)
        _main = sys.modules.get("main") or sys.modules["__main__"]
    return _main.get_cofre()


def config() -> dict | None:
    bruto = _cofre().ler_segredo(NOME_SEGREDO)
    try:
        dados = json.loads(bruto) if bruto else None
    except ValueError:
        return None
    if not dados or len(base64.b64decode(dados.get("k", ""))) != 32:
        return None
    return dados


def parear() -> dict:
    """Cria (ou recria) a chave da ponte. A antiga deixa de valer."""
    dados = {"k": base64.b64encode(secrets.token_bytes(32)).decode(), "t": "jarvis-" + secrets.token_hex(12),
             "id": secrets.token_hex(4), "nome": os.environ.get("COMPUTERNAME", "Computador"), "criado": int(time.time())}
    _cofre().guardar_segredo(NOME_SEGREDO, json.dumps(dados))
    return dados


def desparear() -> None:
    _cofre().apagar_segredo(NOME_SEGREDO)
    parar_tunel()
    _estado.update(url="", tunel="desligado")


def texto_qr(dados: dict) -> str:
    carga = {"v": 1, "k": dados["k"], "t": dados["t"], "id": dados["id"], "n": dados["nome"]}
    return PREFIXO_QR + base64.urlsafe_b64encode(json.dumps(carga, separators=(",", ":")).encode()).decode().rstrip("=")


def svg_qr(texto: str) -> str:
    import qrcode
    import qrcode.image.svg
    img = qrcode.make(texto, image_factory=qrcode.image.svg.SvgPathFillImage, box_size=10, border=2,
                      error_correction=qrcode.constants.ERROR_CORRECT_M)
    buf = io.BytesIO()
    img.save(buf)
    return buf.getvalue().decode("utf-8")


def cifrar(chave: bytes, dados: dict) -> str:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    nonce = secrets.token_bytes(12)
    corpo = AESGCM(chave).encrypt(nonce, json.dumps(dados, ensure_ascii=False).encode("utf-8"), b"jarvis-ponte")
    return base64.b64encode(nonce + corpo).decode()


def decifrar(chave: bytes, texto: str) -> dict:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    bruto = base64.b64decode(texto)
    return json.loads(AESGCM(chave).decrypt(bruto[:12], bruto[12:], b"jarvis-ponte").decode("utf-8"))


def assinatura(chave: bytes, metodo: str, caminho: str, ts: str, nonce: str, corpo: bytes) -> str:
    base = "\n".join([metodo.upper(), caminho, ts, nonce, hashlib.sha256(corpo).hexdigest()])
    return hmac.new(chave, base.encode("utf-8"), hashlib.sha256).hexdigest()


def conferir(chave: bytes, metodo: str, caminho: str, ts: str | None, nonce: str | None, sig: str | None, corpo: bytes,
             agora: float | None = None) -> None:
    agora = time.time() if agora is None else agora
    if not ts or not nonce or not sig or not re.fullmatch(r"[A-Za-z0-9_-]{12,64}", nonce):
        raise HTTPException(401, "Pedido sem assinatura.")
    try:
        momento = int(ts) / 1000
    except ValueError:
        raise HTTPException(401, "Hora inválida.")
    if abs(agora - momento) > JANELA_SEGUNDOS:
        raise HTTPException(401, "Pedido vencido. Confira a hora do celular e do computador.")
    esperado = assinatura(chave, metodo, caminho, ts, nonce, corpo)
    if not hmac.compare_digest(esperado, sig):
        raise HTTPException(401, "Assinatura inválida. Conecte o celular de novo pelo QR Code.")
    with _trava:
        for k, v in list(_vistos.items()):
            if v < agora - JANELA_SEGUNDOS * 2:
                _vistos.pop(k, None)
        if nonce in _vistos:
            raise HTTPException(401, "Pedido repetido recusado.")
        _vistos[nonce] = agora


# ------------------------------------------------------------------ canal (ntfy)
def publicar(tipo: str, dados: dict) -> bool:
    cfg = config()
    if not cfg:
        return False
    corpo = cifrar(base64.b64decode(cfg["k"]), {"tipo": tipo, "em": int(time.time()), **dados}).encode()
    pedido = urllib.request.Request(f"{NTFY}/{cfg['t']}", data=corpo, method="POST",
                                    headers={"Title": "JARVIS", "Tags": "jarvis", "Cache": "yes"})
    try:
        with urllib.request.urlopen(pedido, timeout=15) as r:
            return 200 <= r.status < 300
    except Exception as erro:   # sem internet: tenta de novo depois
        _estado["erro"] = f"canal: {type(erro).__name__}"
        return False


def avisar(titulo: str, texto: str) -> bool:
    """Manda um aviso do computador para o celular (aparece como notificação)."""
    return publicar("aviso", {"titulo": str(titulo)[:80], "texto": str(texto)[:400]})


# ------------------------------------------------------------------ túnel
def _pasta() -> Path:
    base = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "JARVIS"
    base.mkdir(parents=True, exist_ok=True)
    return base


def _cloudflared() -> Path:
    destino = _pasta() / "cloudflared.exe"
    if destino.exists() and destino.stat().st_size > 1_000_000:
        return destino
    _estado["tunel"] = "baixando"
    temporario = destino.with_suffix(".baixando")
    with urllib.request.urlopen(CLOUDFLARED_URL, timeout=120) as r, open(temporario, "wb") as f:
        while True:
            bloco = r.read(1 << 16)
            if not bloco:
                break
            f.write(bloco)
    os.replace(temporario, destino)
    return destino


def _rodar_tunel() -> None:
    global _processo
    espera = 5
    while not _parar.is_set():
        if not config():
            _estado["tunel"] = "desligado"
            _parar.wait(10)
            continue
        try:
            exe = _cloudflared()
            _estado["tunel"] = "abrindo"
            flags = 0x08000000 if sys.platform == "win32" else 0     # CREATE_NO_WINDOW
            _processo = subprocess.Popen([str(exe), "tunnel", "--no-autoupdate", "--url", f"http://127.0.0.1:{PORTA}"],
                                         stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True,
                                         encoding="utf-8", errors="replace", creationflags=flags)
            for linha in _processo.stderr:
                achou = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", linha)
                if achou and achou.group(0) != _estado["url"]:
                    _estado.update(url=achou.group(0), tunel="ligado", erro="")
                    threading.Thread(target=_anunciar, args=(achou.group(0),), daemon=True).start()
                if _parar.is_set():
                    break
            _processo.wait(timeout=5)
        except Exception as erro:
            _estado.update(tunel="falhou", erro=f"túnel: {type(erro).__name__}: {str(erro)[:120]}")
        _estado["url"] = ""
        if not _parar.is_set():
            _parar.wait(espera)
            espera = min(espera * 2, 120)


def _anunciar(url: str | None = None) -> None:
    """Publica o endereço do túnel só depois de conferir que ele responde, e só se ainda for o atual.
    (Antes, um endereço de um túnel já fechado podia ser publicado por último e o celular recebia erro 1033.)"""
    url = url or _estado["url"]
    for _ in range(24):
        if url != _estado["url"]:
            return                         # túnel trocado enquanto esperava: este endereço morreu
        try:
            with urllib.request.urlopen(url + "/p/ola", timeout=8) as r:
                if r.status == 200:
                    break
        except Exception:
            time.sleep(3)
    else:
        return                             # nunca respondeu: não publica endereço morto
    if url == _estado["url"] and publicar("endereco", {"url": url}):
        _estado["publicado"] = time.time()


def _reanunciar() -> None:
    # O ntfy guarda as mensagens por 12 horas: republica o endereço a cada 6 horas.
    while not _parar.wait(600):
        if _estado["url"] and time.time() - _estado["publicado"] > 6 * 3600:
            _anunciar(_estado["url"])


def parar_tunel() -> None:
    global _processo
    _estado["url"] = ""
    if _processo and _processo.poll() is None:
        _processo.terminate()
    _processo = None


# ------------------------------------------------------------------ ações vindas do celular
def _normalizar(texto: str) -> str:
    texto = unicodedata.normalize("NFD", texto.lower())
    return re.sub(r"[^a-z0-9 ]+", " ", "".join(c for c in texto if unicodedata.category(c) != "Mn")).strip()


def atalhos() -> list[tuple[str, Path]]:
    """Atalhos da Área de Trabalho e do menu Iniciar (os programas que o usuário já usa)."""
    pastas = [Path.home() / "Desktop", Path.home() / "OneDrive" / "Desktop", Path.home() / "OneDrive" / "Área de Trabalho",
              Path(os.environ.get("PUBLIC", "C:/Users/Public")) / "Desktop",
              Path(os.environ.get("APPDATA", "")) / "Microsoft/Windows/Start Menu/Programs",
              Path(os.environ.get("PROGRAMDATA", "C:/ProgramData")) / "Microsoft/Windows/Start Menu/Programs"]
    vistos, lista = set(), []
    for pasta in pastas:
        if not pasta.is_dir():
            continue
        for arq in list(pasta.glob("*.lnk")) + list(pasta.glob("*.url")) + list(pasta.glob("*/*.lnk")):
            nome = arq.stem
            if nome.lower() in vistos or "desinstal" in nome.lower() or "uninstall" in nome.lower():
                continue
            vistos.add(nome.lower())
            lista.append((nome, arq))
    return lista


def achar_atalho(pedido: str) -> tuple[str, Path] | None:
    alvo = _normalizar(pedido)
    alvo = re.sub(r"^(o|a|os|as|programa|aplicativo|app|sistema)\s+", "", alvo)
    if len(alvo) < 3:
        return None
    melhor, nota = None, 0.0
    for nome, caminho in atalhos():
        n = _normalizar(nome)
        if n == alvo:
            return nome, caminho
        palavras = [p for p in alvo.split() if len(p) > 2]
        if not palavras:
            continue
        acertos = sum(1 for p in palavras if p in n) / len(palavras)
        if alvo in n:
            acertos += 0.5
        if acertos > nota:
            melhor, nota = (nome, caminho), acertos
    return melhor if nota >= 0.75 else None


ABRIR = re.compile(r"^(abr[ae]|abrir|abre|inici[ae]r?|execut[ae]r?|rod[ae]r?|lig[ae]r?)\s+(.+)$")


def executar_ordem(texto: str) -> dict:
    texto = re.sub(r"\s+", " ", str(texto or "")).strip()[:500]
    if not texto:
        raise HTTPException(422, "Ordem vazia.")
    try:
        da_casa = _main.casa.executar(_main.get_cofre(), texto)
    except Exception:
        da_casa = None
    if da_casa:
        _main_log("Celular: " + da_casa["resposta"])
        return {"resposta": da_casa["resposta"], "feito": bool(da_casa.get("feito"))}
    norm = _normalizar(texto)
    m = ABRIR.match(norm)
    if m:
        achado = achar_atalho(m.group(2))
        if achado:
            nome, caminho = achado
            os.startfile(str(caminho))       # noqa: S606 — atalho do próprio usuário
            _main_log(f"Celular abriu {nome}")
            return {"resposta": f"Abrindo {nome} no computador, senhor.", "feito": True}
    corpo = _main.PedidoCerebro(texto=texto, historico=[])
    dados = _main.brain_conversar(corpo, _main.TOKEN)
    if isinstance(dados, Response):
        try:
            return {"resposta": json.loads(dados.body).get("resposta", "Não consegui pensar agora."), "feito": False}
        except Exception:
            return {"resposta": "Não consegui falar com a inteligência do computador agora.", "feito": False}
    acao = dados.get("acao") or {}
    resposta = dados.get("resposta", "")
    if acao.get("type") in (None, "module", "capture"):
        return {"resposta": resposta, "feito": False}
    if dados.get("confirmar"):
        pid = secrets.token_urlsafe(9)
        _pendentes[pid] = {"acao": acao, "em": time.time()}
        return {"resposta": resposta + " Confirme no celular para eu fazer.", "confirmar": pid, "feito": False}
    _fazer(acao)
    return {"resposta": resposta, "feito": True}


def confirmar(pid: str) -> dict:
    item = _pendentes.pop(pid, None)
    if not item or time.time() - item["em"] > 300:
        raise HTTPException(404, "Esse pedido de confirmação venceu. Peça de novo.")
    _fazer(item["acao"])
    return {"resposta": "Feito, senhor.", "feito": True}


def _fazer(acao: dict) -> None:
    m, tok, tipo = _main, _main.TOKEN, acao.get("type")
    if tipo == "app":
        m.open_app(m.LaunchAction(app=acao["app"]), tok)
    elif tipo == "url":
        m.open_url(m.UrlAction(url=acao["url"]), tok)
    elif tipo == "type":
        m.type_text(m.TypeAction(text=acao["text"]), tok)
    elif tipo == "hotkey":
        m.hotkey(m.HotkeyAction(keys=acao["keys"]), tok)
    elif tipo == "scroll":
        m.scroll(m.ScrollAction(clicks=int(acao["clicks"])), tok)
    elif tipo == "folder":
        destino = (Path.home() / acao.get("path", ".")).resolve()
        if destino.is_relative_to(Path.home().resolve()) and destino.is_dir():
            os.startfile(str(destino))       # noqa: S606
    _main_log(f"Celular pediu: {tipo}")


def _main_log(texto: str) -> None:
    try:
        _estado["ultimo"] = texto
    except Exception:
        pass


# ------------------------------------------------------------------ servidor da ponte
ponte = FastAPI(title="JARVIS Ponte", docs_url=None, redoc_url=None, openapi_url=None)


@ponte.middleware("http")
async def _seguranca(request: Request, chamar):
    if request.url.path == "/p/ola":
        return JSONResponse({"ok": True})
    cfg = config()
    if not cfg:
        return JSONResponse({"detail": "Nenhum celular conectado."}, status_code=403)
    corpo = await request.body()
    caminho = request.url.path + (("?" + request.url.query) if request.url.query else "")
    try:
        conferir(base64.b64decode(cfg["k"]), request.method, caminho, request.headers.get("x-j-ts"),
                 request.headers.get("x-j-nonce"), request.headers.get("x-j-sig"), corpo)
    except HTTPException as erro:
        return JSONResponse({"detail": erro.detail}, status_code=erro.status_code)
    _estado["ultimo_pedido"] = time.time()
    _estado["pedidos"] += 1

    async def receber():
        return {"type": "http.request", "body": corpo, "more_body": False}
    request._receive = receber          # o corpo já foi lido para conferir a assinatura
    resposta = await chamar(request)
    resposta.headers["Cache-Control"] = "no-store"
    return resposta


def _tela_tamanho() -> tuple[int, int]:
    import mss
    with mss.mss() as sct:
        mon = sct.monitors[1]
        return mon["width"], mon["height"]


def _ponto(corpo: dict) -> tuple[int, int]:
    w, h = _tela_tamanho()
    x = min(max(float(corpo.get("x", 0)), 0.0), 1.0)
    y = min(max(float(corpo.get("y", 0)), 0.0), 1.0)
    return min(w - 1, int(x * w)), min(h - 1, int(y * h))


@ponte.get("/p/estado")
def p_estado():
    w, h = _tela_tamanho()
    cfg = config() or {}
    return {"ok": True, "nome": cfg.get("nome", "Computador"), "versao": _main.APP_VERSION, "tela": [w, h],
            "inteligencia": _main.get_cofre().tem_segredo("gemini_chave")}


@ponte.get("/p/tela")
def p_tela(largura: int = 1280, qualidade: int = 60):
    import mss
    from PIL import Image
    largura = max(320, min(int(largura), 2560))
    qualidade = max(25, min(int(qualidade), 90))
    with mss.mss() as sct:
        shot = sct.grab(sct.monitors[1])
        img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")
    if img.width > largura:
        img = img.resize((largura, int(img.height * largura / img.width)))
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=qualidade, optimize=False)
    return Response(buf.getvalue(), media_type="image/jpeg")


@ponte.post("/p/clique")
async def p_clique(request: Request):
    corpo = await request.json()
    x, y = _ponto(corpo)
    botao = corpo.get("botao", "left") if corpo.get("botao") in ("left", "right", "middle") else "left"
    cliques = 2 if corpo.get("cliques") == 2 else 1
    _main.click(_main.PointAction(x=x, y=y, button=botao, clicks=cliques), _main.TOKEN)
    return {"ok": True}


@ponte.post("/p/mover")
async def p_mover(request: Request):
    x, y = _ponto(await request.json())
    _main.move(_main.PointAction(x=x, y=y), _main.TOKEN)
    return {"ok": True}


@ponte.post("/p/rolar")
async def p_rolar(request: Request):
    corpo = await request.json()
    _main.scroll(_main.ScrollAction(clicks=max(-20, min(20, int(corpo.get("cliques", 0))))), _main.TOKEN)
    return {"ok": True}


@ponte.post("/p/digitar")
async def p_digitar(request: Request):
    corpo = await request.json()
    _main.type_text(_main.TypeAction(text=str(corpo.get("texto", ""))[:2000]), _main.TOKEN)
    return {"ok": True}


@ponte.post("/p/tecla")
async def p_tecla(request: Request):
    corpo = await request.json()
    _main.hotkey(_main.HotkeyAction(keys=[str(k).lower() for k in corpo.get("teclas", [])][:4]), _main.TOKEN)
    return {"ok": True}


@ponte.post("/p/ordem")
async def p_ordem(request: Request):
    corpo = await request.json()
    import anyio
    return await anyio.to_thread.run_sync(executar_ordem, str(corpo.get("texto", "")))


@ponte.get("/p/casa")
def p_casa():
    import presenca
    return {**_main.casa.estado(_main.get_cofre()), "presenca": presenca.estado()}


@ponte.post("/p/presenca")
async def p_presenca(request: Request):
    """O celular do dono conta o endereço público da internet dele (em casa = o mesmo do computador)."""
    import re as _re
    import anyio
    import presenca
    corpo = await request.json()
    ip = str(corpo.get("ip", "")).strip()
    if not _re.fullmatch(r"\d{1,3}(\.\d{1,3}){3}", ip):
        return JSONResponse({"detail": "endereço inválido"}, status_code=422)
    return await anyio.to_thread.run_sync(lambda: presenca.informar(ip))


@ponte.post("/p/avisar")
async def p_avisar(request: Request):
    """Um aparelho da casa (celular ou tablet) avisa o dono: por exemplo, voz não autorizada tentou usar o JARVIS."""
    corpo = await request.json()
    titulo = str(corpo.get("titulo", "JARVIS")).strip()[:80] or "JARVIS"
    texto = str(corpo.get("texto", "")).strip()[:400]
    origem = str(corpo.get("origem", "")).strip()[:40]
    if not texto:
        return JSONResponse({"detail": "aviso vazio"}, status_code=422)
    import anyio
    ok = await anyio.to_thread.run_sync(lambda: publicar("aviso", {"titulo": titulo, "texto": texto, "origem": origem}))
    _AVISOS_RECEBIDOS.append({"titulo": titulo, "texto": texto, "em": int(time.time())})
    del _AVISOS_RECEBIDOS[:-20]
    return {"ok": bool(ok)}


_AVISOS_RECEBIDOS: list = []


def arquivo_diagnostico():
    """Registro dos aparelhos fica na pasta JARVIS da Área de Trabalho (se existir), para achar defeitos."""
    from pathlib import Path
    for base in (Path.home() / "Desktop" / "JARVIS", Path.home() / "OneDrive" / "Desktop" / "JARVIS"):
        if base.is_dir():
            return base / "diagnostico_aparelhos.txt"
    pasta = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "JARVIS" / "dados"
    pasta.mkdir(parents=True, exist_ok=True)
    return pasta / "diagnostico_aparelhos.txt"


@ponte.post("/p/diagnostico")
async def p_diagnostico(request: Request):
    """Celular/tablet mandam o que aconteceu na escuta, na conversa e na voz (sem chaves: já vêm limpos)."""
    corpo = await request.json()
    aparelho = str(corpo.get("aparelho", "aparelho"))[:80]
    linhas = [str(x)[:300] for x in (corpo.get("linhas") or [])][:200]
    if not linhas:
        return {"ok": True, "linhas": 0}
    arq = arquivo_diagnostico()
    try:
        if arq.exists() and arq.stat().st_size > 400_000:
            antigo = arq.read_text(encoding="utf-8", errors="replace")
            arq.write_text(antigo[-200_000:], encoding="utf-8")
        with arq.open("a", encoding="utf-8") as f:
            f.write(f"\n== {aparelho}\n" + "\n".join(linhas) + "\n")
    except OSError as e:
        return JSONResponse({"detail": f"não gravou: {e}"}, status_code=500)
    return {"ok": True, "linhas": len(linhas)}


@ponte.post("/p/casa/comando")
async def p_casa_comando(request: Request):
    corpo = await request.json()
    import anyio
    if corpo.get("id") == "todas":
        acao = _main.ComandoCasaTodas(acao=corpo.get("acao", ""))
        return await anyio.to_thread.run_sync(lambda: _main.casa_todas(acao, _main.TOKEN))
    pedido = _main.ComandoCasa(id=str(corpo.get("id", "")), acao=corpo.get("acao", ""))
    return await anyio.to_thread.run_sync(lambda: _main.casa_comando(pedido, _main.TOKEN))


@ponte.post("/p/confirmar")
async def p_confirmar(request: Request):
    corpo = await request.json()
    return confirmar(str(corpo.get("id", "")))


# ------------------------------------------------------------------ início
def estado() -> dict:
    cfg = config()
    conectado = bool(cfg)
    recente = time.time() - _estado["ultimo_pedido"] < 120
    return {"pareado": conectado, "tunel": _estado["tunel"], "online": bool(_estado["url"]), "erro": _estado["erro"],
            "celular_ativo": recente, "pedidos": _estado["pedidos"], "nome": (cfg or {}).get("nome", "")}


def iniciar(modulo_main) -> None:
    """Liga o servidor da ponte e o túnel em segundo plano (o túnel só abre com um celular pareado)."""
    global _main, _servidor
    _main = modulo_main
    import uvicorn
    cfg = uvicorn.Config(ponte, host="127.0.0.1", port=PORTA, access_log=False, log_level="warning")
    _servidor = uvicorn.Server(cfg)
    _servidor.install_signal_handlers = lambda: None
    threading.Thread(target=_servidor.run, daemon=True, name="ponte-servidor").start()
    threading.Thread(target=_rodar_tunel, daemon=True, name="ponte-tunel").start()
    threading.Thread(target=_reanunciar, daemon=True, name="ponte-anuncio").start()


def encerrar() -> None:
    _parar.set()
    parar_tunel()
    try:
        avisar("JARVIS", "O JARVIS do computador foi desligado.")
    except Exception:
        pass
