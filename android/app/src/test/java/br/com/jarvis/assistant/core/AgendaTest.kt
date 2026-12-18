package br.com.jarvis.assistant.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class AgendaTest {
    private val agora = LocalDateTime.of(2026, 12, 18, 15, 50)   // sexta-feira

    private fun pedido(q: String, tipo: String = "lembrete", rep: String = "nunca", texto: String = "") =
        JSONObject().put("quando", q).put("tipo", tipo).put("repetir", rep).put("texto", texto)

    @Test fun horaDeHojeQueJaPassouVaiParaAmanha() {
        val i = Agenda.interpretar(pedido("2026-12-18T06:30", "despertador"), agora)!!
        assertEquals(LocalDateTime.of(2026, 12, 19, 6, 30), i.quando)
        assertEquals("Hora de acordar", i.texto)
        assertTrue(i.despertador)
    }

    @Test fun lembreteNoFuturoFicaComoPedido() {
        val i = Agenda.interpretar(pedido("2026-12-18T16:10", texto = "Tirar o bolo"), agora)!!
        assertEquals(LocalDateTime.of(2026, 12, 18, 16, 10), i.quando)
        assertEquals("Lembrete hoje às 16:10: Tirar o bolo", Agenda.descrever(i, LocalDate.of(2026, 12, 18)))
    }

    @Test fun diasUteisPulaOFimDeSemana() {
        val i = Agenda.interpretar(pedido("2026-12-18T06:00", "despertador", "dias_uteis"), agora)!!
        assertEquals(LocalDateTime.of(2026, 12, 21, 6, 0), i.quando)
        assertEquals(listOf(2, 3, 4, 5, 6), Agenda.diasRelogio("dias_uteis", i.quando))
    }

    @Test fun pedidoInvalidoNaoMarca() {
        assertNull(Agenda.interpretar(pedido("amanhã cedo"), agora))
        assertNull(Agenda.interpretar(JSONObject(), agora))
        assertNull(Agenda.interpretar(pedido("2026-12-10T08:00"), agora))
    }

    @Test fun guardaELeALista() {
        val i = Agenda.interpretar(pedido("2026-12-19T08:00", texto = "Remédio", rep = "todo_dia"), agora)!!
        val volta = Agenda.listaDe(Agenda.listaPara(listOf(i)))
        assertEquals(i, volta.single())
    }

    @Test fun cerebroSabeMarcar() {
        val schema = BrainProtocol.schema().getJSONObject("properties")
        assertTrue(schema.has("agendar"))
        assertTrue(Agenda.instrucao(agora).contains("2026-12-18T15:50"))
    }
}
