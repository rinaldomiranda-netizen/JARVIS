package br.com.jarvis.assistant.core

import java.io.IOException
import java.nio.file.Files
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VozTest {
    private val key = "AIzaTESTE_0123456789abcdefghijklmnopq"
    private val pcm = ByteArray(480) { 3 }
    private val audio = BrainProtocol.Audio(pcm, 24_000)
    private fun ok() = 200 to JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray()
        .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/L16;rate=24000").put("data", Base64.getEncoder().encodeToString(pcm)))))))).toString()

    @Test fun limiteDeUmModeloPassaParaOProximoComAMesmaVoz() {
        val usados = mutableListOf<String>()
        var corpo = ""
        val c = BrainClient { path, body, _, _ -> usados += path; corpo = body; if (path.startsWith("gemini-3.8")) 429 to "{}" else ok() }
        assertEquals(480, c.speech("Bom dia.", "Charon", BrainConfig(), key, agora = { 0L }).pcm.size)
        assertEquals(3, usados.size)
        assertTrue(usados.last().startsWith("gemini-3.1-flash-tts-preview"))
        assertTrue(corpo.contains("\"voiceName\":\"Charon\""))
        usados.clear()
        c.speech("Boa tarde.", "Charon", BrainConfig(), key, agora = { 1000L })
        assertEquals("os dois sem cota ficam de lado", 1, usados.size)
        usados.clear()
        c.speech("Boa noite.", "Charon", BrainConfig(), key, agora = { BrainClient.PAUSA_LIMITE_MS + 1 })
        assertEquals("depois da pausa tenta de novo", 3, usados.size)
    }

    @Test fun semRedeNaoInsisteNosOutrosModelos() {
        var n = 0
        val e = runCatching { BrainClient { _, _, _, _ -> n++; throw IOException("x") }.speech("oi", "Charon", BrainConfig(), key) }.exceptionOrNull() as BrainError
        assertEquals("sem_internet", e.reason); assertEquals(1, n)
    }

    @Test fun fraseFixaFicaGuardadaEConversaSoNaSegundaVez() {
        val dir = Files.createTempDirectory("vozes").toFile()
        val v = VozGuardada(dir, maximo = 2)
        assertTrue(v.guardar("Voltando.", "Charon", audio, true))
        assertArrayEquals(pcm, v.ler("  voltando. ", "Charon")!!.pcm)
        assertNull("outra voz não serve", v.ler("Voltando.", "Orus"))
        assertFalse(v.guardar("Faz sol hoje.", "Charon", audio, false)); assertNull(v.ler("Faz sol hoje.", "Charon"))
        assertTrue(v.guardar("Faz sol hoje.", "Charon", audio, false)); assertNotNull(v.ler("Faz sol hoje.", "Charon"))
        assertFalse(java.io.File(dir, "vistas.txt").readText().contains("sol"))
        v.guardar("Terceira.", "Charon", audio, true)
        assertEquals(2, dir.listFiles { f -> f.name.endsWith(".wav") }!!.size)
    }

    @Test fun codigoDaFalaIgualAoDoComputador() =
        assertEquals("24d45e5b9dc5c4ca03ce3c3497bcdf14", VozGuardada.codigo("Pois não,  senhor?", "Charon"))

    @Test fun azureEscapaOTextoEExplicaChaveRecusada() {
        var url = ""; var corpo = ""
        val a = VozAzure.falar("Tom & Jerry <oi>", VozAzure.PADRAO, "brazilsouth", "k".repeat(32)) { u, c, _ -> url = u; corpo = c; 200 to VozGuardada.wav(audio) }
        assertArrayEquals(pcm, a.pcm)
        assertEquals("https://brazilsouth.tts.speech.microsoft.com/cognitiveservices/v1", url)
        assertTrue(corpo.contains("Tom &amp; Jerry &lt;oi&gt;") && corpo.contains(VozAzure.PADRAO))
        val e = runCatching { VozAzure.falar("oi", VozAzure.PADRAO, "brazilsouth", "k".repeat(32)) { _, _, _ -> 401 to ByteArray(0) } }.exceptionOrNull() as BrainError
        assertTrue(e.speech.contains("recusou a chave"))
        assertEquals("brazilsouth", VozAzure.limparRegiao("Brazil South"))
    }
}
