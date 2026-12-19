package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** Valores gerados pelo pareamento.py do JARVIS Desktop: os dois lados precisam bater. */
class ParAutoTest {
    private val b64 = Base64.getDecoder()
    private val devPriv = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgNTd+XNMf4d5UfoeE7jnhRyCGABmCtDNtnwDhG3saVtuhRANCAARb2lvcGCeyLIugmJx3Yssf1ynx0dwB9CDCb6DM4G+QZki86aOX+jViFQZqfUQBZlr6xR39s2uqEna5r6j7r3FF"
    private val pubDev = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEW9pb3BgnsiyLoJicd2LLH9cp8dHcAfQgwm+gzOBvkGZIvOmjl/o1YhUGan1EAWZa+sUd/bNrqhJ2ua+o+69xRQ=="
    private val pubPc = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAETcTcTRatliTJTjSa8B/oNgBuuq1GX48ZklwGWPVgT6ElbRZsFiTd1ze98+iEHiTTXWjqtC/nBwe8ZDjxWaX3cg=="
    private val cifrado = "uI7JOCQaIQ0sCNtdn9V788xp2v6mGa4D7aY/8BHFp8TP0aUA05rnWHBfqA4hIaEwSGPCFonCGfSw7K6cOLNlW+b/WW+eokEixtEfCO68Z6K2KcpAq62IF9QIro96ot5h9wik/53Le4OUvmaZOKXXxbZJNN9bs7EluR/gPGeahMlbSvhDAdgrCkxjItORuZzutQS0zOfgZiSkbTS5b44="

    @Test fun canalECodigoIguaisAoComputador() {
        assertEquals("jarvis-par-f0d83e36ae38a9c9da82b587", ParAuto.canal("200.150.10.5"))
        assertEquals("218288", ParAuto.codigo(ByteArray(91) { it.toByte() }, ByteArray(91) { (it + 91).toByte() }))
        assertEquals("797777", ParAuto.codigo(b64.decode(pubPc), b64.decode(pubDev)))
    }

    @Test fun abreAChaveEntreguePeloComputador() {
        val priv = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(b64.decode(devPriv)))
        val carga = ParAuto.abrir(ParAuto.segredo(priv, b64.decode(pubPc)), cifrado)
        val p = ParAuto.pareamento(carga)
        assertNotNull(p)
        assertEquals("jarvis-" + "b".repeat(24), p!!.canal)
        assertEquals("PC-RINALDO", p.nome)
        assertEquals(32, p.chave.size)
    }

    @Test fun lerSoMensagensDestePedido() {
        val linha = """{"event":"message","message":"{\"j\":\"par\",\"tipo\":\"oferta\",\"rid\":\"0123456789abcdef\",\"pub\":\"x\"}"}"""
        assertEquals("oferta", ParAuto.ler(linha, "0123456789abcdef")!!.getString("tipo"))
        assertNull(ParAuto.ler(linha, "ffffffffffffffff"))
        assertNull(ParAuto.ler("""{"event":"keepalive"}""", "0123456789abcdef"))
        val k = ParAuto.novaChave()
        assertEquals(91, k.public.encoded.size)
        assertEquals(16, ParAuto.novoRid().length)
    }
}
