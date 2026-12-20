package br.com.jarvis.assistant.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Base64

/**
 * Conversa de ponta a ponta com um servidor falso do Gemini: perguntas gerais, contexto,
 * continuidade, falhas de rede e recuperação. A chave real nunca é usada aqui.
 */
class BrainClientTest {
    private val config = BrainConfig()
    private val key = "chave-de-teste-0123456789"

    /** Servidor falso: guarda os pedidos e responde em sequência. */
    private class FakeGemini(vararg val replies: () -> Pair<Int, String>) : BrainClient.Transport {
        val paths = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        val keys = mutableListOf<String>()
        override fun post(path: String, body: String, key: String, timeoutMs: Int): Pair<Int, String> {
            paths += path; bodies += body; keys += key
            return replies[(paths.size - 1).coerceAtMost(replies.size - 1)]()
        }
    }

    private fun ok(resposta: String, acao: String = "nenhuma", argumento: String? = null): () -> Pair<Int, String> = {
        val inner = JSONObject().put("resposta", resposta).put("sensivel", false)
            .put("acao", JSONObject().put("tipo", acao).apply { argumento?.let { put("argumento", it) } })
        200 to JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP")
            .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", inner.toString())))))).toString()
    }

    private fun userTexts(body: String): List<String> {
        val contents = JSONObject(body).getJSONArray("contents")
        return (0 until contents.length()).map { contents.getJSONObject(it).getJSONArray("parts").getJSONObject(0).getString("text") }
    }

    @Test fun perguntaGeralRecebeRespostaEmPortugues() {
        val fake = FakeGemini(ok("A capital da França é Paris, senhor."))
        val h = ConversationHistory()
        val r = BrainClient(fake).chat("qual a capital da França?", h, config, key)
        assertEquals("A capital da França é Paris, senhor.", r.reply.speech)
        assertNull(r.reply.action)
        assertEquals("gemini-3.8-flash:generateContent", fake.paths.single())
        assertEquals(2, h.list().size)
    }

    @Test fun conversaContextualLevaOHistorico() {
        val fake = FakeGemini(ok("Anotado, senhor: amanhã às 9 o senhor vai ao dentista."), ok("Às 9 da manhã, senhor."))
        val h = ConversationHistory()
        val client = BrainClient(fake)
        client.chat("amanhã às 9 vou ao dentista", h, config, key)
        client.chat("a que horas é mesmo?", h, config, key)
        val second = userTexts(fake.bodies[1])
        assertEquals(listOf("amanhã às 9 vou ao dentista", "Anotado, senhor: amanhã às 9 o senhor vai ao dentista.", "a que horas é mesmo?"), second)
        val roles = JSONObject(fake.bodies[1]).getJSONArray("contents").let { c -> (0 until c.length()).map { c.getJSONObject(it).getString("role") } }
        assertEquals(listOf("user", "model", "user"), roles)
    }

    @Test fun continuidadeDeDialogoGuardaAsUltimasFalas() {
        val fake = FakeGemini(ok("Certo."))
        val h = ConversationHistory(4)
        val client = BrainClient(fake)
        repeat(5) { client.chat("frase $it", h, config, key) }
        val last = userTexts(fake.bodies.last())
        assertEquals("frase 4", last.last())
        assertTrue("guarda o contexto recente", last.contains("frase 3"))
        assertFalse("descarta o mais antigo", last.contains("frase 0"))
    }

    @Test fun perguntaSobreOAparelhoLevaASituacaoAtual() {
        val fake = FakeGemini(ok("O senhor está com 42% de bateria."))
        BrainClient(fake).chat("quanto de bateria eu tenho?", ConversationHistory(), config, key, device = "bateria 42%; Android 15")
        val system = JSONObject(fake.bodies.single()).getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(system.contains("bateria 42%"))
    }

    @Test fun pedidoParaAbrirAppViraAcaoLiberada() {
        val fake = FakeGemini(ok("Abrindo o WhatsApp, senhor.", "abrir_app", "WhatsApp"))
        val r = BrainClient(fake).chat("dá pra abrir aquele app de mensagens verde?", ConversationHistory(), config, key)
        assertEquals(MobileAction.ABRIR_APP, r.reply.action!!.action)
        assertEquals("WhatsApp", r.reply.action!!.argument)
    }

    @Test fun leituraDeTelaELocalizacaoSoComAcaoLiberada() {
        val fake = FakeGemini(ok("Lendo a tela.", "ler_tela"), ok("Vendo onde o senhor está.", "minha_localizacao"))
        val client = BrainClient(fake)
        assertEquals(MobileAction.LER_TELA, client.chat("me diz o que aparece aqui", ConversationHistory(), config, key).reply.action!!.action)
        val semGps = config.copy(allowed = config.allowed - MobileAction.MINHA_LOCALIZACAO)
        val r = client.chat("em que rua eu estou?", ConversationHistory(), semGps, key)
        assertNull("ação desligada não executa", r.reply.action)
        assertTrue(r.reply.blocked)
    }

    @Test fun falhaDeRedeNaoEstragaOHistoricoERecupera() {
        var fail = true
        val transport = BrainClient.Transport { _, _, _, _ -> if (fail) throw IOException("rede caiu") else ok("Voltei, senhor.")() }
        val client = BrainClient(transport)
        val h = ConversationHistory()
        val e = runCatching { client.chat("oi", h, config, key) }.exceptionOrNull() as BrainError
        assertEquals("sem_internet", e.reason)
        assertTrue(e.speech.contains("sem internet"))
        assertTrue("falha não entra no histórico", h.list().isEmpty())
        fail = false
        assertEquals("Voltei, senhor.", client.chat("oi de novo", h, config, key).reply.speech)
        assertEquals(2, h.list().size)
    }

    @Test fun tempoEsgotadoTemMotivoProprio() {
        val client = BrainClient { _, _, _, _ -> throw SocketTimeoutException() }
        val e = runCatching { client.chat("oi", ConversationHistory(), config, key) }.exceptionOrNull() as BrainError
        assertEquals("sem_internet", e.reason)
        assertTrue(e.detail.contains("tempo esgotado"))
    }

    @Test fun pedidoRecusadoTentaModoSimples() {
        val plain = { 200 to JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", "Boa noite, senhor.")))))).toString() }
        val refused = { 400 to """{"error":{"message":"Invalid JSON payload received. Unknown name \"thinkingConfig\""}}""" }
        val fake = FakeGemini(refused, refused, plain)
        val r = BrainClient(fake).chat("boa noite", ConversationHistory(), config, key)
        assertTrue(r.simpleMode)
        assertEquals("Boa noite, senhor.", r.reply.speech)
        assertTrue("1ª tentativa com Pesquisa Google", JSONObject(fake.bodies[0]).has("tools"))
        assertFalse("2ª tentativa sem pesquisa", JSONObject(fake.bodies[1]).has("tools"))
        assertFalse(JSONObject(fake.bodies[2]).getJSONObject("generationConfig").has("responseSchema"))
    }

    @Test fun pesquisaGoogleEJsonComTextoAntes() {
        val withPrefix = { 200 to JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", "Aqui: {\"resposta\":\"Faz 29 graus em Aracaju, senhor.\",\"acao\":{\"tipo\":\"nenhuma\"},\"sensivel\":false}")))))).toString() }
        val fake = FakeGemini(withPrefix)
        val r = BrainClient(fake).chat("como está o tempo?", ConversationHistory(), config, key)
        assertEquals("Faz 29 graus em Aracaju, senhor.", r.reply.speech)
        val body = JSONObject(fake.bodies[0])
        assertTrue(body.getJSONArray("tools").getJSONObject(0).has("google_search"))
        assertTrue(body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text").contains("Aracaju"))
    }

    @Test fun semChaveNaoChamaAInternet() {
        val fake = FakeGemini(ok("nunca"))
        val e = runCatching { BrainClient(fake).chat("oi", ConversationHistory(), config, null) }.exceptionOrNull() as BrainError
        assertEquals("sem_chave", e.reason)
        assertTrue(fake.paths.isEmpty())
    }

    @Test fun chaveSoNoCabecalho() {
        val fake = FakeGemini(ok("Certo."))
        BrainClient(fake).chat("oi", ConversationHistory(), config, key)
        assertEquals(key, fake.keys.single())
        assertFalse(fake.paths.single().contains(key))
        assertFalse(fake.bodies.single().contains(key))
    }

    @Test fun chaveRecusadaTemDetalheSemAChave() {
        val fake = FakeGemini({ 400 to """{"error":{"message":"API key not valid ($key). Please pass a valid API key.","status":"INVALID_ARGUMENT"}}""" })
        val e = runCatching { BrainClient(fake).chat("oi", ConversationHistory(), config, key) }.exceptionOrNull() as BrainError
        assertEquals("chave_recusada", e.reason)
        assertFalse(e.detail.contains(key))
    }

    @Test fun vozCharonDevolveAudio() {
        val pcm = ByteArray(4800) { 1 }
        val wav = BrainProtocolTest.wav(pcm, 24_000)
        val fake = FakeGemini({ 200 to JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.getEncoder().encodeToString(wav)))))))).toString() })
        val audio = BrainClient(fake).speech("Às suas ordens.", "Charon", config, key)
        assertEquals(pcm.size, audio.pcm.size)
        assertEquals("gemini-3.8-flash-tts:generateContent", fake.paths.single())
        assertTrue(fake.bodies.single().contains("\"voice\":\"Charon\""))
    }

    @Test fun vozSemAudioViraErroVisivel() {
        val fake = FakeGemini({ 200 to """{"candidates":[{"content":{"parts":[{"text":"não sei falar"}]}}]}""" })
        val e = runCatching { BrainClient(fake).speech("oi", "Charon", config, key) }.exceptionOrNull() as BrainError
        assertEquals("sem_audio", e.reason)
    }

    @Test fun vozComModeloInexistenteViraErroVisivel() {
        val fake = FakeGemini({ 404 to """{"error":{"message":"models/x is not found"}}""" })
        val e = runCatching { BrainClient(fake).speech("oi", "Charon", config, key) }.exceptionOrNull() as BrainError
        assertEquals("modelo_inexistente", e.reason)
        assertTrue(e.detail.contains("not found"))
    }

    @Test fun naoFicaCaladoPorMinutosQuandoOGeminiDemora() {
        // Cada tentativa "demora" o tempo pedido; antes eram 4 x 40 s. Agora a soma dos prazos fica em ~30 s.
        val pedidos = mutableListOf<Int>()
        val lento = object : BrainClient.Transport {
            override fun post(path: String, body: String, key: String, timeoutMs: Int): Pair<Int, String> {
                pedidos += timeoutMs
                return 200 to JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP")
                    .put("content", JSONObject().put("parts", JSONArray())))).toString()   // resposta vazia: força nova tentativa
            }
        }
        runCatching { BrainClient(lento).chat("oi", ConversationHistory(), config, key) }
        assertTrue("prazo por tentativa $pedidos", pedidos.all { it <= 25_000 })
        assertTrue("soma dos prazos $pedidos", pedidos.first() <= BrainClient.TOTAL_MS)
    }

    @Test fun respostaTrazEmocao() {
        val inner = JSONObject().put("resposta", "Ha ha! Boa, senhor.").put("sensivel", false).put("emocao", "rindo")
            .put("acao", JSONObject().put("tipo", "nenhuma"))
        val raw = JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP")
            .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", inner.toString())))))).toString()
        assertEquals("rindo", BrainProtocol.parseChat(raw, config).emocao)
        val estranho = raw.replace("rindo", "furioso")
        assertEquals("neutro", BrainProtocol.parseChat(estranho, config).emocao)
        assertTrue(BrainProtocol.estiloDaEmocao("triste").contains("triste"))
        assertTrue(JSONObject(BrainProtocol.ttsRequest("Oi", "Kore", BrainProtocol.estiloDaEmocao("alegre"))).toString().contains("alegre"))
    }

    @Test fun personalidadeSoComOutrasPessoasEBibliaSempre() {
        val dono = BrainProtocol.systemInstruction(config)
        val outro = BrainProtocol.systemInstruction(config.copy(outraPessoa = true))
        assertTrue(dono.contains("especialista em Bíblia"))
        assertTrue(!dono.contains("NÃO é o proprietário"))
        assertTrue(outro.contains("NÃO é o proprietário") && outro.contains("sarcasmo"))
        assertTrue(dono.contains("a paz do Senhor") && dono.contains("sem alma"))
        assertTrue(outro.contains("evangelizar, sempre com gentileza") && !dono.contains("evangelizar, sempre com gentileza"))
        assertTrue(JSONObject(BrainProtocol.chatRequest("oi", emptyList(), config)).toString().contains("emocao"))
    }
}
