package br.com.jarvis.assistant.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class BrainProtocolTest {
    private val config = BrainConfig()

    private fun gemini(inner: String): String = JSONObject().put("candidates", JSONArray().put(JSONObject()
        .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", inner)))))).toString()

    @Test fun pedidoLevaPersonaHistoricoEEsquema() {
        val history = listOf(ConversationHistory.Item(false, "oi"), ConversationHistory.Item(true, "Olá, senhor."))
        val body = JSONObject(BrainProtocol.chatRequest("abrir calculadora", history, config))
        val system = body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(system.contains("português do Brasil"))
        assertTrue(system.contains("\"senhor\""))
        val contents = body.getJSONArray("contents")
        assertEquals(3, contents.length())
        assertEquals("model", contents.getJSONObject(1).getString("role"))
        assertEquals("application/json", body.getJSONObject("generationConfig").getString("responseMimeType"))
        assertFalse("a chave nunca vai no corpo", body.toString().contains("key"))
    }

    @Test fun conversaSemAcao() {
        val r = BrainProtocol.parseChat(gemini("""{"resposta":"Boa noite, senhor.","acao":{"tipo":"nenhuma"},"sensivel":false}"""), config)
        assertEquals("Boa noite, senhor.", r.speech)
        assertNull(r.action)
        assertFalse(r.confirm)
    }

    @Test fun acaoLiberadaViraComandoFixo() {
        val r = BrainProtocol.parseChat(gemini("""{"resposta":"Abrindo, senhor.","acao":{"tipo":"abrir_app","argumento":"WhatsApp"},"sensivel":false}"""), config)
        assertEquals(MobileAction.ABRIR_APP, r.action!!.action)
        assertEquals("OPEN_APP", r.action!!.action.command)
        assertEquals("WhatsApp", r.action!!.argument)
        assertFalse(r.confirm)
    }

    @Test fun digitarESensivelPedemConfirmacao() {
        val typed = BrainProtocol.parseChat(gemini("""{"resposta":"Certo.","acao":{"tipo":"digitar","argumento":"bom dia"},"sensivel":false}"""), config)
        assertTrue(typed.confirm)
        val send = BrainProtocol.parseChat(gemini("""{"resposta":"Certo.","acao":{"tipo":"tocar_texto","argumento":"Enviar"},"sensivel":false}"""), config)
        assertTrue(send.confirm)
        val flagged = BrainProtocol.parseChat(gemini("""{"resposta":"Certo.","acao":{"tipo":"tocar_texto","argumento":"OK"},"sensivel":true}"""), config)
        assertTrue(flagged.confirm)
    }

    @Test fun acaoDesligadaOuInventadaEBloqueada() {
        val noCamera = config.copy(allowed = config.allowed - MobileAction.CAMERA_LIGAR)
        val off = BrainProtocol.parseChat(gemini("""{"resposta":"Ligando.","acao":{"tipo":"camera_ligar"},"sensivel":false}"""), noCamera)
        assertNull(off.action)
        assertTrue(off.blocked)
        assertTrue(off.speech.contains("não está liberada"))
        val invented = BrainProtocol.parseChat(gemini("""{"resposta":"Apagando.","acao":{"tipo":"apagar_tudo"},"sensivel":true}"""), config)
        assertNull(invented.action)
        val missingArg = BrainProtocol.parseChat(gemini("""{"resposta":"Abrindo.","acao":{"tipo":"abrir_app"},"sensivel":false}"""), config)
        assertNull(missingArg.action)
    }

    @Test fun respostaForaDoFormatoViraSoFala() {
        val r = BrainProtocol.parseChat(gemini("Olá, senhor."), config)
        assertEquals("Olá, senhor.", r.speech)
        assertNull(r.action)
    }

    @Test fun errosViramFalasEmPortugues() {
        assertEquals("chave_recusada", BrainProtocol.errorFor(400, "API_KEY_INVALID").reason)
        assertEquals("chave_recusada", BrainProtocol.errorFor(403, "").reason)
        assertEquals("limite", BrainProtocol.errorFor(429, "").reason)
        assertEquals("modelo_inexistente", BrainProtocol.errorFor(404, "").reason)
        assertTrue(BrainProtocol.noKey().speech.contains("comandos fixos"))
        assertTrue(BrainProtocol.offline().speech.contains("sem internet"))
    }

    @Test fun vozDoGeminiSoMasculinaDaLista() {
        val body = BrainProtocol.ttsRequest("Olá", "Kore")
        assertTrue(body.contains("Charon"))
        assertFalse(body.contains("Kore"))
        assertTrue(GeminiVoices.isValid("Orus"))
    }

    @Test fun audioDoGemini() {
        val pcm = byteArrayOf(1, 2, 3, 4)
        val raw = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/L16;codec=pcm;rate=24000")
                .put("data", Base64.getEncoder().encodeToString(pcm)))))))).toString()
        val audio = BrainProtocol.parseTts(raw)
        assertNotNull(audio)
        assertEquals(24000, audio!!.sampleRate)
        assertEquals(4, audio.pcm.size)
        assertNull(BrainProtocol.parseTts("{}"))
    }

    @Test fun modelosValidos() {
        assertTrue(BrainConfig.isValidModel("gemini-flash-latest"))
        assertFalse(BrainConfig.isValidModel("../x"))
    }
}
