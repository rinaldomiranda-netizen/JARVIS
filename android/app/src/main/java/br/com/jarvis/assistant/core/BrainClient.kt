package br.com.jarvis.assistant.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * Cliente do Gemini sem nada de Android, para poder ser testado no computador e na nuvem
 * com um servidor falso ([Transport]) ou com a chave real (teste opcional).
 * A chave vai só no cabeçalho x-goog-api-key, nunca na URL nem no corpo.
 */
class BrainClient(private val transport: Transport) {

    /** Uma ida e volta HTTP. Devolve o código e o corpo; erro de rede lança IOException. */
    fun interface Transport {
        @Throws(IOException::class)
        fun post(path: String, body: String, key: String, timeoutMs: Int): Pair<Int, String>
    }

    data class ChatResult(val reply: BrainReply, val simpleMode: Boolean, val millis: Long)

    private fun model(name: String) = URLEncoder.encode(name, "UTF-8")

    private fun call(path: String, body: String, key: String?, config: BrainConfig, timeoutMs: Int): String {
        if (key.isNullOrBlank()) throw BrainProtocol.noKey(config.title)
        val (code, text) = try {
            transport.post(path, body, key, timeoutMs)
        } catch (e: UnknownHostException) {
            throw BrainProtocol.offline(config.title, "sem DNS/rede: ${e.javaClass.simpleName}")
        } catch (e: SocketTimeoutException) {
            throw BrainProtocol.offline(config.title, "tempo esgotado (${timeoutMs / 1000}s)")
        } catch (e: IOException) {
            throw BrainProtocol.offline(config.title, "falha de rede: ${e.javaClass.simpleName}")
        }
        if (code !in 200..299) throw BrainProtocol.errorFor(code, SecretScrub.clean(text, key).take(2000), config.title)
        return text
    }

    /**
     * Pergunta ao Gemini com o histórico. Se o pedido completo for recusado (HTTP 400),
     * tenta uma vez no modo simples (texto puro, sem ações), para não deixar o usuário sem resposta.
     * O histórico só é atualizado quando a resposta chega inteira.
     */
    fun chat(text: String, history: ConversationHistory, config: BrainConfig, key: String?, device: String = "",
             facts: List<String> = emptyList()): ChatResult {
        val started = System.nanoTime()
        val past = history.list()
        val path = model(config.model) + ":generateContent"
        var simple = false
        // Tentativas: completo com pesquisa, completo sem pesquisa, simples com pesquisa, simples sem nada.
        val attempts = listOf(false to true, false to false, true to true, true to false)
        var got: BrainReply? = null
        // Prazo total da pergunta: antes eram até 4 tentativas de 40 s (quase 3 minutos calado). Agora, no máximo ~30 s.
        val prazo = started + TOTAL_MS * 1_000_000L
        for ((i, attempt) in attempts.withIndex()) {
            simple = attempt.first
            val resta = ((prazo - System.nanoTime()) / 1_000_000).toInt()
            if (resta < 5_000) throw BrainProtocol.offline(config.title, "tempo esgotado (${TOTAL_MS / 1000}s no total)")
            try {
                got = BrainProtocol.parseChat(call(path, BrainProtocol.chatRequest(text, past, config, device, simple = simple,
                    facts = facts, search = attempt.second), key, config, minOf(resta, 25_000)), config)
                break
            } catch (e: BrainError) {
                if (e.reason !in setOf("pedido_recusado", "resposta_vazia", "resposta_cortada") || i == attempts.lastIndex) throw e
            }
        }
        val reply = got!!
        history.add(false, text)
        history.add(true, reply.speech)
        return ChatResult(reply, simple, (System.nanoTime() - started) / 1_000_000)
    }

    private val pausa = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Voz do Gemini: devolve PCM 16 bits mono, ou lança BrainError com o motivo do primeiro modelo.
     * Cada modelo tem o seu limite por dia: acabou um, passa para o próximo, com a mesma voz.
     */
    fun speech(text: String, voice: String, config: BrainConfig, key: String?, estilo: String = BrainProtocol.TTS_STYLE,
               agora: () -> Long = { System.nanoTime() / 1_000_000 }): BrainProtocol.Audio {
        if (key.isNullOrBlank()) throw BrainProtocol.noKey(config.title)
        var primeiro: BrainError? = null
        for (m in listOf(config.ttsModel) + BrainConfig.TTS_MODELS.filter { it != config.ttsModel }) {
            if ((pausa[m] ?: Long.MIN_VALUE) > agora()) {
                primeiro = primeiro ?: BrainError("limite", "O limite da voz do Gemini acabou por agora, ${config.title}.", "$m em pausa pelo limite")
                continue
            }
            try {
                val corpo = if (m.contains("-3.8-")) BrainProtocol.ttsRequest(text, voice, estilo) else BrainProtocol.ttsRequestClassico(text, voice)
                return BrainProtocol.parseTts(call(model(m) + ":generateContent", corpo, key, config, 35_000))
                    ?: throw BrainError("sem_audio", "A voz do Gemini não devolveu áudio.", "resposta sem inlineData de áudio PCM/WAV")
            } catch (e: BrainError) {
                primeiro = primeiro ?: e
                if (e.reason == "limite" || e.reason == "modelo_inexistente") pausa[m] = agora() + PAUSA_LIMITE_MS
                if (e.reason == "chave_recusada" || e.reason == "sem_internet") break
            }
        }
        throw primeiro!!
    }

    companion object {
        const val TOTAL_MS = 30_000
        /** Modelo de voz sem cota fica 10 minutos de lado. */
        const val PAUSA_LIMITE_MS = 600_000L
        /** Transporte real, só com java.net (funciona no Android e no computador). */
        val HTTP = Transport { path, body, key, timeoutMs ->
            val conn = URL(BrainProtocol.API_BASE + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = timeoutMs
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("x-goog-api-key", key)
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
            } finally {
                conn.disconnect()
            }
        }
    }
}
