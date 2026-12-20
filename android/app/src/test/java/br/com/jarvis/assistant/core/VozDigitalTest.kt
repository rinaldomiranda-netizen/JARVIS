package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reconhecimento aproximado da voz com vozes sintéticas (tom e timbre conhecidos). */
class VozDigitalTest {
    private val homem = listOf(700.0, 1200.0, 2500.0)
    private val outroHomem = listOf(550.0, 1700.0, 2400.0)
    private val mulher = listOf(850.0, 1600.0, 2900.0)

    private fun fala(tom: Double, formantes: List<Double>, s: Int) =
        VozDigital.analisar(VozDigital.vozSintetica(tom + (s % 3) * 3, formantes.map { it * (1 + 0.02 * ((s % 5) - 2)) }, 1.2, s))

    @Test fun tomSeparaVozMasculinaEFeminina() {
        val h = fala(115.0, homem, 1)
        val m = fala(210.0, mulher, 2)
        assertTrue("tom do homem ${h.tom}", h.tom in 105.0..130.0)
        assertTrue("tom da mulher ${m.tom}", m.tom in 195.0..230.0)
        assertEquals(VozDigital.Genero.MASCULINA, VozDigital.genero(h.tom))
        assertEquals(VozDigital.Genero.FEMININA, VozDigital.genero(m.tom))
        assertEquals(VozDigital.Genero.INCERTA, VozDigital.genero(165.0))
        assertEquals(VozDigital.Genero.INCERTA, VozDigital.genero(0.0))
    }

    @Test fun reconheceQuemFoiCadastradoERecusaOutraVoz() {
        val dono = VozDigital.perfil((1..5).map { fala(115.0, homem, it) })!!
        val esposa = VozDigital.perfil((1..5).map { fala(210.0, mulher, it + 10) })!!
        val perfis = listOf(dono, esposa)
        assertEquals(0, VozDigital.identificar(fala(118.0, homem, 99), perfis))
        assertEquals(1, VozDigital.identificar(fala(205.0, mulher, 77), perfis))
        assertNull(VozDigital.identificar(fala(125.0, outroHomem, 55), perfis))
    }

    @Test fun silencioNaoViraVozENemCadastro() {
        val silencio = VozDigital.analisar(ShortArray(16_000))
        assertTrue(!silencio.valida)
        assertNull(VozDigital.perfil(listOf(silencio, silencio, silencio)))
        assertNull(VozDigital.identificar(silencio, emptyList()))
    }

    @Test fun perfilGuardadoVoltaIgual() {
        val p = VozDigital.perfil((1..4).map { fala(120.0, homem, it) })!!
        val lido = VozDigital.ler(VozDigital.guardar(p))
        assertNotNull(lido)
        assertEquals(p.limiar, lido!!.limiar, 1e-4)
        assertEquals(p.vetor.size, lido.vetor.size)
        assertNull(VozDigital.ler("1,2,3"))
    }
}
