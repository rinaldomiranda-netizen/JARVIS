"""Cérebro do JARVIS: conversa e decisões com o Gemini.

O que não é um comando fixo vai para o Gemini, com um histórico curto. O Gemini
devolve uma resposta curta (para ser falada) e, quando for o caso, uma ação.
A ação só passa se estiver na lista de ações permitidas do JARVIS e nos ajustes
do Desenvolvedor RMD; quem executa é a interface, pelas mesmas rotas protegidas
de sempre. Sem chave ou sem internet, o JARVIS continua com os comandos fixos.
"""
from __future__ import annotations

import base64
import io
import json
import re
import socket
import struct
import urllib.error
import urllib.request
from urllib.parse import quote_plus, urlsplit

API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
TEMPO_LIMITE = 25
NOME_CHAVE = "gemini_chave"

PROGRAMAS = {"notepad": "Bloco de Notas", "calculator": "Calculadora", "explorer": "Explorador de Arquivos",
             "paint": "Paint", "word": "Word", "excel": "Excel", "powerpoint": "PowerPoint"}
PASTAS = {"documentos": ("Documents", "Documentos"), "downloads": ("Downloads", "Downloads"),
          "area_de_trabalho": ("Desktop", "Área de Trabalho"), "imagens": ("Pictures", "Imagens"),
          "musicas": ("Music", "Músicas"), "videos": ("Videos", "Vídeos"), "usuario": (".", "pasta do usuário")}
MODULOS = ("visao", "controle", "arquivos", "programas", "web", "sessao", "ajustes")
TECLAS_SENSIVEIS = {"enter", "delete", "backspace"}
TIPOS = ("nenhuma", "abrir_programa", "abrir_site", "pesquisar", "digitar", "atalho", "rolar", "pastas",
         "capturar_tela", "abrir_modulo")

ESQUEMA = {
    "type": "OBJECT",
    "properties": {
        "resposta": {"type": "STRING", "description": "O que o JARVIS fala, em português do Brasil: a resposta completa à pergunta, em 1 a 4 frases naturais."},
        "acao": {
            "type": "OBJECT",
            "properties": {
                "tipo": {"type": "STRING", "enum": list(TIPOS)},
                "programa": {"type": "STRING", "enum": list(PROGRAMAS)},
                "url": {"type": "STRING"},
                "termo": {"type": "STRING"},
                "texto": {"type": "STRING"},
                "teclas": {"type": "ARRAY", "items": {"type": "STRING"}},
                "cliques": {"type": "INTEGER"},
                "pasta": {"type": "STRING", "enum": list(PASTAS)},
                "modulo": {"type": "STRING", "enum": list(MODULOS)},
            },
            "required": ["tipo"],
        },
        "sensivel": {"type": "BOOLEAN", "description": "true se a ação apaga algo, envia mensagem, paga ou não pode ser desfeita."},
        "lembrar": {"type": "STRING", "description": "Fato duradouro sobre o usuário para guardar na memória (frase curta), ou vazio."},
        "esquecer": {"type": "STRING", "description": "Assunto que o usuário pediu para esquecer da memória, ou vazio."},
    },
    "required": ["resposta", "acao", "sensivel"],
}


MODELO_PADRAO = "gemini-3.8-flash"
MAX_TOKENS = 4096
ESTILO_VOZ = "Voz masculina grave, firme e calma, em português do Brasil, natural e sem pressa."


def limpar_segredos(texto: str, chave: str | None = None) -> str:
    """Tira chaves e tokens de um texto técnico antes de mostrar ou registrar."""
    texto = str(texto or "")
    if chave:
        texto = texto.replace(chave, "[chave]")
    texto = re.sub(r"AIza[0-9A-Za-z_\-]{10,}", "[chave]", texto)
    texto = re.sub(r"(?i)key=[^&\s\"']+", "key=[chave]", texto)
    texto = re.sub(r"[A-Za-z0-9_\-]{32,}", "[oculto]", texto)
    return texto


class ErroCerebro(Exception):
    def __init__(self, motivo: str, fala: str, detalhe: str = ""):
        super().__init__(motivo)
        self.motivo = motivo
        self.fala = fala
        self.detalhe = limpar_segredos(detalhe or motivo)[:300]


# ---------------------------------------------------------------------------
DIAS_SEMANA = ["segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo"]
MESES = ["janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro"]


def agora_texto(agora=None) -> str:
    """Data e hora locais por extenso, para o JARVIS responder "que dia é hoje" e afins."""
    import datetime as _dt
    agora = agora or _dt.datetime.now()
    return f"{DIAS_SEMANA[agora.weekday()]}, {agora.day} de {MESES[agora.month - 1]} de {agora.year}, {agora:%H:%M}"


def texto_memoria(fatos: list | None) -> str:
    fatos = [str(f.get("texto") if isinstance(f, dict) else f).strip() for f in (fatos or [])]
    fatos = [f for f in fatos if f]
    base = ("Você tem memória neste computador: o que estiver abaixo foi guardado em conversas anteriores e vale para sempre, "
            "até o usuário pedir para esquecer. Use quando ajudar a resposta. ")
    lista = ("O que você sabe do usuário: " + " | ".join(fatos[-MEMORIA_NO_PEDIDO:]) + ". ") if fatos else "Ainda não há nada guardado. "
    return base + lista + (
        "Quando o usuário pedir para lembrar algo, ou contar algo duradouro sobre ele (nome, gostos, pessoas da vida dele, "
        "compromissos, como prefere as coisas), escreva no campo lembrar uma frase curta com esse fato, e diga que guardou. "
        "Quando ele pedir para esquecer algo, escreva no campo esquecer só o assunto. Nunca guarde senhas, chaves, códigos, "
        "números de cartão, conta ou documentos. Se ele perguntar o que você lembra, responda com o que está guardado. ")


MEMORIA_NO_PEDIDO = 40


def instrucao_sistema(ajustes: dict, teclas_permitidas: set[str], fatos: list | None = None) -> str:
    tratamento = ajustes.get("tratamento") or "senhor"
    nome = ajustes.get("nome_usuario") or ""
    acoes = [nome for nome, ligado in ajustes.get("acoes", {}).items() if ligado]
    return (
        "Você é o JARVIS, um mordomo digital educado, calmo e eficiente, que trabalha no computador Windows "
        f"de {nome or 'seu usuário'}. Chame o usuário sempre de \"{tratamento}\". "
        "Responda SEMPRE em português do Brasil, porque a resposta será falada em voz alta. Responda de verdade e de forma completa à pergunta, com informação útil, como um assistente inteligente: de 1 a 4 frases naturais (até 6 se a pessoa pedir explicação ou detalhes). Nunca responda só \"pronto\" ou \"ok\" a uma pergunta. "
        "Não use listas, emojis nem markdown. Converse com naturalidade e lembre do que foi dito antes nesta conversa. "
        "Responda perguntas gerais com o seu conhecimento. Não invente fatos: se não souber ou faltar informação, diga isso e pergunte o que falta. "
        f"Data e hora agora neste computador: {agora_texto()}. "
        + texto_memoria(fatos) +
        "Quando o pedido for uma tarefa no computador, escolha UMA ação no campo acao; se for só conversa, use tipo \"nenhuma\". "
        f"Ações liberadas agora: {', '.join(acoes) or 'nenhuma'}. Nunca use ação fora dessa lista; se o pedido precisar de outra coisa, "
        "explique com educação que ainda não pode fazer isso. "
        "abrir_programa usa o campo programa. abrir_site usa url completa com https. pesquisar usa termo (pesquisa no Google). "
        "digitar usa texto (escreve no programa em foco). atalho usa teclas, só destas: "
        f"{', '.join(sorted(teclas_permitidas))}. rolar usa cliques (positivo sobe, negativo desce, de -20 a 20). "
        "pastas usa pasta. capturar_tela mostra a tela. abrir_modulo usa modulo do painel. "
        "Marque sensivel=true quando a ação apagar algo, enviar mensagem, pagar, comprar ou não puder ser desfeita."
    )


def montar_conteudos(texto: str, historico: list[dict]) -> list[dict]:
    conteudos = []
    for item in historico[-10:]:
        papel = "model" if item.get("quem") == "jarvis" else "user"
        fala = str(item.get("texto", ""))[:600]
        if fala:
            conteudos.append({"role": papel, "parts": [{"text": fala}]})
    conteudos.append({"role": "user", "parts": [{"text": texto[:1000]}]})
    return conteudos


def postar_json(url: str, corpo: dict, chave: str, tempo: int = TEMPO_LIMITE) -> dict:
    """POST para a API do Gemini. A chave vai só no cabeçalho, nunca na URL."""
    pedido = urllib.request.Request(url, data=json.dumps(corpo).encode("utf-8"), method="POST",
                                    headers={"Content-Type": "application/json", "x-goog-api-key": chave})
    try:
        with urllib.request.urlopen(pedido, timeout=tempo) as resposta:
            return json.loads(resposta.read().decode("utf-8"))
    except urllib.error.HTTPError as erro:
        corpo_erro = ""
        try:
            corpo_erro = erro.read().decode("utf-8", "replace")[:4000]
        except OSError:
            pass
        mensagem = ""
        try:
            mensagem = json.loads(corpo_erro).get("error", {}).get("message", "")
        except (ValueError, AttributeError):
            mensagem = corpo_erro[:160]
        detalhe = limpar_segredos(f"HTTP {erro.code}: {mensagem}", chave)
        if erro.code in (401, 403) or (erro.code == 400 and "API_KEY" in corpo_erro.upper().replace(" ", "_")):
            raise ErroCerebro("chave_recusada", "O Gemini recusou a chave, senhor. Confira a chave na área Desenvolvedor RMD.", detalhe) from None
        if erro.code == 400:
            raise ErroCerebro("pedido_recusado", "O Gemini recusou o pedido, senhor. Confira o modelo na área Desenvolvedor RMD.", detalhe) from None
        if erro.code == 404:
            raise ErroCerebro("modelo_inexistente", "Esse modelo do Gemini não foi encontrado, senhor. Confira o modelo na área Desenvolvedor RMD.", detalhe) from None
        if erro.code == 429:
            raise ErroCerebro("limite", "O limite de uso do Gemini acabou por agora, senhor. Os comandos fixos continuam funcionando.", detalhe) from None
        raise ErroCerebro("falha_servico", "O Gemini não respondeu direito agora, senhor. Os comandos fixos continuam funcionando.", detalhe) from None
    except (urllib.error.URLError, socket.timeout, TimeoutError, ConnectionError) as erro:
        raise ErroCerebro("sem_internet", "Estou sem acesso à internet agora, senhor. Os comandos fixos continuam funcionando.",
                          "rede: " + type(erro).__name__) from None
    except ValueError:
        raise ErroCerebro("falha_servico", "O Gemini respondeu de um jeito que não entendi, senhor.", "resposta que não é JSON") from None


def _texto_da_resposta(dados: dict) -> str:
    bloqueio = (dados.get("promptFeedback") or {}).get("blockReason") if isinstance(dados, dict) else None
    if bloqueio:
        raise ErroCerebro("bloqueado", "O Gemini não quis responder a esse pedido, senhor.", "bloqueado: " + str(bloqueio))
    try:
        candidato = dados["candidates"][0]
        partes = candidato.get("content", {}).get("parts", [])
    except (KeyError, IndexError, TypeError, AttributeError):
        raise ErroCerebro("resposta_vazia", "O Gemini não respondeu desta vez, senhor. Pode repetir?", "resposta sem candidates") from None
    texto = "".join(p.get("text", "") for p in partes if isinstance(p, dict) and not p.get("thought"))
    fim = candidato.get("finishReason", "")
    if fim == "MAX_TOKENS":
        raise ErroCerebro("resposta_cortada", "A resposta do Gemini veio cortada, senhor. Pode repetir?", "finishReason MAX_TOKENS")
    if not texto.strip():
        raise ErroCerebro("resposta_vazia", "O Gemini não respondeu desta vez, senhor. Pode repetir?", "resposta sem texto (" + str(fim or "?") + ")")
    return texto


def _url_segura(valor) -> str | None:
    if not isinstance(valor, str):
        return None
    valor = valor.strip()
    if not re.match(r"^https?://", valor, re.I):
        valor = "https://" + valor
    if len(valor) > 2048:
        return None
    partes = urlsplit(valor)
    if partes.scheme not in ("http", "https") or not partes.hostname or "." not in partes.hostname:
        return None
    if partes.username or partes.password:
        return None
    return valor


def validar_acao(acao, ajustes: dict, teclas_permitidas: set[str]) -> tuple[dict | None, bool]:
    """Converte a ação do Gemini num comando da interface, ou None se não for permitida."""
    if not isinstance(acao, dict):
        return None, False
    tipo = acao.get("tipo")
    liberadas = ajustes.get("acoes", {})
    if tipo in (None, "nenhuma"):
        return None, False
    if tipo == "abrir_modulo":
        modulo = acao.get("modulo")
        visiveis = ajustes.get("modulos_visiveis", MODULOS)
        return ({"type": "module", "id": modulo} if modulo in MODULOS and modulo in visiveis else None), False
    if not liberadas.get(tipo, False):
        return None, False
    if tipo == "abrir_programa":
        programa = acao.get("programa")
        return ({"type": "app", "app": programa, "label": PROGRAMAS[programa]} if programa in PROGRAMAS else None), False
    if tipo == "abrir_site":
        url = _url_segura(acao.get("url"))
        return ({"type": "url", "url": url, "label": url} if url else None), False
    if tipo == "pesquisar":
        termo = acao.get("termo")
        if not isinstance(termo, str) or not termo.strip() or len(termo) > 300:
            return None, False
        termo = termo.strip()
        return {"type": "url", "url": "https://www.google.com/search?q=" + quote_plus(termo), "label": "Pesquisa: " + termo}, False
    if tipo == "digitar":
        texto = acao.get("texto")
        if not isinstance(texto, str) or not texto or len(texto) > 2000:
            return None, False
        return {"type": "type", "text": texto}, True   # escreve no programa em foco: sempre confirma
    if tipo == "atalho":
        teclas = acao.get("teclas")
        if not isinstance(teclas, list) or not 1 <= len(teclas) <= 4:
            return None, False
        teclas = [str(t).lower().strip() for t in teclas]
        if any(t not in teclas_permitidas for t in teclas):
            return None, False
        return {"type": "hotkey", "keys": teclas, "label": " + ".join(teclas).upper()}, bool(TECLAS_SENSIVEIS & set(teclas))
    if tipo == "rolar":
        cliques = acao.get("cliques")
        if not isinstance(cliques, int) or isinstance(cliques, bool) or not -20 <= cliques <= 20 or cliques == 0:
            return None, False
        return {"type": "scroll", "clicks": cliques}, False
    if tipo == "pastas":
        pasta = PASTAS.get(acao.get("pasta"))
        return ({"type": "folder", "path": pasta[0], "label": pasta[1]} if pasta else None), False
    if tipo == "capturar_tela":
        return {"type": "capture"}, False
    return None, False


def _corpo_conversa(texto: str, historico: list[dict], ajustes: dict, teclas_permitidas: set[str], simples: bool,
                    fatos: list | None = None) -> dict:
    if simples:
        # Modo simples: só texto, sem esquema nem nível de raciocínio (se o pedido completo for recusado).
        instrucao = instrucao_sistema(ajustes, set(), fatos).split(" Quando o pedido for uma tarefa")[0]
        return {"systemInstruction": {"parts": [{"text": instrucao + " Responda só com o texto a ser falado."}]},
                "contents": montar_conteudos(texto, historico),
                "generationConfig": {"maxOutputTokens": MAX_TOKENS}}
    return {
        "systemInstruction": {"parts": [{"text": instrucao_sistema(ajustes, teclas_permitidas, fatos)}]},
        "contents": montar_conteudos(texto, historico),
        # Os modelos Gemini 3 pensam antes de responder, e esse pensamento conta no limite de tokens:
        # com limite baixo a resposta vinha cortada ou vazia. Raciocínio "low" e limite folgado.
        "generationConfig": {"maxOutputTokens": MAX_TOKENS, "thinkingConfig": {"thinkingLevel": "low"},
                             "responseMimeType": "application/json", "responseSchema": ESQUEMA},
    }


def conversar(texto: str, historico: list[dict], ajustes: dict, chave: str | None, teclas_permitidas: set[str],
              fatos: list | None = None) -> dict:
    if not chave:
        raise ErroCerebro("sem_chave", "Minha inteligência ainda não foi ligada, senhor: falta a chave do Gemini. Por enquanto entendo só os comandos fixos.",
                          "nenhuma chave do Gemini no cofre do Windows")
    url = API_BASE + quote_plus(ajustes.get("modelo_ia") or MODELO_PADRAO) + ":generateContent"
    simples = False
    try:
        bruto = _texto_da_resposta(postar_json(url, _corpo_conversa(texto, historico, ajustes, teclas_permitidas, False, fatos), chave)).strip()
    except ErroCerebro as erro:
        if erro.motivo not in ("pedido_recusado", "resposta_cortada", "resposta_vazia"):
            raise
        simples = True
        bruto = _texto_da_resposta(postar_json(url, _corpo_conversa(texto, historico, ajustes, teclas_permitidas, True, fatos), chave)).strip()
    try:
        resposta = json.loads(bruto) if not simples else None
    except ValueError:
        resposta = None
    if not isinstance(resposta, dict):
        if bruto.startswith("{"):
            raise ErroCerebro("resposta_cortada", "A resposta do Gemini veio cortada, senhor. Pode repetir?", "JSON incompleto")
        resposta = {"resposta": bruto, "acao": {"tipo": "nenhuma"}, "sensivel": False}
    fala = str(resposta.get("resposta") or "").strip()[:1200]
    if not fala:
        raise ErroCerebro("resposta_vazia", "O Gemini não respondeu desta vez, senhor. Pode repetir?", "campo resposta vazio")
    comando, confirmar = validar_acao(resposta.get("acao"), ajustes, teclas_permitidas)
    pediu_acao = isinstance(resposta.get("acao"), dict) and resposta["acao"].get("tipo") not in (None, "nenhuma")
    if pediu_acao and comando is None:
        fala = "Desculpe, senhor, essa ação não está liberada para mim."
    lembrar = resposta.get("lembrar") if isinstance(resposta.get("lembrar"), str) else ""
    esquecer = resposta.get("esquecer") if isinstance(resposta.get("esquecer"), str) else ""
    return {"resposta": fala, "acao": comando,
            "confirmar": bool(comando) and (confirmar or resposta.get("sensivel") is True),
            "origem": "gemini", "modo_simples": simples,
            "lembrar": lembrar.strip()[:200], "esquecer": esquecer.strip()[:120]}


# ---------------------------------------------------------------------------
# Voz do Gemini (texto para fala). Devolve um WAV (PCM 16 bits, 24 kHz, mono).
# ---------------------------------------------------------------------------
def wav_de_pcm(pcm: bytes, taxa: int = 24000) -> bytes:
    saida = io.BytesIO()
    saida.write(b"RIFF" + struct.pack("<I", 36 + len(pcm)) + b"WAVE")
    saida.write(b"fmt " + struct.pack("<IHHIIHH", 16, 1, 1, taxa, taxa * 2, 2, 16))
    saida.write(b"data" + struct.pack("<I", len(pcm)) + pcm)
    return saida.getvalue()


def _corpo_voz(texto: str, voz: str, classico: bool) -> dict:
    if classico:
        return {"contents": [{"parts": [{"text": "Fale em português do Brasil, com voz masculina grave, firme e calma: " + texto[:1200]}]}],
                "generationConfig": {"responseModalities": ["AUDIO"],
                                     "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": voz}}}}}
    # Formato da documentação dos modelos de voz 3.8: texto puro e o estilo separado.
    return {"contents": [{"role": "user", "parts": [{"text": texto[:1200], "speech_metadata": {"style": ESTILO_VOZ}}]}],
            "generationConfig": {"responseModalities": ["AUDIO"],
                                 "speechConfig": {"voiceConfig": {"voice": voz}}}}


def _audio_da_resposta(dados: dict) -> bytes:
    try:
        partes = dados["candidates"][0]["content"]["parts"]
        dado = next(p["inlineData"] for p in partes if isinstance(p, dict) and "inlineData" in p)
        bruto = base64.b64decode(dado["data"])
    except (KeyError, IndexError, TypeError, StopIteration, ValueError):
        raise ErroCerebro("sem_audio", "A voz do Gemini não devolveu áudio.", "resposta sem inlineData de áudio") from None
    if not bruto:
        raise ErroCerebro("sem_audio", "A voz do Gemini não devolveu áudio.", "áudio vazio")
    if bruto[:4] == b"RIFF" and bruto[8:12] == b"WAVE":
        return bruto   # os modelos 3.8 já devolvem WAV completo
    achado = re.search(r"rate=(\d+)", dado.get("mimeType", "") or "")
    return wav_de_pcm(bruto, int(achado.group(1)) if achado else 24000)


def falar(texto: str, voz: str, modelo: str, chave: str | None) -> bytes:
    if not chave:
        raise ErroCerebro("sem_chave", "Falta a chave do Gemini para usar a voz do Gemini.", "nenhuma chave do Gemini no cofre do Windows")
    url = API_BASE + quote_plus(modelo) + ":generateContent"
    try:
        return _audio_da_resposta(postar_json(url, _corpo_voz(texto, voz, False), chave, tempo=40))
    except ErroCerebro as erro:
        if erro.motivo not in ("pedido_recusado", "sem_audio"):
            raise
    return _audio_da_resposta(postar_json(url, _corpo_voz(texto, voz, True), chave, tempo=40))
