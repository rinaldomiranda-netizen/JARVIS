"""Testes da ponte celular ↔ computador (assinatura, cifra, QR, servidor e ordens)."""
import base64
import json
import secrets
import time
from pathlib import Path

import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient

import cofre
import main
import ponte

CHAVE = secrets.token_bytes(32)


@pytest.fixture
def pareado(tmp_path, monkeypatch):
    c = cofre.Cofre(tmp_path)
    monkeypatch.setattr(cofre, "proteger", lambda b: b)
    monkeypatch.setattr(cofre, "abrir", lambda b: b)
    monkeypatch.setattr(main, "get_cofre", lambda: c)
    monkeypatch.setattr(ponte, "_main", main)
    monkeypatch.setattr(main, "TOKEN", "t" * 40)
    monkeypatch.setattr(ponte, "publicar", lambda *a, **k: True)
    dados = ponte.parear()
    ponte._vistos.clear()
    return base64.b64decode(dados["k"]), dados


def assinar(chave, metodo, caminho, corpo=b"", ts=None, nonce=None):
    ts = str(int((ts or time.time()) * 1000))
    nonce = nonce or secrets.token_urlsafe(16)
    return {"x-j-ts": ts, "x-j-nonce": nonce, "x-j-sig": ponte.assinatura(chave, metodo, caminho, ts, nonce, corpo)}


def test_assinatura_certa_passa_e_repetida_e_recusada():
    cab = assinar(CHAVE, "POST", "/p/rolar", b"{}")
    ponte._vistos.clear()
    ponte.conferir(CHAVE, "POST", "/p/rolar", cab["x-j-ts"], cab["x-j-nonce"], cab["x-j-sig"], b"{}")
    with pytest.raises(HTTPException):
        ponte.conferir(CHAVE, "POST", "/p/rolar", cab["x-j-ts"], cab["x-j-nonce"], cab["x-j-sig"], b"{}")


def test_assinatura_errada_vencida_ou_outro_corpo_e_recusada():
    cab = assinar(CHAVE, "POST", "/p/digitar", b'{"texto":"a"}')
    with pytest.raises(HTTPException):
        ponte.conferir(CHAVE, "POST", "/p/digitar", cab["x-j-ts"], cab["x-j-nonce"], cab["x-j-sig"], b'{"texto":"b"}')
    velho = assinar(CHAVE, "GET", "/p/estado", ts=time.time() - 600)
    with pytest.raises(HTTPException):
        ponte.conferir(CHAVE, "GET", "/p/estado", velho["x-j-ts"], velho["x-j-nonce"], velho["x-j-sig"], b"")
    outra = assinar(secrets.token_bytes(32), "GET", "/p/estado")
    with pytest.raises(HTTPException):
        ponte.conferir(CHAVE, "GET", "/p/estado", outra["x-j-ts"], outra["x-j-nonce"], outra["x-j-sig"], b"")


def test_cifra_ida_e_volta_e_chave_errada_falha():
    texto = ponte.cifrar(CHAVE, {"tipo": "endereco", "url": "https://a.trycloudflare.com"})
    assert ponte.decifrar(CHAVE, texto)["url"] == "https://a.trycloudflare.com"
    with pytest.raises(Exception):
        ponte.decifrar(secrets.token_bytes(32), texto)


def test_qr_tem_a_chave_e_o_canal(pareado):
    chave, dados = pareado
    texto = ponte.texto_qr(dados)
    assert texto.startswith(ponte.PREFIXO_QR)
    carga = json.loads(base64.urlsafe_b64decode(texto[len(ponte.PREFIXO_QR):] + "=="))
    assert base64.b64decode(carga["k"]) == chave and carga["t"].startswith("jarvis-")
    assert "<svg" in ponte.svg_qr(texto)


def test_servidor_recusa_sem_assinatura_e_aceita_assinado(pareado, monkeypatch):
    chave, _ = pareado
    feitos = []
    monkeypatch.setattr(main, "scroll", lambda acao, tok: feitos.append(acao.clicks))
    cli = TestClient(ponte.ponte)
    assert cli.post("/p/rolar", json={"cliques": 3}).status_code == 401
    corpo = json.dumps({"cliques": 3}).encode()
    r = cli.post("/p/rolar", content=corpo, headers={**assinar(chave, "POST", "/p/rolar", corpo), "content-type": "application/json"})
    assert r.status_code == 200 and feitos == [3]


def test_servidor_sem_celular_pareado_recusa(tmp_path, monkeypatch):
    c = cofre.Cofre(tmp_path)
    monkeypatch.setattr(main, "get_cofre", lambda: c)
    monkeypatch.setattr(ponte, "_main", main)
    r = TestClient(ponte.ponte).get("/p/estado", headers=assinar(CHAVE, "GET", "/p/estado"))
    assert r.status_code == 403


def test_ordem_abre_atalho_da_area_de_trabalho(pareado, monkeypatch):
    abertos = []
    monkeypatch.setattr(ponte, "atalhos", lambda: [("RMD Móveis 3D", Path("C:/x/RMD Móveis 3D.lnk")), ("Bloco", Path("C:/x/b.lnk"))])
    monkeypatch.setattr(ponte.os, "startfile", lambda p: abertos.append(p), raising=False)
    r = ponte.executar_ordem("abre o RMD móveis")
    assert r["feito"] and "RMD Móveis 3D" in r["resposta"] and abertos


def test_ordem_sensivel_pede_confirmacao(pareado, monkeypatch):
    monkeypatch.setattr(ponte, "atalhos", lambda: [])
    monkeypatch.setattr(main, "brain_conversar", lambda corpo, tok: {"resposta": "Vou digitar.", "acao": {"type": "type", "text": "oi"}, "confirmar": True})
    feitos = []
    monkeypatch.setattr(main, "type_text", lambda acao, tok: feitos.append(acao.text))
    r = ponte.executar_ordem("escreva oi")
    assert r["confirmar"] and not feitos
    assert ponte.confirmar(r["confirmar"])["feito"] and feitos == ["oi"]


def test_rotas_do_painel_pedem_token(pareado, monkeypatch):
    monkeypatch.setattr(ponte, "parar_tunel", lambda: None)
    cli = TestClient(main.app, base_url="http://127.0.0.1")
    assert cli.post("/ponte/parear").status_code in (401, 503)
    r = cli.post("/ponte/parear", headers={"X-Jarvis-Token": main.TOKEN})
    assert r.status_code == 200 and "<svg" in r.json()["svg"] and r.json()["codigo"].startswith(ponte.PREFIXO_QR)
    assert cli.get("/ponte/estado", headers={"X-Jarvis-Token": main.TOKEN}).json()["pareado"] is True


def test_nao_publica_endereco_de_tunel_ja_trocado(monkeypatch):
    publicados = []
    monkeypatch.setattr(ponte, "publicar", lambda tipo, dados: publicados.append(dados["url"]) or True)
    monkeypatch.setattr(ponte.time, "sleep", lambda s: None)

    class Resp:
        status = 200
        def __enter__(self): return self
        def __exit__(self, *a): return False
    monkeypatch.setattr(ponte.urllib.request, "urlopen", lambda url, timeout=8: Resp())
    ponte._estado["url"] = "https://novo.trycloudflare.com"
    ponte._anunciar("https://velho.trycloudflare.com")
    assert publicados == []
    ponte._anunciar("https://novo.trycloudflare.com")
    assert publicados == ["https://novo.trycloudflare.com"]


def test_nao_publica_endereco_que_nao_responde(monkeypatch):
    publicados = []
    monkeypatch.setattr(ponte, "publicar", lambda tipo, dados: publicados.append(dados["url"]) or True)
    monkeypatch.setattr(ponte.time, "sleep", lambda s: None)

    def falha(url, timeout=8):
        raise OSError("530")
    monkeypatch.setattr(ponte.urllib.request, "urlopen", falha)
    ponte._estado["url"] = "https://morto.trycloudflare.com"
    ponte._anunciar("https://morto.trycloudflare.com")
    assert publicados == []


def test_aviso_de_um_aparelho_vai_para_o_canal(pareado, monkeypatch):
    chave, _ = pareado
    enviados = []
    monkeypatch.setattr(ponte, "publicar", lambda tipo, dados: enviados.append((tipo, dados)) or True)
    cli = TestClient(ponte.ponte)
    corpo = json.dumps({"titulo": "Voz não autorizada", "texto": "Uma senhora tentou abrir o computador pelo tablet.", "origem": "tab1"}).encode()
    r = cli.post("/p/avisar", content=corpo, headers={**assinar(chave, "POST", "/p/avisar", corpo), "content-type": "application/json"})
    assert r.status_code == 200 and r.json()["ok"] is True
    assert enviados == [("aviso", {"titulo": "Voz não autorizada", "texto": "Uma senhora tentou abrir o computador pelo tablet.", "origem": "tab1"})]
    vazio = json.dumps({"texto": "  "}).encode()
    r = cli.post("/p/avisar", content=vazio, headers={**assinar(chave, "POST", "/p/avisar", vazio), "content-type": "application/json"})
    assert r.status_code == 422


def test_diagnostico_dos_aparelhos_vai_para_arquivo(pareado, monkeypatch, tmp_path):
    chave, _ = pareado
    arq = tmp_path / "diag.txt"
    monkeypatch.setattr(ponte, "arquivo_diagnostico", lambda: arq)
    cli = TestClient(ponte.ponte)
    corpo = json.dumps({"aparelho": "celular X · JARVIS 0.7.9", "linhas": ["10:00 · ouviu e vai responder: que horas são"]}).encode()
    r = cli.post("/p/diagnostico", content=corpo, headers={**assinar(chave, "POST", "/p/diagnostico", corpo), "content-type": "application/json"})
    assert r.status_code == 200 and r.json()["linhas"] == 1
    assert "ouviu e vai responder" in arq.read_text(encoding="utf-8")
