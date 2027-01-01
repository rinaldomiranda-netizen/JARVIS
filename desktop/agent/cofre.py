"""Cofre local do JARVIS Desktop.

Guarda, na pasta de dados do usuário do Windows (%LOCALAPPDATA%\\JARVIS\\dados):
- a chave do Gemini, protegida pelo DPAPI do Windows (só esta conta de usuário,
  neste computador, consegue abrir). A chave nunca é devolvida para a interface;
- a senha da área Desenvolvedor RMD, guardada só como hash (PBKDF2-SHA256).
  Enquanto não for trocada, a senha inicial é 1234;
- os ajustes do desenvolvedor (modelo de IA, voz, ações permitidas, dados do cliente).

Nada aqui vai para o repositório nem para o pacote de instalação.
"""
from __future__ import annotations

import base64
import ctypes
import hashlib
import hmac
import json
import os
import re
import secrets
import sys
import threading
from copy import deepcopy
from pathlib import Path

SENHA_INICIAL = "1234"
PBKDF2_ITERACOES = 200_000

ACOES = ("abrir_programa", "abrir_site", "pesquisar", "digitar", "atalho", "rolar", "pastas", "capturar_tela")
MODULOS = ("visao", "controle", "arquivos", "programas", "web", "sessao", "ajustes", "celular", "casa")
VOZES_AZURE = ("pt-BR-AntonioNeural", "pt-BR-DonatoNeural", "pt-BR-FabioNeural", "pt-BR-HumbertoNeural",
               "pt-BR-JulioNeural", "pt-BR-NicolauNeural", "pt-BR-ValerioNeural")
VOZES_GEMINI = ("Charon", "Orus", "Algenib", "Iapetus", "Alnilam", "Rasalgethi", "Schedar")

AJUSTES_PADRAO = {
    "modelo_ia": "gemini-3.8-flash",
    "modelo_voz": "gemini-3.8-flash-tts",
    "voz_gemini": "Charon",
    "azure_voz": "pt-BR-AntonioNeural",
    "azure_regiao": "brazilsouth",
    "tratamento": "senhor",
    "nome_usuario": "Rinaldo",
    "empresa": "RMD",
    "acoes": {nome: True for nome in ACOES},
    "modulos_visiveis": list(MODULOS),
}

_MODELO = re.compile(r"^[a-z0-9][a-z0-9.\-]{2,63}$")


class CofreIndisponivel(RuntimeError):
    """O sistema não oferece armazenamento protegido (fora do Windows)."""


def pasta_dados() -> Path:
    custom = os.getenv("JARVIS_DATA_DIR")
    if custom:
        base = Path(custom)
    else:
        local = os.getenv("LOCALAPPDATA") or str(Path.home() / ".local" / "share")
        base = Path(local) / "JARVIS" / "dados"
    base.mkdir(parents=True, exist_ok=True)
    return base


# ---------------------------------------------------------------------------
# DPAPI (Windows). Fora do Windows só existe um modo de teste explícito.
# ---------------------------------------------------------------------------
class _DataBlob(ctypes.Structure):
    _fields_ = [("cbData", ctypes.c_uint32), ("pbData", ctypes.POINTER(ctypes.c_char))]


_ENTROPIA = b"JARVIS-RMD-cofre-v1"
CRYPTPROTECT_UI_FORBIDDEN = 0x1


def _blob(data: bytes) -> tuple[_DataBlob, ctypes.Array]:
    buffer = ctypes.create_string_buffer(data, len(data))
    return _DataBlob(len(data), ctypes.cast(buffer, ctypes.POINTER(ctypes.c_char))), buffer


def _dpapi(data: bytes, proteger: bool) -> bytes:
    crypt32 = ctypes.WinDLL("crypt32", use_last_error=True)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    entrada, _b1 = _blob(data)
    entropia, _b2 = _blob(_ENTROPIA)
    saida = _DataBlob()
    if proteger:
        ok = crypt32.CryptProtectData(ctypes.byref(entrada), "JARVIS", ctypes.byref(entropia), None, None,
                                      CRYPTPROTECT_UI_FORBIDDEN, ctypes.byref(saida))
    else:
        ok = crypt32.CryptUnprotectData(ctypes.byref(entrada), None, ctypes.byref(entropia), None, None,
                                        CRYPTPROTECT_UI_FORBIDDEN, ctypes.byref(saida))
    if not ok:
        raise OSError(ctypes.get_last_error(), "DPAPI recusou a operação")
    try:
        return ctypes.string_at(saida.pbData, saida.cbData)
    finally:
        kernel32.LocalFree(saida.pbData)


def proteger(data: bytes) -> bytes:
    if sys.platform == "win32":
        return _dpapi(data, True)
    if os.getenv("JARVIS_COFRE_TESTE") == "1":
        return b"TESTE:" + base64.b64encode(data[::-1])
    raise CofreIndisponivel("Armazenamento protegido disponível só no Windows.")


def abrir(blob: bytes) -> bytes:
    if sys.platform == "win32":
        return _dpapi(blob, False)
    if os.getenv("JARVIS_COFRE_TESTE") == "1" and blob.startswith(b"TESTE:"):
        return base64.b64decode(blob[6:])[::-1]
    raise CofreIndisponivel("Armazenamento protegido disponível só no Windows.")


MEMORIA_MAX_FATOS = 60
MEMORIA_MAX_CONVERSA = 20
MEMORIA_MAX_LETRAS = 200


def parece_segredo(texto: str) -> bool:
    """Senhas, chaves e números longos (cartão, CPF, conta) não entram na memória."""
    t = str(texto or "")
    if re.search(r"(?i)\b(senha|password|pin|token|chave de acesso|cvv)\b", t):
        return True
    if re.search(r"AIza[0-9A-Za-z_\-]{10,}", t) or re.search(r"[A-Za-z0-9_\-]{28,}", t):
        return True
    return len(re.sub(r"\D", "", t)) >= 9


# ---------------------------------------------------------------------------
class Cofre:
    def __init__(self, pasta: Path | None = None):
        self.pasta = pasta or pasta_dados()
        self._trava = threading.Lock()

    # ----- segredos (chave do Gemini) -----
    def _arquivo_segredo(self, nome: str) -> Path:
        if not re.fullmatch(r"[a-z_]{3,30}", nome):
            raise ValueError("nome de segredo inválido")
        return self.pasta / f"{nome}.cofre"

    def guardar_segredo(self, nome: str, valor: str) -> None:
        dados = proteger(valor.encode("utf-8"))
        destino = self._arquivo_segredo(nome)
        temporario = destino.with_suffix(".tmp")
        temporario.write_bytes(dados)
        os.replace(temporario, destino)

    def ler_segredo(self, nome: str) -> str | None:
        arquivo = self._arquivo_segredo(nome)
        if not arquivo.exists():
            return None
        try:
            return abrir(arquivo.read_bytes()).decode("utf-8")
        except (OSError, ValueError, CofreIndisponivel):
            return None

    def tem_segredo(self, nome: str) -> bool:
        return self.ler_segredo(nome) is not None

    def apagar_segredo(self, nome: str) -> None:
        arquivo = self._arquivo_segredo(nome)
        if arquivo.exists():
            arquivo.unlink()

    # ----- memória do JARVIS (fatos lembrados e a conversa recente) -----
    # Fica neste computador, protegida pelo Windows como a chave. Nunca guarda senhas, chaves ou números de documento.
    def memoria(self) -> dict:
        bruto = self.ler_segredo("memoria")
        try:
            dados = json.loads(bruto) if bruto else {}
        except ValueError:
            dados = {}
        fatos = [f for f in dados.get("fatos", []) if isinstance(f, dict) and isinstance(f.get("texto"), str)][-MEMORIA_MAX_FATOS:]
        conversa = [c for c in dados.get("conversa", []) if isinstance(c, dict) and c.get("quem") in ("usuario", "jarvis")
                    and isinstance(c.get("texto"), str)][-MEMORIA_MAX_CONVERSA:]
        return {"fatos": fatos, "conversa": conversa}

    def _gravar_memoria(self, dados: dict) -> None:
        self.guardar_segredo("memoria", json.dumps(dados, ensure_ascii=False))

    def lembrar(self, texto: str, quando: str = "") -> bool:
        texto = re.sub(r"\s+", " ", str(texto or "")).strip()[:MEMORIA_MAX_LETRAS]
        if len(texto) < 3 or parece_segredo(texto):
            return False
        with self._trava:
            dados = self.memoria()
            if any(f["texto"].lower() == texto.lower() for f in dados["fatos"]):
                return False
            dados["fatos"] = (dados["fatos"] + [{"texto": texto, "quando": quando}])[-MEMORIA_MAX_FATOS:]
            self._gravar_memoria(dados)
        return True

    def esquecer(self, assunto: str | None = None, indice: int | None = None) -> int:
        with self._trava:
            dados = self.memoria()
            antes = len(dados["fatos"])
            if indice is not None:
                if 0 <= indice < antes:
                    dados["fatos"].pop(indice)
            else:
                termo = re.sub(r"\s+", " ", str(assunto or "")).strip().lower()
                if len(termo) < 3:
                    return 0
                dados["fatos"] = [f for f in dados["fatos"] if termo not in f["texto"].lower()]
            removidos = antes - len(dados["fatos"])
            if removidos:
                self._gravar_memoria(dados)
            return removidos

    def registrar_conversa(self, pergunta: str, resposta: str) -> None:
        with self._trava:
            dados = self.memoria()
            dados["conversa"] = (dados["conversa"] + [{"quem": "usuario", "texto": str(pergunta)[:600]},
                                                      {"quem": "jarvis", "texto": str(resposta)[:600]}])[-MEMORIA_MAX_CONVERSA:]
            self._gravar_memoria(dados)

    def apagar_memoria(self) -> None:
        with self._trava:
            self.apagar_segredo("memoria")

    # ----- senha do Desenvolvedor RMD -----
    @property
    def _arquivo_senha(self) -> Path:
        return self.pasta / "desenvolvedor-senha.json"

    @staticmethod
    def _hash(senha: str, sal: bytes, iteracoes: int) -> bytes:
        return hashlib.pbkdf2_hmac("sha256", senha.encode("utf-8"), sal, iteracoes)

    def conferir_senha(self, senha: str) -> bool:
        if not isinstance(senha, str) or not senha:
            return False
        try:
            registro = json.loads(self._arquivo_senha.read_text("utf-8"))
            sal = bytes.fromhex(registro["sal"])
            esperado = bytes.fromhex(registro["hash"])
            iteracoes = int(registro.get("iteracoes", PBKDF2_ITERACOES))
        except FileNotFoundError:
            return hmac.compare_digest(senha.encode("utf-8"), SENHA_INICIAL.encode("utf-8"))
        except (ValueError, KeyError, TypeError):
            return False
        return hmac.compare_digest(self._hash(senha, sal, iteracoes), esperado)

    def trocar_senha(self, atual: str, nova: str) -> None:
        if not self.conferir_senha(atual):
            raise PermissionError("Senha atual incorreta.")
        if not isinstance(nova, str) or len(nova) < 4 or len(nova) > 64:
            raise ValueError("A nova senha precisa ter de 4 a 64 caracteres.")
        sal = secrets.token_bytes(16)
        registro = {"sal": sal.hex(), "hash": self._hash(nova, sal, PBKDF2_ITERACOES).hex(), "iteracoes": PBKDF2_ITERACOES}
        self._arquivo_senha.write_text(json.dumps(registro), "utf-8")

    def senha_e_inicial(self) -> bool:
        return not self._arquivo_senha.exists()

    # ----- ajustes do desenvolvedor -----
    @property
    def _arquivo_ajustes(self) -> Path:
        return self.pasta / "desenvolvedor-ajustes.json"

    def ajustes(self) -> dict:
        resultado = deepcopy(AJUSTES_PADRAO)
        try:
            salvo = json.loads(self._arquivo_ajustes.read_text("utf-8"))
        except (FileNotFoundError, ValueError):
            return resultado
        # "gemini-flash-latest" era o padrão antigo e não é um modelo conferido: passa para o padrão novo.
        if isinstance(salvo, dict) and salvo.get("modelo_ia") == "gemini-flash-latest":
            salvo["modelo_ia"] = AJUSTES_PADRAO["modelo_ia"]
        conhecidos = salvo.pop("modulos_conhecidos", None) if isinstance(salvo, dict) else None
        try:
            final = validar_ajustes(salvo, resultado)
        except ValueError:
            return resultado
        # Módulos que chegaram numa versão nova aparecem ligados, mesmo para quem já tinha escolhido os seus.
        novos = [m for m in MODULOS if m not in (conhecidos or ["visao", "controle", "arquivos", "programas", "web", "sessao", "ajustes"])]
        final["modulos_visiveis"] = [m for m in MODULOS if m in final["modulos_visiveis"] or m in novos]
        return final

    def salvar_ajustes(self, mudancas: dict) -> dict:
        with self._trava:
            novo = validar_ajustes(mudancas, self.ajustes())
            self._arquivo_ajustes.write_text(json.dumps({**novo, "modulos_conhecidos": list(MODULOS)}, ensure_ascii=False, indent=1), "utf-8")
            return novo


def _texto(valor, campo: str, minimo: int, maximo: int) -> str:
    if not isinstance(valor, str):
        raise ValueError(f"{campo}: texto esperado")
    valor = valor.strip()
    if not minimo <= len(valor) <= maximo:
        raise ValueError(f"{campo}: tamanho inválido")
    return valor


def validar_ajustes(mudancas: dict, base: dict) -> dict:
    """Aplica somente campos conhecidos, com tipos e limites conferidos."""
    if not isinstance(mudancas, dict):
        raise ValueError("ajustes inválidos")
    novo = deepcopy(base)
    for chave, valor in mudancas.items():
        if chave in ("modelo_ia", "modelo_voz"):
            valor = _texto(valor, chave, 3, 64)
            if not _MODELO.fullmatch(valor):
                raise ValueError(f"{chave}: nome de modelo inválido")
            novo[chave] = valor
        elif chave == "voz_gemini":
            if valor not in VOZES_GEMINI:
                raise ValueError("voz_gemini: voz não permitida")
            novo[chave] = valor
        elif chave == "azure_voz":
            if valor not in VOZES_AZURE:
                raise ValueError("azure_voz: voz não permitida")
            novo[chave] = valor
        elif chave == "azure_regiao":
            valor = re.sub(r"[\s\-]+", "", _texto(valor, chave, 3, 30)).lower()
            if not re.fullmatch(r"[a-z0-9]{3,30}", valor):
                raise ValueError("azure_regiao: região inválida")
            novo[chave] = valor
        elif chave in ("tratamento", "nome_usuario", "empresa"):
            novo[chave] = _texto(valor, chave, 1 if chave != "nome_usuario" else 0, 40)
        elif chave == "acoes":
            if not isinstance(valor, dict):
                raise ValueError("acoes: objeto esperado")
            for nome, ligado in valor.items():
                if nome not in ACOES or not isinstance(ligado, bool):
                    raise ValueError("acoes: item inválido")
                novo["acoes"][nome] = ligado
        elif chave == "modulos_visiveis":
            if not isinstance(valor, list) or any(item not in MODULOS for item in valor):
                raise ValueError("modulos_visiveis: lista inválida")
            lista = [m for m in MODULOS if m in valor]
            if "ajustes" not in lista:
                lista.append("ajustes")   # Ajustes nunca some: é o caminho para o Desenvolvedor RMD
            novo[chave] = lista
        else:
            raise ValueError(f"campo desconhecido: {chave}")
    return novo
