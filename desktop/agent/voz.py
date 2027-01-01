"""Voz do JARVIS: falas guardadas, três modelos do Gemini e a reserva do Azure.

Ordem de cada fala:
1. Fala já guardada (a que veio no programa ou a que já foi dita antes): não gasta a cota.
2. Gemini, com a voz escolhida, passando de um modelo para o outro quando o limite de um acaba.
3. Azure (se a chave estiver guardada): voz masculina natural de reserva.
Se nada disso der certo, quem chama fala com a voz do Windows e avisa.
"""
from __future__ import annotations

import hashlib
import os
import re
import socket
import threading
import time
import unicodedata
import urllib.error
import urllib.request
from pathlib import Path
from xml.sax.saxutils import escape

import cerebro
import cofre

NOME_CHAVE_AZURE = "azure_voz_chave"
MODELOS_VOZ = ("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-3.1-flash-tts-preview")
VOZES_AZURE = cofre.VOZES_AZURE
PAUSA_LIMITE = 600          # modelo sem cota fica 10 minutos de lado
GUARDAR_ATE_LETRAS = 160
MAX_ARQUIVOS = 300
PACOTE = Path(__file__).resolve().parent / "ui" / "falas"
TROCA_DE_MODELO = ("limite", "modelo_inexistente", "falha_servico", "sem_audio", "pedido_recusado", "sem_internet")

_pausa: dict[str, float] = {}
_trava = threading.Lock()


def chave_da_fala(texto: str, voz: str) -> str:
    """Mesma conta no computador e no celular: assim o pacote de falas serve aos dois."""
    t = re.sub(r"\s+", " ", unicodedata.normalize("NFC", texto)).strip().lower()
    return hashlib.sha256(f"{voz}|{t}".encode("utf-8")).hexdigest()[:32]


class Guardadas:
    """Falas curtas já gravadas. Conversa só é guardada na segunda vez que a mesma frase aparece."""

    def __init__(self, pasta: Path, pacote: Path = PACOTE):
        self.pasta, self.pacote = pasta, pacote

    def ler(self, texto: str, voz: str) -> bytes | None:
        nome = chave_da_fala(texto, voz) + ".wav"
        for pasta in (self.pacote, self.pasta):
            try:
                dados = (pasta / nome).read_bytes()
            except OSError:
                continue
            if dados[:4] == b"RIFF":
                if pasta == self.pasta:
                    try:
                        os.utime(pasta / nome)
                    except OSError:
                        pass
                return dados
        return None

    def guardar(self, texto: str, voz: str, wav: bytes, fixa: bool) -> bool:
        if len(texto) > GUARDAR_ATE_LETRAS or wav[:4] != b"RIFF":
            return False
        nome = chave_da_fala(texto, voz)
        try:
            with _trava:
                self.pasta.mkdir(parents=True, exist_ok=True)
                if not fixa and not self._ja_vista(nome):
                    return False
                temporario = self.pasta / (nome + ".tmp")
                temporario.write_bytes(wav)
                os.replace(temporario, self.pasta / (nome + ".wav"))
                arquivos = sorted(self.pasta.glob("*.wav"), key=lambda a: a.stat().st_mtime)
                for velho in arquivos[:max(0, len(arquivos) - MAX_ARQUIVOS)]:
                    velho.unlink(missing_ok=True)
            return True
        except OSError:
            return False

    def _ja_vista(self, nome: str) -> bool:
        """Só o código da frase fica anotado, nunca o texto da conversa."""
        lista = self.pasta / "vistas.txt"
        try:
            vistas = lista.read_text("ascii").split()
        except (OSError, ValueError):
            vistas = []
        if nome in vistas:
            return True
        lista.write_text("\n".join((vistas + [nome])[-500:]), "ascii")
        return False


def _gemini(texto: str, voz: str, preferido: str, chave: str | None) -> tuple[bytes, str]:
    if not chave:
        raise cerebro.ErroCerebro("sem_chave", "Falta a chave do Gemini para usar a voz do Gemini.", "nenhuma chave do Gemini no cofre do Windows")
    primeiro = None
    for modelo in [preferido] + [m for m in MODELOS_VOZ if m != preferido]:
        if _pausa.get(modelo, 0) > time.monotonic():
            primeiro = primeiro or cerebro.ErroCerebro("limite", "O limite da voz do Gemini acabou por agora, senhor.", modelo + " em pausa pelo limite")
            continue
        try:
            return cerebro.falar(texto, voz, modelo, chave), modelo
        except cerebro.ErroCerebro as erro:
            if erro.motivo not in TROCA_DE_MODELO:
                raise
            if erro.motivo in ("limite", "modelo_inexistente"):
                _pausa[modelo] = time.monotonic() + PAUSA_LIMITE
            primeiro = primeiro or erro
            if erro.motivo == "sem_internet":
                break       # sem rede ou lento demais: não insiste nos outros modelos
    raise primeiro


def ssml(texto: str, voz: str) -> bytes:
    return (f'<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="pt-BR"><voice name="{voz}">'
            f'<prosody pitch="-8%" rate="-3%">{escape(texto)}</prosody></voice></speak>').encode("utf-8")


def azure(texto: str, voz: str, regiao: str, chave: str | None) -> bytes:
    if not chave:
        raise cerebro.ErroCerebro("sem_chave_azure", "Falta a chave da voz reserva do Azure.", "nenhuma chave do Azure no cofre do Windows")
    if voz not in VOZES_AZURE or not re.fullmatch(r"[a-z0-9]{3,30}", regiao):
        raise cerebro.ErroCerebro("azure_ajuste", "Confira a região e a voz do Azure na área Desenvolvedor RMD.", "região ou voz inválida")
    pedido = urllib.request.Request(f"https://{regiao}.tts.speech.microsoft.com/cognitiveservices/v1", data=ssml(texto[:1200], voz), method="POST",
                                    headers={"Ocp-Apim-Subscription-Key": chave, "Content-Type": "application/ssml+xml",
                                             "X-Microsoft-OutputFormat": "riff-24khz-16bit-mono-pcm", "User-Agent": "JARVIS-RMD"})
    try:
        with urllib.request.urlopen(pedido, timeout=20) as resposta:
            wav = resposta.read()
    except urllib.error.HTTPError as erro:
        motivos = {401: "O Azure recusou a chave. Confira a chave e a região.", 403: "O Azure recusou a chave. Confira a chave e a região.",
                   429: "O limite gratuito da voz do Azure acabou por agora."}
        raise cerebro.ErroCerebro("azure_recusou", motivos.get(erro.code, "O Azure não respondeu direito."), f"Azure HTTP {erro.code}") from None
    except (urllib.error.URLError, socket.timeout, TimeoutError, ConnectionError) as erro:
        raise cerebro.ErroCerebro("sem_internet", "Não consegui chegar ao Azure. Confira a região e a internet.", "Azure: " + type(erro).__name__) from None
    if wav[:4] != b"RIFF":
        raise cerebro.ErroCerebro("sem_audio", "O Azure não devolveu áudio.", "resposta sem RIFF")
    return wav


def falar(texto: str, voz: str, ajustes: dict, chave_gemini: str | None, chave_azure: str | None, guardadas: Guardadas,
          fixa: bool = False) -> tuple[bytes, str]:
    """Devolve o WAV e de onde ele veio: guardada, gemini ou azure."""
    pronto = guardadas.ler(texto, voz)
    if pronto:
        return pronto, "guardada"
    try:
        wav, _ = _gemini(texto, voz, ajustes["modelo_voz"], chave_gemini)
    except cerebro.ErroCerebro as erro:
        if not chave_azure:
            raise
        try:
            return azure(texto, ajustes["azure_voz"], ajustes["azure_regiao"], chave_azure), "azure"
        except cerebro.ErroCerebro as reserva:
            raise cerebro.ErroCerebro(erro.motivo, erro.fala, f"{erro.detalhe} / reserva: {reserva.detalhe}") from None
    guardadas.guardar(texto, voz, wav, fixa)
    return wav, "gemini"
