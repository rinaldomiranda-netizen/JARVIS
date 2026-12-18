import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import casa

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
