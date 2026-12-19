import base64
import json

import pareamento


class PonteFalsa:
    def __init__(self):
        self.dados = None
        self.parou = 0

    def config(self):
        return self.dados

    def parear(self):
        self.dados = {"k": base64.b64encode(b"k" * 32).decode(), "t": "jarvis-" + "a" * 24, "id": "abcd1234", "nome": "PC-RINALDO"}
        return self.dados

    def parar_tunel(self):
        self.parou += 1


def _aparelho():
    priv = pareamento.nova_chave()
    return priv, pareamento.pub_der(priv)


def test_pedido_permitido_entrega_a_chave_cifrada(monkeypatch):
    enviados = []
    monkeypatch.setattr(pareamento, "_mandar", lambda canal, d: enviados.append((canal, d)) or True)
    ponte = PonteFalsa()
    monkeypatch.setattr(pareamento, "_ponte", ponte)
    pareamento._pedidos.clear()
    priv, pub = _aparelho()
    rid = "0123456789abcdef"
    p = pareamento.receber("jarvis-par-x", {"j": "par", "tipo": "pedido", "rid": rid, "pub": base64.b64encode(pub).decode(), "nome": "Tablet <Vaio>"})
    assert p and p["nome"] == "Tablet Vaio"
    canal, oferta = enviados[-1]
    assert canal == "jarvis-par-x" and oferta["tipo"] == "oferta" and oferta["rid"] == rid
    pub_pc = base64.b64decode(oferta["pub"])
    assert pareamento.codigo(pub_pc, pub) == p["codigo"] and len(p["codigo"]) == 6
    assert [x["rid"] for x in pareamento.pendentes()] == [rid]
    r = pareamento.responder(rid, True)
    assert r["ok"] and r["permitido"] and ponte.parou == 1        # sem chave ainda: criou uma e reabriu o túnel
    chave = pareamento.segredo(priv, pub_pc)
    entregue = pareamento.abrir(chave, enviados[-1][1]["c"])
    assert entregue == {"k": ponte.dados["k"], "t": ponte.dados["t"], "id": "abcd1234", "n": "PC-RINALDO"}
    assert pareamento.pendentes() == []
    # segundo aparelho: usa a MESMA chave (o celular conectado antes continua funcionando)
    priv2, pub2 = _aparelho()
    pareamento.receber("jarvis-par-x", {"j": "par", "tipo": "pedido", "rid": "fedcba9876543210", "pub": base64.b64encode(pub2).decode(), "nome": "Celular"})
    pareamento.responder("fedcba9876543210", True)
    assert ponte.parou == 1
    chave2 = pareamento.segredo(priv2, base64.b64decode(enviados[-2][1]["pub"]))
    assert pareamento.abrir(chave2, enviados[-1][1]["c"])["k"] == ponte.dados["k"]


def test_recusado_e_lixo(monkeypatch):
    enviados = []
    monkeypatch.setattr(pareamento, "_mandar", lambda canal, d: enviados.append(d) or True)
    pareamento._pedidos.clear()
    _, pub = _aparelho()
    assert pareamento.receber("c", {"j": "par", "tipo": "pedido", "rid": "xyz", "pub": base64.b64encode(pub).decode()}) is None
    assert pareamento.receber("c", {"j": "par", "tipo": "pedido", "rid": "0123456789abcdef", "pub": "AAAA"}) is None
    assert pareamento.receber("c", {"tipo": "oferta"}) is None
    pareamento.receber("c", {"j": "par", "tipo": "pedido", "rid": "0123456789abcdef", "pub": base64.b64encode(pub).decode()})
    assert pareamento.responder("0123456789abcdef", False) == {"ok": True, "permitido": False}
    assert enviados[-1] == {"tipo": "recusado", "rid": "0123456789abcdef"}
    assert pareamento.responder("0123456789abcdef", True)["ok"] is False


def test_pedido_expira(monkeypatch):
    monkeypatch.setattr(pareamento, "_mandar", lambda canal, d: True)
    pareamento._pedidos.clear()
    _, pub = _aparelho()
    pareamento.receber("c", {"j": "par", "tipo": "pedido", "rid": "0123456789abcdef", "pub": base64.b64encode(pub).decode()}, agora=0)
    assert pareamento.pendentes() == []


def test_canal_e_codigo_fixos():
    # mesmos valores conferidos no teste do Android (ParAutoTest)
    assert pareamento.canal_de("200.150.10.5") == "jarvis-par-" + __import__("hashlib").sha256(b"jarvis-rmd|200.150.10.5").hexdigest()[:24]
    assert pareamento.codigo(bytes(range(91)), bytes(range(91, 182))) == f"{int.from_bytes(__import__('hashlib').sha256(bytes(range(182))).digest()[:4], 'big') % 1000000:06d}"


def test_escuta_nao_usa_since_now():
    import inspect
    assert '"now"' not in inspect.getsource(pareamento._escutar).split("#")[0]
