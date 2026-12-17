package br.com.jarvis.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import br.com.jarvis.assistant.core.BrainError
import br.com.jarvis.assistant.core.BrainProtocol
import br.com.jarvis.assistant.core.BrainReply
import br.com.jarvis.assistant.core.ConversationHistory
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Cliente do Gemini no celular. A chave vai só no cabeçalho x-goog-api-key, nunca na URL,
 * e é lida do cofre do Android a cada pedido. Nada é guardado na internet pelo JARVIS.
 */
object JarvisBrain {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    val history = ConversationHistory(10)

    private fun post(context: Context, path: String, body: String, timeoutMs: Int): String {
        val key = SecretStore.read(context, JarvisSettings.GEMINI_SECRET)
            ?: throw BrainProtocol.noKey(JarvisSettings.brain.value.title)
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
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw BrainProtocol.errorFor(code, text.take(2000), JarvisSettings.brain.value.title)
            return text
        } catch (e: IOException) {
            throw BrainProtocol.offline(JarvisSettings.brain.value.title)
        } finally {
            conn.disconnect()
        }
    }

    private fun model(name: String) = URLEncoder.encode(name, "UTF-8")

    /** Conversa com o Gemini em segundo plano. A resposta chega na thread principal. */
    fun chat(context: Context, text: String, onDone: (Result<BrainReply>) -> Unit) {
        val app = context.applicationContext
        val config = JarvisSettings.brain.value
        val past = history.list()
        worker.execute {
            val result = runCatching {
                val raw = post(app, model(config.model) + ":generateContent", BrainProtocol.chatRequest(text, past, config), 30_000)
                BrainProtocol.parseChat(raw, config)
            }
            result.onSuccess { reply -> history.add(false, text); history.add(true, reply.speech) }
            main.post { onDone(result) }
        }
    }

    /** Teste da chave guardada: uma pergunta curta. */
    fun test(context: Context, onDone: (String) -> Unit) {
        chat(context, "Responda apenas: sistema pronto.") { r ->
            onDone(r.fold({ "✓ O Gemini respondeu: ${it.speech}" }, { "✕ " + ((it as? BrainError)?.speech ?: "Falha no teste.") }))
        }
    }

    /** Voz do Gemini: devolve PCM 16 bits mono, ou erro. Roda em segundo plano. */
    fun speech(context: Context, text: String, voice: String, onDone: (Result<BrainProtocol.Audio>) -> Unit) {
        val app = context.applicationContext
        val config = JarvisSettings.brain.value
        worker.execute {
            val result = runCatching {
                val raw = post(app, model(config.ttsModel) + ":generateContent", BrainProtocol.ttsRequest(text, voice), 45_000)
                BrainProtocol.parseTts(raw) ?: throw BrainError("sem_audio", "A voz do Gemini não devolveu áudio.")
            }
            main.post { onDone(result) }
        }
    }
}
