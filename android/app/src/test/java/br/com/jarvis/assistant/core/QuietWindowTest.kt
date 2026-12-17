package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietWindowTest {
    @Test
    fun semHistoricoUsaPadrao() {
        val w = QuietWindow()
        assertEquals(4_100, w.remuteAfterReadyMs())
        assertTrue(w.remuteAfterReadyMs() > w.releaseAfterReadyMs)
    }

    @Test
    fun aprendeASessaoMaisCurtaEAbafaAntesDoFechamento() {
        val w = QuietWindow()
        w.recordSilentSession(6_000)
        w.recordSilentSession(3_500)
        assertEquals(2_600, w.remuteAfterReadyMs())
    }

    @Test
    fun ignoraTemposAbsurdosENuncaFicaCurtoDemais() {
        val w = QuietWindow()
        w.recordSilentSession(10)
        w.recordSilentSession(120_000)
        assertEquals(4_100, w.remuteAfterReadyMs())
        w.recordSilentSession(900)
        assertEquals(1_200, w.remuteAfterReadyMs())
    }
}
