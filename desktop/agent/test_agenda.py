"""Testes dos despertadores e lembretes do computador."""
import datetime as dt

import pytest

import agenda


@pytest.fixture(autouse=True)
def arquivo(tmp_path):
    agenda.usar_arquivo(tmp_path / "agenda.json")
    yield


AGORA = dt.datetime(2026, 12, 18, 15, 50)   # sexta-feira


def test_interpreta_horario_e_hora_que_ja_passou_vai_para_amanha():
    i = agenda.interpretar({"quando": "2026-12-18T16:30", "texto": "Reunião", "tipo": "lembrete"}, AGORA)
    assert i["quando"] == "2026-12-18T16:30" and i["texto"] == "Reunião"
    j = agenda.interpretar({"quando": "2026-12-18T06:30", "tipo": "despertador"}, AGORA)
    assert j["quando"] == "2026-12-19T06:30" and j["tipo"] == "despertador" and j["texto"] == "Hora de acordar"
    assert agenda.interpretar({"quando": "ontem"}, AGORA) is None
    assert agenda.interpretar({}, AGORA) is None


def test_dias_uteis_pula_fim_de_semana():
    i = agenda.interpretar({"quando": "2026-12-18T06:00", "tipo": "despertador", "repetir": "dias_uteis"}, AGORA)
    assert i["quando"] == "2026-12-21T06:00"   # segunda


def test_dispara_na_hora_e_reagenda_repetido(monkeypatch):
    monkeypatch.setattr(agenda.dt, "datetime", type("F", (dt.datetime,), {"now": classmethod(lambda c: AGORA)}))
    a = agenda.adicionar({"quando": "2026-12-18T16:00", "texto": "Tirar o bolo", "tipo": "lembrete"})
    b = agenda.adicionar({"quando": "2026-12-18T16:00", "texto": "Remédio", "tipo": "lembrete", "repetir": "todo_dia"})
    assert agenda.verificar(AGORA) == []
    saiu = agenda.verificar(dt.datetime(2026, 12, 18, 16, 0, 10))
    assert {s["texto"] for s in saiu} == {"Tirar o bolo", "Remédio"}
    itens = {i["id"]: i for i in agenda.listar()}
    assert itens[a["id"]]["estado"] == "tocou"
    assert itens[b["id"]]["estado"] == "ativo" and itens[b["id"]]["quando"] == "2026-12-19T16:00"
    assert agenda.verificar(dt.datetime(2026, 12, 18, 16, 1)) == []


def test_cancelar_e_perdido_depois_de_12_horas():
    a = agenda.adicionar({"quando": (dt.datetime.now() + dt.timedelta(hours=1)).strftime("%Y-%m-%dT%H:%M"), "texto": "X"})
    assert agenda.cancelar(a["id"]) and not agenda.cancelar(a["id"])
    b = agenda.adicionar({"quando": (dt.datetime.now() + dt.timedelta(minutes=5)).strftime("%Y-%m-%dT%H:%M"), "texto": "Y"})
    assert agenda.verificar(dt.datetime.now() + dt.timedelta(hours=13)) == []
    assert {i["id"]: i for i in agenda.listar()}[b["id"]]["estado"] == "perdido"


def test_cerebro_marca_lembrete_pela_conversa(monkeypatch, tmp_path):
    import cofre
    import main
    import cerebro
    c = cofre.Cofre(tmp_path)
    monkeypatch.setattr(cofre, "proteger", lambda b: b)
    monkeypatch.setattr(cofre, "abrir", lambda b: b)
    monkeypatch.setattr(main, "get_cofre", lambda: c)
    monkeypatch.setattr(main, "TOKEN", "t" * 40)
    c.guardar_segredo(cerebro.NOME_CHAVE, "AIza" + "x" * 35)
    quando = (dt.datetime.now() + dt.timedelta(hours=2)).strftime("%Y-%m-%dT%H:%M")
    corpos = []

    def falso(url, corpo, chave, tempo=25):
        corpos.append(corpo)
        texto = '{"resposta":"Marcado, senhor.","acao":{"tipo":"nenhuma"},"sensivel":false,"agendar":{"quando":"%s","texto":"Ligar para o cliente","tipo":"lembrete","repetir":"nunca"}}' % quando
        return {"candidates": [{"content": {"parts": [{"text": texto}]}}]}
    monkeypatch.setattr(cerebro, "postar_json", falso)
    dados = main.brain_conversar(main.PedidoCerebro(texto="me lembra daqui a 2 horas de ligar para o cliente", historico=[]), main.TOKEN)
    assert dados["agendado"] and "Ligar para o cliente" in dados["agendado"]
    assert any(i["texto"] == "Ligar para o cliente" for i in agenda.listar())
    assert "agendar" in corpos[0]["generationConfig"]["responseSchema"]["properties"]
    assert "despertador e lembretes de verdade" in corpos[0]["systemInstruction"]["parts"][0]["text"]
