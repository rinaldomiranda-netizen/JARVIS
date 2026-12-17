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

    @Test fun pedidoDeVozNoFormatoDaDocumentacao38() {
        val body = JSONObject(BrainProtocol.ttsRequest("Boa noite, senhor.", "Charon"))
        val part = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0)
        assertEquals("o texto vai puro, sem a instrução de estilo", "Boa noite, senhor.", part.getString("text"))
        assertTrue(part.getJSONObject("speech_metadata").getString("style").contains("masculina"))
        val gen = body.getJSONObject("generationConfig")
        assertEquals("AUDIO", gen.getJSONArray("responseModalities").getString(0))
        assertEquals("Charon", gen.getJSONObject("speechConfig").getJSONObject("voiceConfig").getString("voice"))
        assertFalse("formato antigo não é mais usado", body.toString().contains("prebuiltVoiceConfig"))
    }

    @Test fun audioWavDosModelos38() {
        val pcm = ByteArray(480) { (it % 7).toByte() }
        val wav = wav(pcm, 24_000)
        val raw = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav")
                .put("data", Base64.getEncoder().encodeToString(wav)))))))).toString()
        val audio = BrainProtocol.parseTts(raw)!!
        assertEquals(24_000, audio.sampleRate)
        assertEquals("o cabeçalho RIFF não é tocado como som", pcm.size, audio.pcm.size)
        assertTrue(audio.pcm.contentEquals(pcm))
    }

    @Test fun pedidoDeConversaNaoCortaResposta() {
        val body = JSONObject(BrainProtocol.chatRequest("qual a capital da França?", emptyList(), config, device = "bateria 80%"))
        val gen = body.getJSONObject("generationConfig")
        assertTrue("o raciocínio do Gemini 3 conta no limite; 400 cortava a resposta", gen.getInt("maxOutputTokens") >= 2048)
        assertEquals("low", gen.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertFalse("Gemini 3 recomenda temperatura padrão", gen.has("temperature"))
        val system = body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(system.contains("bateria 80%"))
        val simple = JSONObject(BrainProtocol.chatRequest("oi", emptyList(), config, simple = true))
        assertFalse(simple.getJSONObject("generationConfig").has("responseSchema"))
    }

    @Test fun respostaVaziaOuCortadaViraErroClaro() {
        val empty = JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "MAX_TOKENS")
            .put("content", JSONObject().put("parts", JSONArray())))).toString()
        val e1 = runCatching { BrainProtocol.parseChat(empty, config) }.exceptionOrNull() as BrainError
        assertEquals("resposta_vazia", e1.reason)
        assertTrue(e1.detail.contains("MAX_TOKENS"))
        val cut = runCatching { BrainProtocol.parseChat(gemini("{\"resposta\":\"A capital"), config) }.exceptionOrNull() as BrainError
        assertEquals("resposta_cortada", cut.reason)
    }

    @Test fun erroTecnicoSemChave() {
        val e = BrainProtocol.errorFor(400, """{"error":{"message":"API key not valid. key=AIzaSyA1234567890abcdefghijklmnopqrstu"}}""")
        assertEquals("chave_recusada", e.reason)
        assertTrue(e.detail.startsWith("HTTP 400"))
        assertFalse(e.detail.contains("AIzaSy"))
    }

    @Test fun modelosConferidos() {
        assertEquals("gemini-3.8-flash", BrainConfig.DEFAULT_MODEL)
        assertEquals("gemini-3.8-flash-tts", BrainConfig.DEFAULT_TTS_MODEL)
        assertEquals("apelido antigo guardado volta ao padrão", BrainConfig.DEFAULT_MODEL, BrainConfig.chatModelOrDefault("gemini-flash-latest"))
        assertEquals("gemini-3.6-flash", BrainConfig.chatModelOrDefault("gemini-3.6-flash"))
        assertEquals(BrainConfig.DEFAULT_TTS_MODEL, BrainConfig.ttsModelOrDefault("gemini-2.5-flash-preview-tts"))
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

    companion object {
        /** Monta um WAV PCM 16 bits mono, como o devolvido pelos modelos gemini-3.8-*-tts. */
        fun wav(pcm: ByteArray, rate: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            fun i32(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff); out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff) }
            fun i16(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff) }
            out.write("RIFF".toByteArray()); i32(36 + pcm.size); out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
            out.write("data".toByteArray()); i32(pcm.size); out.write(pcm)
            return out.toByteArray()
        }
    }
}
