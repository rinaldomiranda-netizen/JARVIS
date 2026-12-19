import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import casa
import pytest


@pytest.fixture(autouse=True)
def _sem_reservas(monkeypatch):
    monkeypatch.setattr(casa, "RESERVAS", ())
    monkeypatch.setattr(casa, "config_rm", lambda: {})
    casa._viva["url"] = ""

ESTADOS = {
    "switch.central_sonoff_1000e60a45_1": "off",
    "switch.central_sonoff_1000e60a45_2": "off",
    "switch.central_sonoff_1000e60a45_3": "on",
    "switch.central_sonoff_1000e60a45_4": "off",
    "sensor.temperatura": "27",
}
NOMES = {
    "switch.central_sonoff_1000e60a45_1": {"name": "Meu quarto", "type": "luz", "room": "Suíte"},
    "switch.central_sonoff_1000e60a45_2": {"name": "Quarto 2", "type": "luz", "room": "Quarto 2"},
    "switch.central_sonoff_1000e60a45_3": {"name": "Sala", "type": "luz", "room": "Sala de estar"},
    "switch.central_sonoff_1000e60a45_4": {"name": "Cozinha", "type": "luz", "room": "Cozinha"},
}
CHAMADAS = []


class HA(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _ok(self, dados):
        if self.headers.get("Authorization") != "Bearer " + "t" * 40:
            self.send_response(401); self.end_headers(); return
        corpo = json.dumps(dados).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers(); self.wfile.write(corpo)

    def do_GET(self):
        self._ok([{"entity_id": k, "state": v, "attributes": {"friendly_name": k}} for k, v in ESTADOS.items()])

    def do_POST(self):
        corpo = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        servico = self.path.rsplit("/", 1)[1]
        CHAMADAS.append((self.path, corpo["entity_id"]))
        for eid in corpo["entity_id"]:
            ESTADOS[eid] = {"turn_on": "on", "turn_off": "off"}.get(servico, "off" if ESTADOS[eid] == "on" else "on")
        self._ok([])


class CofreFalso:
    def __init__(self, dados):
        self.dados = dados

    def ler_segredo(self, nome):
        return json.dumps(self.dados) if nome == "casa" and self.dados else None

    def guardar_segredo(self, nome, valor):
        assert nome == "casa"
        self.dados = json.loads(valor)

    def apagar_segredo(self, nome):
        self.dados = None


def _servidor():
    srv = HTTPServer(("127.0.0.1", 0), HA)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv


def _preparar(monkeypatch):
    srv = _servidor()
    monkeypatch.setattr(casa, "nomes_locais", lambda: NOMES)
    casa._cache["lista"] = None
    return CofreFalso({"url": f"http://127.0.0.1:{srv.server_address[1]}", "token": "t" * 40})


def test_lista_com_nomes_e_sem_sensores(monkeypatch):
    c = _preparar(monkeypatch)
    lista = casa.dispositivos(c, novo=True)
    assert [d["nome"] for d in lista] == ["Cozinha", "Meu quarto", "Quarto 2", "Sala"]
    assert [d["nome"] for d in lista if d["ligado"]] == ["Sala"]


def test_interpretar_frases():
    lista = casa.montar([{"entity_id": k, "state": "off"} for k in NOMES], NOMES)
    assert casa.interpretar("apaga todas as luzes", lista)["acao"] == "desligar"
    assert len(casa.interpretar("apagar as luzes", lista)["alvos"]) == 4
    p = casa.interpretar("acende a luz da sala", lista)
    assert p["acao"] == "ligar" and p["nomes"] == ["Sala"]
    assert casa.interpretar("liga a luz do quarto 2", lista)["nomes"] == ["Quarto 2"]
    assert casa.interpretar("desliga a cozinha", lista)["nomes"] == ["Cozinha"]
    assert casa.interpretar("apaga a luz da suíte", lista)["nomes"] == ["Meu quarto"]
    assert casa.interpretar("o que está aceso?", lista)["acao"] == "consultar"
    assert casa.interpretar("tem alguma luz acesa?", lista)["acao"] == "consultar"
    assert casa.interpretar("acende a luz", lista)["acao"] == "perguntar"
    assert casa.interpretar("abre o bloco de notas", lista) is None
    assert casa.interpretar("liga o computador", lista) is None
    assert casa.interpretar("apaga o arquivo da sala", lista) is None
    assert casa.interpretar("qual a previsão do tempo?", lista) is None


def test_executar_apaga_e_consulta(monkeypatch):
    c = _preparar(monkeypatch)
    r = casa.executar(c, "JARVIS, o que está aceso?")
    assert r["resposta"] == "Está aceso: Sala."
    r = casa.executar(c, "acende a luz da cozinha")
    assert r["feito"] and "Cozinha" in r["resposta"] and ESTADOS["switch.central_sonoff_1000e60a45_4"] == "on"
    r = casa.executar(c, "apaga todas as luzes")
    assert r["resposta"] == "Apaguei todas as luzes, senhor."
    assert all(ESTADOS[k] == "off" for k in NOMES)
    assert casa.executar(c, "que dia é hoje?") is None


def test_sem_chave_e_fora_do_ar():
    assert casa.executar(CofreFalso(None), "que horas são") is None
    assert "chave" in casa.executar(CofreFalso(None), "apaga as luzes")["resposta"]
    assert casa.estado(CofreFalso(None))["ligada"] is False
    casa._cache["lista"] = None
    morto = CofreFalso({"url": "http://127.0.0.1:9", "token": "t" * 40})
    assert casa.estado(morto)["online"] is False
    assert "não respondeu" in casa.executar(morto, "apaga as luzes")["resposta"]


def test_usa_caminho_interno_quando_a_rede_da_central_cai(monkeypatch):
    srv = _servidor()
    monkeypatch.setattr(casa, "nomes_locais", lambda: NOMES)
    monkeypatch.setattr(casa, "RESERVAS", (f"http://127.0.0.1:{srv.server_address[1]}",))
    casa._cache["lista"] = None
    c = CofreFalso({"url": "http://127.0.0.1:9", "token": "t" * 40})
    e = casa.estado(c)
    assert e["online"] is True and len(e["dispositivos"]) == 4
    assert e["caminho"] == "interno do computador"


class HAws(BaseHTTPRequestHandler):
    """Central falsa com /auth/token e /api/websocket (o suficiente para criar a chave de longa duração)."""
    def log_message(self, *a):
        pass

    def do_POST(self):
        corpo = self.rfile.read(int(self.headers["Content-Length"])).decode()
        if self.path == "/auth/token" and "refresh_token=r123" in corpo and "client_id=http" in corpo:
            dados = json.dumps({"access_token": "a" * 50}).encode()
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers(); self.wfile.write(dados)
        else:
            self.send_response(400); self.end_headers()

    def do_GET(self):
        import base64, hashlib, struct
        if self.path != "/api/websocket":
            self.send_response(404); self.end_headers(); return
        aceite = base64.b64encode(hashlib.sha1((self.headers["Sec-WebSocket-Key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
        self.send_response(101); self.send_header("Upgrade", "websocket"); self.send_header("Connection", "Upgrade")
        self.send_header("Sec-WebSocket-Accept", aceite); self.end_headers(); self.wfile.flush()

        def mandar(o):
            d = json.dumps(o).encode()
            self.wfile.write(bytes([0x81]) + (bytes([len(d)]) if len(d) < 126 else bytes([126]) + struct.pack(">H", len(d))) + d)
            self.wfile.flush()

        def ler():
            b0, b1 = self.rfile.read(2)
            n = b1 & 0x7F
            if n == 126:
                n = struct.unpack(">H", self.rfile.read(2))[0]
            m = self.rfile.read(4)
            return json.loads(bytes(c ^ m[i % 4] for i, c in enumerate(self.rfile.read(n))))

        mandar({"type": "auth_required", "ha_version": "2026.10.1"})
        auth = ler()
        mandar({"type": "auth_ok" if auth.get("access_token") == "a" * 50 else "auth_invalid"})
        pedido = ler()
        assert pedido["type"] == "auth/long_lived_access_token" and pedido["lifespan"] == 3650
        mandar({"id": 1, "type": "result", "success": True, "result": "L" * 180})


def test_conectar_cria_a_chave_sozinho(monkeypatch):
    srv = HTTPServer(("127.0.0.1", 0), HAws)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    base = f"http://127.0.0.1:{srv.server_address[1]}"
    monkeypatch.setattr(casa, "config_rm", lambda: {"base": base, "refresh": "r123", "client_id": "http://rm/"})
    monkeypatch.setattr(casa, "estado", lambda c: {"ligada": True})
    c = CofreFalso(None)
    assert casa.conectar(c) == {"ligada": True}
    assert c.dados == {"url": base, "token": "L" * 180}
    casa.desconectar(c)
    assert c.dados is None


def test_conectar_sem_rm_automacao():
    with pytest.raises(casa.CasaIndisponivel):
        casa.conectar(CofreFalso(None))
