package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Vetores gerados pelo ponte.py do computador: garantem que os dois lados falam a mesma língua. */
class PonteTest {
    private val chave = Base64.getDecoder().decode("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=")
    private val cifrado = "URwa3OSewrruySAv2UBbhUGBjIzCbOPqi/SzCYYU+BvsQfLnBDkF4x1pk03lwj8+fXz95Xvh+8bmlG12Afd1HR4aNlJ/H1m+SBBw4rhZskyRZH+Y6jWmcw9jkP8="

    @Test fun assinaturaIgualAoComputador() {
        assertEquals("b80650a55a4cb039fc8f7a1b83507994285bceceac752adcdc11bee9b519028a",
            Ponte.assinatura(chave, "POST", "/p/tela?largura=1280&qualidade=55", "1700000000000", "abcdefghijklmnop", "{\"x\":1}".toByteArray()))
    }

    @Test fun leQrDoComputador() {
        val p = Ponte.lerQr("JARVIS-PONTE:eyJ2IjoxLCJrIjoiQUFFQ0F3UUZCZ2NJQ1FvTERBME9EeEFSRWhNVUZSWVhHQmthR3h3ZEhoOD0iLCJ0IjoiamFydmlzLTAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2NyIsImlkIjoiYTFiMmMzZDQiLCJuIjoiUEMtUklOQUxETyJ9")
        assertNotNull(p)
        assertTrue(p!!.chave.contentEquals(chave))
        assertEquals("jarvis-0123456789abcdef01234567", p.canal)
        assertEquals("PC-RINALDO", p.nome)
        assertEquals(p, Ponte.Pareamento.ler(p.guardar()))
        assertNull(Ponte.lerQr("https://exemplo.com"))
    }

    @Test fun abreMensagemCifradaDoComputadorEAchaEndereco() {
        val linha = "{\"id\": \"m1\", \"time\": 1700000000, \"event\": \"message\", \"topic\": \"x\", \"message\": \"$cifrado\"}"
        val msgs = Ponte.lerCanal(chave, "{\"event\":\"open\"}\n$linha\n")
        assertEquals(1, msgs.size)
        assertEquals("https://abc-def.trycloudflare.com", Ponte.ultimoEndereco(msgs))
        assertTrue(Ponte.lerCanal(ByteArray(32), linha).isEmpty())
        assertEquals(listOf("https://abc-def.trycloudflare.com"), Ponte.enderecos(msgs + msgs))
    }

    @Test fun cifraIdaEVolta() {
        val o = org.json.JSONObject().put("tipo", "aviso").put("texto", "olá")
        assertEquals("olá", Ponte.decifrar(chave, Ponte.cifrar(chave, o))!!.getString("texto"))
    }

    @Test fun reconheceOrdemParaOComputador() {
        assertEquals("abre o RMD Móveis", Ponte.ordemParaComputador("Jarvis, no computador abre o RMD Móveis"))
        assertEquals("pesquisa previsão do tempo", Ponte.ordemParaComputador("no PC, pesquisa previsão do tempo."))
        assertEquals("abre o Excel", Ponte.ordemParaComputador("abre o Excel no computador"))
        assertNull(Ponte.ordemParaComputador("abre o WhatsApp"))
    }

    @Test
    fun falaDeCasaReconheceLuzesENaoConfundeLanterna() {
        assertTrue(Ponte.falaDeCasa("Jarvis, apaga as luzes"))
        assertTrue(Ponte.falaDeCasa("acende a luz da sala"))
        assertTrue(Ponte.falaDeCasa("desliga a lâmpada da cozinha"))
        assertTrue(Ponte.falaDeCasa("o que está aceso?"))
        assertTrue(Ponte.falaDeCasa("tem alguma luz acesa"))
        assertFalse(Ponte.falaDeCasa("liga a lanterna"))
        assertFalse(Ponte.falaDeCasa("abre o WhatsApp"))
        assertFalse(Ponte.falaDeCasa("liga para a Marlene"))
    }
}
