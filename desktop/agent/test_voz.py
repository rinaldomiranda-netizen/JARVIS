"""Testes da voz: falas guardadas, troca de modelo e reserva do Azure. Nada aqui usa a internet."""
import base64

import pytest

import cerebro
import cofre
import voz
from test_cerebro import CHAVE_FALSA, ambiente, auth, client, entrar  # noqa: F401

WAV = cerebro.wav_de_pcm(b"\x01\x02" * 1200)
AZ = "a" * 32


@pytest.fixture(autouse=True)
def limpo(monkeypatch, tmp_path):
    voz._pausa.clear()
    monkeypatch.setattr(voz, "PACOTE", tmp_path / "pacote")
    monkeypatch.setattr(voz.Guardadas.__init__, "__defaults__", (tmp_path / "pacote",))


def gemini(monkeypatch, sem_cota=()):
    usados = []

    def falso(url, corpo, chave, tempo=25):
        modelo = url.split("/models/")[1].split(":")[0]
        usados.append(modelo)
        if modelo in sem_cota:
            raise cerebro.ErroCerebro("limite", "limite", "HTTP 429")
        return {"candidates": [{"content": {"parts": [{"inlineData": {"mimeType": "audio/wav", "data": base64.b64encode(WAV).decode()}}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)
    return usados


def falar(texto, **extra):
    return client().post("/brain/falar", json={"texto": texto, "voz": "Charon", **extra}, headers=auth())


def test_frase_fixa_toca_guardada_na_segunda_vez(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    usados = gemini(monkeypatch)
    assert falar("Voltando.", fixa=True).headers["x-jarvis-voz"] == "gemini"
    r = falar("voltando.", fixa=True)
    assert r.headers["x-jarvis-voz"] == "guardada" and r.content == WAV and len(usados) == 1


def test_conversa_so_e_guardada_quando_se_repete_e_o_texto_nao_fica_no_disco(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    usados = gemini(monkeypatch)
    for _ in range(3):
        r = falar("Hoje faz sol em Aracaju.")
    assert r.headers["x-jarvis-voz"] == "guardada" and len(usados) == 2
    assert "sol" not in (ambiente / "vozes" / "vistas.txt").read_text()


def test_limite_passa_pelos_tres_modelos_e_lembra_quem_acabou(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    usados = gemini(monkeypatch, sem_cota=voz.MODELOS_VOZ[:2])
    assert falar("Primeira.").status_code == 200 and usados == list(voz.MODELOS_VOZ)
    usados.clear()
    assert falar("Segunda.").status_code == 200 and usados == [voz.MODELOS_VOZ[2]]


def test_azure_entra_so_quando_os_tres_acabam(ambiente, monkeypatch):
    c = cofre.Cofre(ambiente)
    c.guardar_segredo("gemini_chave", CHAVE_FALSA)
    gemini(monkeypatch, sem_cota=voz.MODELOS_VOZ)
    assert falar("Oi.").json()["motivo"] == "limite"      # sem a chave do Azure: avisa, como antes
    dev = entrar()
    assert client().post("/dev/azure-chave", json={"chave": AZ}, headers=auth(dev)).json()["azure_configurada"]
    pedidos = []
    monkeypatch.setattr(voz, "azure", lambda *a: pedidos.append(a) or WAV)
    r = falar("Oi.")
    assert r.headers["x-jarvis-voz"] == "azure" and pedidos[0][1:] == ("pt-BR-AntonioNeural", "brazilsouth", AZ)
    assert not list((ambiente / "vozes").glob("*.wav"))   # a reserva não vira a voz gravada
    assert AZ not in client().get("/dev/ajustes", headers=auth(dev)).text


def test_ajustes_do_azure(ambiente):
    c = cofre.Cofre(ambiente)
    assert c.salvar_ajustes({"azure_regiao": "Brazil South", "azure_voz": "pt-BR-FabioNeural"})["azure_regiao"] == "brazilsouth"
    with pytest.raises(ValueError):
        c.salvar_ajustes({"azure_regiao": "x.evil.com/"})
    assert b"&amp;" in voz.ssml("Tom & Jerry", voz.VOZES_AZURE[0])


def test_pacote_de_frases_vem_no_programa(tmp_path):
    import pathlib
    guardadas = voz.Guardadas(tmp_path, pathlib.Path(voz.__file__).parent / "ui" / "falas")
    for frase in ("Pois não, senhor?", "Apaguei todas as luzes, senhor.", "Estou ouvindo, senhor.", "Vire à direita agora."):
        assert guardadas.ler(frase, "Charon")[:4] == b"RIFF"
