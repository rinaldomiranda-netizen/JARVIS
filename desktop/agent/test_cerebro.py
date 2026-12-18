"""Testes do cérebro (Gemini), do cofre e da área Desenvolvedor RMD.

Nenhum teste chama a internet: o envio ao Gemini é substituído por respostas prontas.
"""
import base64
import json

import pytest
from fastapi.testclient import TestClient

import cerebro
import cofre
import main

TOKEN = "t" * 64
CHAVE_FALSA = "AIzaTESTE_0123456789abcdefghijklmnopq"


@pytest.fixture
def ambiente(monkeypatch, tmp_path):
    monkeypatch.setattr(main, "TOKEN", TOKEN)
    monkeypatch.setenv("JARVIS_COFRE_TESTE", "1")
    monkeypatch.setattr(main.app.state, "cofre", cofre.Cofre(tmp_path), raising=False)
    main._dev_sessions.clear()
    main._dev_falhas.update(count=0, until=0.0)
    main._tickets.clear()
    return tmp_path


def client():
    return TestClient(main.app, base_url="http://127.0.0.1:8765")


def auth(dev=None):
    cab = {"X-Jarvis-Token": TOKEN}
    if dev:
        cab["X-Jarvis-Dev"] = dev
    return cab


def entrar(senha="1234"):
    resposta = client().post("/dev/login", json={"senha": senha}, headers=auth())
    assert resposta.status_code == 200, resposta.text
    return resposta.json()["dev"]


def gemini_responde(monkeypatch, conteudo, registro=None):
    def falso(url, corpo, chave, tempo=25):
        if registro is not None:
            registro.append({"url": url, "corpo": corpo, "chave": chave})
        texto = conteudo if isinstance(conteudo, str) else json.dumps(conteudo)
        return {"candidates": [{"content": {"parts": [{"text": texto}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)


# ---------------- cofre e senha ----------------
def test_senha_inicial_e_1234_e_pode_ser_trocada(ambiente):
    c = cofre.Cofre(ambiente)
    assert c.conferir_senha("1234")
    assert not c.conferir_senha("12345")
    c.trocar_senha("1234", "nova-senha")
    assert not c.conferir_senha("1234")
    assert c.conferir_senha("nova-senha")
    salvo = (ambiente / "desenvolvedor-senha.json").read_text()
    assert "nova-senha" not in salvo and "1234" not in salvo


def test_chave_fica_protegida_no_disco(ambiente):
    c = cofre.Cofre(ambiente)
    c.guardar_segredo("gemini_chave", CHAVE_FALSA)
    bruto = (ambiente / "gemini_chave.cofre").read_bytes()
    assert CHAVE_FALSA.encode() not in bruto
    assert c.ler_segredo("gemini_chave") == CHAVE_FALSA


def test_sem_windows_e_sem_modo_teste_o_cofre_recusa(monkeypatch, tmp_path):
    monkeypatch.delenv("JARVIS_COFRE_TESTE", raising=False)
    monkeypatch.setattr(cofre.sys, "platform", "linux")
    with pytest.raises(cofre.CofreIndisponivel):
        cofre.Cofre(tmp_path).guardar_segredo("gemini_chave", CHAVE_FALSA)


def test_ajustes_rejeitam_campos_desconhecidos_e_mantem_ajustes(ambiente):
    c = cofre.Cofre(ambiente)
    with pytest.raises(ValueError):
        c.salvar_ajustes({"senha": "x"})
    with pytest.raises(ValueError):
        c.salvar_ajustes({"voz_gemini": "Kore"})
    novo = c.salvar_ajustes({"modulos_visiveis": ["visao"], "acoes": {"digitar": False}})
    assert novo["modulos_visiveis"] == ["visao", "ajustes"]
    assert novo["acoes"]["digitar"] is False


# ---------------- Desenvolvedor RMD ----------------
def test_area_desenvolvedor_exige_senha(ambiente):
    assert client().get("/dev/ajustes", headers=auth()).status_code == 403
    assert client().post("/dev/login", json={"senha": "0000"}, headers=auth()).status_code == 403
    dev = entrar()
    dados = client().get("/dev/ajustes", headers=auth(dev)).json()
    assert dados["senha_inicial"] is True
    assert dados["gemini_configurada"] is False


def test_login_do_desenvolvedor_bloqueia_depois_de_5_erros(ambiente):
    for _ in range(5):
        assert client().post("/dev/login", json={"senha": "errada"}, headers=auth()).status_code == 403
    assert client().post("/dev/login", json={"senha": "1234"}, headers=auth()).status_code == 429


def test_dev_exige_tambem_a_chave_da_sessao(ambiente):
    dev = entrar()
    assert client().get("/dev/ajustes", headers={"X-Jarvis-Dev": dev}).status_code == 401


def test_chave_do_gemini_nunca_volta_para_a_tela(ambiente):
    dev = entrar()
    r = client().post("/dev/gemini-chave", json={"chave": CHAVE_FALSA}, headers=auth(dev))
    assert r.status_code == 200
    for caminho in ("/dev/ajustes", "/brain/estado"):
        texto = client().get(caminho, headers=auth(dev)).text
        assert CHAVE_FALSA not in texto
    assert client().get("/dev/ajustes", headers=auth(dev)).json()["gemini_configurada"] is True
    assert client().delete("/dev/gemini-chave", headers=auth(dev)).json()["gemini_configurada"] is False


def test_chave_com_caracteres_estranhos_e_recusada(ambiente):
    dev = entrar()
    r = client().post("/dev/gemini-chave", json={"chave": "abc def <script>" + "x" * 20}, headers=auth(dev))
    assert r.status_code == 422


def test_trocar_senha_pela_api(ambiente):
    dev = entrar()
    assert client().post("/dev/senha", json={"atual": "errada", "nova": "abcd"}, headers=auth(dev)).status_code == 403
    assert client().post("/dev/senha", json={"atual": "1234", "nova": "abcd"}, headers=auth(dev)).status_code == 200
    assert client().post("/dev/login", json={"senha": "1234"}, headers=auth()).status_code == 403
    entrar("abcd")


# ---------------- cérebro ----------------
def test_sem_chave_avisa_e_continua_com_comandos_fixos(ambiente):
    r = client().post("/brain/conversar", json={"texto": "qual a capital da França?"}, headers=auth())
    assert r.status_code == 200
    dados = r.json()
    assert dados["origem"] == "offline" and dados["motivo"] == "sem_chave"
    assert "comandos fixos" in dados["resposta"]


def test_sem_internet_avisa_claramente(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)

    def sem_rede(*_a, **_k):
        raise cerebro.urllib.error.URLError("offline")
    monkeypatch.setattr(cerebro.urllib.request, "urlopen", sem_rede)
    dados = client().post("/brain/conversar", json={"texto": "oi"}, headers=auth()).json()
    assert dados["motivo"] == "sem_internet"


def test_conversa_usa_chave_so_no_cabecalho_e_persona_em_portugues(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    registro = []
    gemini_responde(monkeypatch, {"resposta": "Paris, senhor.", "acao": {"tipo": "nenhuma"}, "sensivel": False}, registro)
    r = client().post("/brain/conversar", json={"texto": "capital da França?",
                                                 "historico": [{"quem": "usuario", "texto": "olá"},
                                                               {"quem": "jarvis", "texto": "Olá, senhor."}]},
                      headers=auth())
    dados = r.json()
    assert dados == {"resposta": "Paris, senhor.", "acao": None, "confirmar": False, "origem": "gemini", "modo_simples": False,
                     "lembrou": "", "esqueceu": 0, "agendado": None}
    pedido = registro[0]
    assert CHAVE_FALSA not in pedido["url"] and pedido["chave"] == CHAVE_FALSA
    instrucao = pedido["corpo"]["systemInstruction"]["parts"][0]["text"]
    assert "português do Brasil" in instrucao and '"senhor"' in instrucao
    assert [c["role"] for c in pedido["corpo"]["contents"]] == ["user", "model", "user"]


def test_cabecalho_real_leva_a_chave_e_nao_a_url(monkeypatch):
    capturado = {}

    class Resposta:
        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

        def read(self):
            return b'{"ok": true}'

    def falso(pedido, timeout):
        capturado["url"] = pedido.full_url
        capturado["chave"] = pedido.get_header("X-goog-api-key")
        return Resposta()
    monkeypatch.setattr(cerebro.urllib.request, "urlopen", falso)
    cerebro.postar_json(cerebro.API_BASE + "m:generateContent", {}, CHAVE_FALSA)
    assert capturado["chave"] == CHAVE_FALSA and CHAVE_FALSA not in capturado["url"]


@pytest.mark.parametrize("acao, esperado, confirmar", [
    ({"tipo": "abrir_programa", "programa": "calculator"}, {"type": "app", "app": "calculator", "label": "Calculadora"}, False),
    ({"tipo": "pesquisar", "termo": "clima em Aracaju"},
     {"type": "url", "url": "https://www.google.com/search?q=clima+em+Aracaju", "label": "Pesquisa: clima em Aracaju"}, False),
    ({"tipo": "abrir_site", "url": "g1.globo.com"}, {"type": "url", "url": "https://g1.globo.com", "label": "https://g1.globo.com"}, False),
    ({"tipo": "digitar", "texto": "Bom dia"}, {"type": "type", "text": "Bom dia"}, True),
    ({"tipo": "atalho", "teclas": ["ctrl", "s"]}, {"type": "hotkey", "keys": ["ctrl", "s"], "label": "CTRL + S"}, False),
    ({"tipo": "atalho", "teclas": ["delete"]}, {"type": "hotkey", "keys": ["delete"], "label": "DELETE"}, True),
    ({"tipo": "rolar", "cliques": -5}, {"type": "scroll", "clicks": -5}, False),
    ({"tipo": "pastas", "pasta": "downloads"}, {"type": "folder", "path": "Downloads", "label": "Downloads"}, False),
    ({"tipo": "capturar_tela"}, {"type": "capture"}, False),
])
def test_acoes_permitidas_viram_comandos(ambiente, monkeypatch, acao, esperado, confirmar):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    gemini_responde(monkeypatch, {"resposta": "Feito, senhor.", "acao": acao, "sensivel": False})
    dados = client().post("/brain/conversar", json={"texto": "faça"}, headers=auth()).json()
    assert dados["acao"] == esperado
    assert dados["confirmar"] is confirmar


@pytest.mark.parametrize("acao", [
    {"tipo": "abrir_programa", "programa": "cmd"},
    {"tipo": "abrir_site", "url": "file:///C:/Windows/System32/cmd.exe"},
    {"tipo": "abrir_site", "url": "javascript:alert(1)"},
    {"tipo": "atalho", "teclas": ["win", "r"]},
    {"tipo": "rolar", "cliques": 999},
    {"tipo": "pastas", "pasta": "C:/Windows"},
    {"tipo": "executar", "comando": "format c:"},
    {"tipo": "digitar", "texto": "x" * 3000},
])
def test_acoes_fora_da_lista_sao_barradas(ambiente, monkeypatch, acao):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    gemini_responde(monkeypatch, {"resposta": "Ok.", "acao": acao, "sensivel": False})
    dados = client().post("/brain/conversar", json={"texto": "faça"}, headers=auth()).json()
    assert dados["acao"] is None
    assert "não está liberada" in dados["resposta"]


def test_acao_desligada_pelo_desenvolvedor_e_barrada(ambiente, monkeypatch):
    c = cofre.Cofre(ambiente)
    c.guardar_segredo("gemini_chave", CHAVE_FALSA)
    c.salvar_ajustes({"acoes": {"abrir_programa": False}})
    gemini_responde(monkeypatch, {"resposta": "Abrindo.", "acao": {"tipo": "abrir_programa", "programa": "paint"}, "sensivel": False})
    assert client().post("/brain/conversar", json={"texto": "abre o paint"}, headers=auth()).json()["acao"] is None


def test_sensivel_marcado_pelo_gemini_pede_confirmacao(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    gemini_responde(monkeypatch, {"resposta": "Posso?", "acao": {"tipo": "abrir_site", "url": "https://banco.exemplo.com"}, "sensivel": True})
    assert client().post("/brain/conversar", json={"texto": "pague a conta"}, headers=auth()).json()["confirmar"] is True


def test_resposta_em_texto_solto_vira_fala(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    gemini_responde(monkeypatch, "Claro, senhor.")
    dados = client().post("/brain/conversar", json={"texto": "oi"}, headers=auth()).json()
    assert dados["resposta"] == "Claro, senhor." and dados["acao"] is None


def test_cerebro_exige_chave_da_sessao(ambiente):
    assert client().post("/brain/conversar", json={"texto": "oi"}).status_code == 401
    assert client().post("/brain/falar", json={"texto": "oi"}).status_code == 401


# ---------------- voz do Gemini ----------------
def test_voz_do_gemini_devolve_wav(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    pcm = b"\x00\x01" * 2400
    registro = []

    def falso(url, corpo, chave, tempo=25):
        registro.append(corpo)
        return {"candidates": [{"content": {"parts": [{"inlineData": {"mimeType": "audio/L16;codec=pcm;rate=24000",
                                                                       "data": base64.b64encode(pcm).decode()}}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)
    r = client().post("/brain/falar", json={"texto": "Bom dia, senhor.", "voz": "Orus"}, headers=auth())
    assert r.status_code == 200 and r.headers["content-type"] == "audio/wav"
    assert r.content[:4] == b"RIFF" and r.content[8:12] == b"WAVE" and r.content.endswith(pcm)
    assert registro[0]["generationConfig"]["speechConfig"]["voiceConfig"]["voice"] == "Orus"
    parte = registro[0]["contents"][0]["parts"][0]
    assert parte["text"] == "Bom dia, senhor." and "masculina" in parte["speech_metadata"]["style"]


def test_voz_fora_da_lista_e_recusada(ambiente):
    r = client().post("/brain/falar", json={"texto": "oi", "voz": "Kore"}, headers=auth())
    assert r.status_code == 422


def test_voz_sem_chave_avisa(ambiente):
    r = client().post("/brain/falar", json={"texto": "oi"}, headers=auth())
    assert r.status_code == 424 and r.json()["motivo"] == "sem_chave"


# ---------------- entrada sem copiar a chave ----------------
def test_bilhete_de_uso_unico(ambiente):
    ticket = client().post("/session/ticket", headers=auth()).json()["ticket"]
    r = client().post("/session/redeem", json={"ticket": ticket})
    assert r.status_code == 200 and r.json()["token"] == TOKEN
    assert client().post("/session/redeem", json={"ticket": ticket}).status_code == 401


def test_bilhete_exige_chave_e_nao_aceita_invencao(ambiente):
    assert client().post("/session/ticket").status_code == 401
    assert client().post("/session/redeem", json={"ticket": "x" * 43}).status_code == 401


def test_bilhete_vence(ambiente, monkeypatch):
    ticket = client().post("/session/ticket", headers=auth()).json()["ticket"]
    main._tickets[ticket] = 0.0
    assert client().post("/session/redeem", json={"ticket": ticket}).status_code == 401


# ---------------- correções da conversa e da voz (dezembro) ----------------
def _http(codigo, mensagem):
    import io as _io
    return cerebro.urllib.error.HTTPError("u", codigo, "x", {}, _io.BytesIO(json.dumps({"error": {"message": mensagem}}).encode()))


def test_pedido_usa_modelo_novo_raciocinio_baixo_e_limite_folgado(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    registro = []
    gemini_responde(monkeypatch, {"resposta": "Oi, senhor.", "acao": {"tipo": "nenhuma"}, "sensivel": False}, registro)
    client().post("/brain/conversar", json={"texto": "oi"}, headers=auth())
    config = registro[0]["corpo"]["generationConfig"]
    assert "gemini-3.8-flash:generateContent" in registro[0]["url"]
    assert config["maxOutputTokens"] >= 4096 and config["thinkingConfig"] == {"thinkingLevel": "low"}
    assert "temperature" not in config


def test_modelo_antigo_salvo_passa_para_o_novo(ambiente):
    (ambiente / "desenvolvedor-ajustes.json").write_text(json.dumps({"modelo_ia": "gemini-flash-latest"}), "utf-8")
    assert cofre.Cofre(ambiente).ajustes()["modelo_ia"] == "gemini-3.8-flash"


@pytest.mark.parametrize("resposta, motivo", [
    ({"candidates": [{"content": {"parts": [{"text": ""}]}, "finishReason": "STOP"}]}, "resposta_vazia"),
    ({"candidates": [{"content": {"parts": [{"text": '{"resp'}]}, "finishReason": "MAX_TOKENS"}]}, "resposta_cortada"),
])
def test_resposta_vazia_ou_cortada_nao_vira_pronto(ambiente, monkeypatch, resposta, motivo):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    monkeypatch.setattr(cerebro, "postar_json", lambda *a, **k: resposta)
    dados = client().post("/brain/conversar", json={"texto": "oi"}, headers=auth()).json()
    assert dados["origem"] == "offline" and dados["motivo"] == motivo and "Pronto" not in dados["resposta"]


def test_pedido_recusado_tenta_modo_simples(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    corpos = []

    def falso(url, corpo, chave, tempo=25):
        corpos.append(corpo)
        if "responseSchema" in corpo["generationConfig"]:
            raise cerebro.ErroCerebro("pedido_recusado", "x", "HTTP 400: campo desconhecido")
        return {"candidates": [{"content": {"parts": [{"text": "Paris, senhor."}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)
    dados = client().post("/brain/conversar", json={"texto": "capital da França?"}, headers=auth()).json()
    # completo com pesquisa, completo sem pesquisa, e então o simples (com pesquisa) responde
    assert dados["resposta"] == "Paris, senhor." and dados["modo_simples"] is True and len(corpos) == 3
    assert "tools" in corpos[0] and "tools" not in corpos[1] and "tools" in corpos[2]


def test_conversa_usa_pesquisa_google_e_cidade(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    corpos = []

    def falso(url, corpo, chave, tempo=25):
        corpos.append(corpo)
        return {"candidates": [{"content": {"parts": [{"text": 'Aqui está: {"resposta": "Faz 29 graus em Aracaju, senhor.", "acao": {"tipo": "nenhuma"}, "sensivel": false}'}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)
    dados = client().post("/brain/conversar", json={"texto": "como está o tempo?"}, headers=auth()).json()
    assert dados["resposta"] == "Faz 29 graus em Aracaju, senhor." and len(corpos) == 1
    assert corpos[0]["tools"] == [{"google_search": {}}]
    assert "Aracaju" in corpos[0]["systemInstruction"]["parts"][0]["text"]


def test_raciocinio_adaptativo():
    assert cerebro.nivel_raciocinio("que horas são") == "low"
    assert cerebro.nivel_raciocinio("explique como funciona um motor elétrico") == "medium"


def test_erro_mostra_motivo_tecnico_sem_a_chave(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)

    def recusa(*_a, **_k):
        raise _http(404, "models/x is not found for API version v1beta, key " + CHAVE_FALSA)
    monkeypatch.setattr(cerebro.urllib.request, "urlopen", recusa)
    dados = client().post("/brain/conversar", json={"texto": "oi"}, headers=auth()).json()
    assert dados["motivo"] == "modelo_inexistente" and "HTTP 404" in dados["detalhe"]
    assert CHAVE_FALSA not in json.dumps(dados)
    teste = client().post("/dev/gemini-teste", headers=auth(entrar())).json()
    assert teste["ok"] is False and "HTTP 404" in teste["detalhe"] and CHAVE_FALSA not in json.dumps(teste)


def test_voz_aceita_wav_pronto_e_tenta_formato_classico(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    wav = cerebro.wav_de_pcm(b"\x01\x02" * 1200)
    corpos = []

    def falso(url, corpo, chave, tempo=25):
        corpos.append(corpo)
        if "voice" in corpo["generationConfig"]["speechConfig"]["voiceConfig"]:
            raise cerebro.ErroCerebro("pedido_recusado", "x", "HTTP 400")
        return {"candidates": [{"content": {"parts": [{"inlineData": {"mimeType": "audio/wav", "data": base64.b64encode(wav).decode()}}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)
    r = client().post("/brain/falar", json={"texto": "Bom dia.", "voz": "Charon"}, headers=auth())
    assert r.status_code == 200 and r.content == wav   # sem cabeçalho WAV em dobro
    assert corpos[1]["generationConfig"]["speechConfig"]["voiceConfig"]["prebuiltVoiceConfig"]["voiceName"] == "Charon"


def test_instrucao_pede_resposta_completa_com_data_e_hora():
    import datetime
    texto = cerebro.instrucao_sistema({"tratamento": "senhor", "acoes": {}}, set())
    assert "2 frases curtas" not in texto
    assert "direto ao ponto" in texto and "Pesquisa Google" in texto
    assert "Data e hora agora" in texto
    assert cerebro.agora_texto(datetime.datetime(2026, 12, 17, 15, 5)) == "quinta-feira, 17 de dezembro de 2026, 15:05"


# ---------------- memória ----------------
def test_memoria_guarda_fato_e_usa_na_proxima_conversa(ambiente, monkeypatch):
    cofre.Cofre(ambiente).guardar_segredo("gemini_chave", CHAVE_FALSA)
    gemini_responde(monkeypatch, {"resposta": "Guardado, senhor.", "acao": {"tipo": "nenhuma"}, "sensivel": False,
                                  "lembrar": "O filho do usuário se chama Cassiano.", "esquecer": ""})
    dados = client().post("/brain/conversar", json={"texto": "lembre que meu filho se chama Cassiano"}, headers=auth()).json()
    assert dados["lembrou"] == "O filho do usuário se chama Cassiano."
    estado = client().get("/brain/estado", headers=auth()).json()
    assert estado["memoria"] == {"ativa": True, "fatos": 1, "conversa": 1}
    # JARVIS reiniciado: a tela vem sem histórico, mas a memória e a conversa continuam
    main.app.state.cofre = cofre.Cofre(ambiente)
    registro = []
    gemini_responde(monkeypatch, {"resposta": "Cassiano, senhor.", "acao": {"tipo": "nenhuma"}, "sensivel": False}, registro)
    client().post("/brain/conversar", json={"texto": "como se chama meu filho?"}, headers=auth())
    corpo = registro[0]["corpo"]
    assert "Cassiano" in corpo["systemInstruction"]["parts"][0]["text"]
    assert [c["role"] for c in corpo["contents"]] == ["user", "model", "user"]
    assert "meu filho se chama Cassiano" in corpo["contents"][0]["parts"][0]["text"]


def test_memoria_fica_protegida_e_nao_guarda_segredos(ambiente):
    c = cofre.Cofre(ambiente)
    assert c.lembrar("Prefere respostas curtas.") is True
    assert c.lembrar("prefere respostas curtas.") is False          # repetido
    assert c.lembrar("A senha do banco é 4321") is False
    assert c.lembrar("Meu CPF é 123.456.789-00") is False
    assert c.lembrar("Chave " + CHAVE_FALSA) is False
    bruto = (ambiente / "memoria.cofre").read_bytes()
    assert b"respostas curtas" not in bruto                          # protegida, não em texto aberto
    r = client().post("/memoria", json={"texto": "minha senha é abcd"}, headers=auth())
    assert r.status_code == 422


def test_memoria_esquecer_e_apagar(ambiente):
    c = cofre.Cofre(ambiente)
    c.lembrar("Time do coração: Sergipe.")
    c.lembrar("Mora em Aracaju.")
    assert client().get("/memoria", headers=auth()).json()["fatos"] == ["Time do coração: Sergipe.", "Mora em Aracaju."]
    assert c.esquecer("sergipe") == 1
    assert client().delete("/memoria/0", headers=auth()).json()["removidos"] == 1
    c.lembrar("Gosta de café.")
    client().delete("/memoria", headers=auth())
    assert client().get("/memoria", headers=auth()).json()["fatos"] == []
    assert client().get("/memoria").status_code == 401


def test_instrucao_explica_a_memoria(ambiente):
    texto = cerebro.instrucao_sistema({"acoes": {}}, set(), [{"texto": "Mora em Aracaju."}])
    assert "Mora em Aracaju." in texto and "lembrar" in texto and "esquecer" in texto
    assert "Nunca guarde senhas" in texto
    assert "lembrar" in cerebro.ESQUEMA["properties"] and "esquecer" in cerebro.ESQUEMA["properties"]
