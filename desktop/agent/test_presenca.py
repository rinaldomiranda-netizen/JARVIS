import presenca


class PonteFalsa:
    def __init__(self):
        self.avisos = []

    def publicar(self, tipo, dados):
        self.avisos.append((tipo, dados))
        return True


class CasaFalsa:
    def __init__(self):
        self.lista = [{"id": "light.sala", "nome": "Sala", "tipo": "luz", "ligado": True},
                      {"id": "light.cozinha", "nome": "Cozinha", "tipo": "luz", "ligado": False}]

    def dispositivos(self, cofre, novo=False):
        return [dict(d) for d in self.lista]

    def config(self, cofre):
        return {"url": "x", "token": "y"}


def _preparar(monkeypatch, tmp_path):
    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    ponte, casa = PonteFalsa(), CasaFalsa()
    presenca._mods.update(casa=casa, ponte=ponte, cofre=lambda: None, ip=lambda: "200.1.1.1")
    presenca._estado.update(em_casa=None, desde=0.0, visto=0.0, ip_pc="", ip_pc_em=0.0)
    presenca._luzes.clear(); presenca._avisada.clear()
    return ponte, casa


def test_sair_com_luz_acesa_avisa(monkeypatch, tmp_path):
    ponte, casa = _preparar(monkeypatch, tmp_path)
    assert presenca.informar("200.1.1.1", agora=1000)["em_casa"] is True
    assert ponte.avisos == []
    e = presenca.informar("177.9.9.9", agora=1100)
    assert e["em_casa"] is False and e["texto"].startswith("fora de casa")
    tipo, dados = ponte.avisos[-1]
    assert tipo == "aviso" and "Sala" in dados["texto"] and dados["acao"] == "apagar_luzes"
    # continuar fora não repete o aviso de saída
    presenca.informar("177.9.9.9", agora=1200)
    assert len(ponte.avisos) == 1


def test_luz_que_acende_com_dono_fora(monkeypatch, tmp_path):
    ponte, casa = _preparar(monkeypatch, tmp_path)
    presenca.informar("177.9.9.9", agora=1000)      # já fora (primeira notícia: não é "saiu")
    assert ponte.avisos == []
    presenca.olhar(casa.dispositivos(None), agora=1010)
    casa.lista[1]["ligado"] = True
    assert presenca.olhar(casa.dispositivos(None), agora=1040) == ["Cozinha"]
    assert "Cozinha" in ponte.avisos[-1][1]["texto"] and ponte.avisos[-1][1]["titulo"] == "Movimento em casa"
    # em casa: acender não gera aviso
    presenca.informar("200.1.1.1", agora=1100)
    casa.lista[1]["ligado"] = False; presenca.olhar(casa.dispositivos(None), agora=1110)
    casa.lista[1]["ligado"] = True; presenca.olhar(casa.dispositivos(None), agora=1140)
    assert len(ponte.avisos) == 1


def test_sem_noticia_nao_avisa(monkeypatch, tmp_path):
    ponte, casa = _preparar(monkeypatch, tmp_path)
    presenca.informar("177.9.9.9", agora=1000)
    presenca.olhar(casa.dispositivos(None), agora=1000 + presenca.VELHO + 10)
    casa.lista[1]["ligado"] = True
    presenca.olhar(casa.dispositivos(None), agora=1000 + presenca.VELHO + 40)
    assert ponte.avisos == []
    assert presenca.estado(1000 + presenca.VELHO + 40)["em_casa"] is None
