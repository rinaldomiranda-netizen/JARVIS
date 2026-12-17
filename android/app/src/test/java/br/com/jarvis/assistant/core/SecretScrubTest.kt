package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SecretScrubTest {
    @Test fun tiraChaveDoGoogle() {
        val out = SecretScrub.clean("erro com AIzaSyD-abcdefghijklmnopqrstuvwxyz012345 no pedido")
        assertFalse(out.contains("AIza"))
    }
    @Test fun tiraChaveConhecidaEParametro() {
        assertFalse(SecretScrub.clean("falhou: minha-chave-123456", "minha-chave-123456").contains("minha-chave"))
        assertFalse(SecretScrub.clean("url?key=abc123def").contains("abc123def"))
    }
    @Test fun textoComumFicaIgual() {
        assertEquals("HTTP 404: models/gemini-3.8-flash is not found", SecretScrub.clean("HTTP 404: models/gemini-3.8-flash is not found"))
    }
}
