package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeGateTest {
    private var clock = 1_000L
    private val gate = WakeGate(attentiveMs = 8_000, followMs = 8_000) { clock }

    @Test fun comandoNaMesmaFraseExecutaSemJarvis() {
        assertEquals(WakeGate.Decision.Run("abrir calculadora"), gate.hear("Jarvis, abrir calculadora"))
        assertEquals(WakeGate.Decision.Run("que horas são"), gate.hear("ok jarbas que horas são"))
        assertEquals(WakeGate.Decision.Run("ligar a câmera"), gate.hear("ligar a câmera, Jarvis"))
    }

    @Test fun jarvisSozinhoFicaAtentoPorAlgunsSegundos() {
        assertEquals(WakeGate.Decision.Attend, gate.hear("Jarvis"))
        clock += 3_000
        assertEquals(WakeGate.Decision.Run("voltar"), gate.hear("voltar"))
        assertEquals(WakeGate.Decision.Ignore, gate.hear("voltar"))
    }

    @Test fun janelaExpiraEFrasesSemJarvisSaoIgnoradas() {
        assertEquals(WakeGate.Decision.Ignore, gate.hear("abrir mapas"))
        gate.hear("Jarvis")
        clock += 9_000
        assertEquals(WakeGate.Decision.Ignore, gate.hear("abrir mapas"))
    }

    @Test fun continuacaoDepoisDaResposta() {
        gate.follow()
        assertTrue(gate.attentive())
        assertEquals(WakeGate.Decision.Run("e amanhã?"), gate.hear("e amanhã?"))
        assertFalse(gate.attentive())
    }

    @Test fun semPalavraDeAtivacaoTudoExecuta() {
        assertEquals(WakeGate.Decision.Run("abrir mapas"), gate.hear("abrir mapas", enabled = false))
        assertEquals(WakeGate.Decision.Ignore, gate.hear("   "))
    }

    @Test fun confirmacaoPorVoz() {
        assertEquals(true, confirmationAnswer("Sim, pode"))
        assertEquals(true, confirmationAnswer("Jarvis, confirmo"))
        assertEquals(false, confirmationAnswer("não"))
        assertEquals(false, confirmationAnswer("Cancelar"))
        assertNull(confirmationAnswer("talvez"))
    }

    @Test fun historicoGuardaSoAsUltimasFalas() {
        val h = ConversationHistory(max = 3)
        (1..5).forEach { h.add(it % 2 == 0, "fala $it") }
        assertEquals(listOf("fala 3", "fala 4", "fala 5"), h.list().map { it.text })
        h.clear()
        assertTrue(h.list().isEmpty())
    }

    @Test fun janelaContaDoFimDaFalaDoJarvis() {
        // Resposta começa: janela armada. A fala do Gemini demora mais que a janela inteira.
        gate.follow()
        clock += 15_000
        assertFalse(gate.attentive())
        gate.speechEnded()
        clock += 5_000
        assertEquals(WakeGate.Decision.Run("e quanto custa?"), gate.hear("e quanto custa?"))
    }

    @Test fun fimDeFalaSemRespostaNaoAbreJanela() {
        gate.speechEnded()
        assertEquals(WakeGate.Decision.Ignore, gate.hear("conversa da sala"))
    }

    @Test fun javaTambemContaComoJarvis() {
        assertEquals(WakeGate.Decision.Run("que horas são"), gate.hear("Java, que horas são"))
    }

    @Test fun padraoDaJanelaDeConversaEhVinteSegundos() {
        var t = 0L
        val g = WakeGate { t }
        g.follow()
        t += 19_000
        assertTrue(g.attentive())
    }
}
