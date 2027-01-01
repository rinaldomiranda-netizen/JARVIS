package br.com.jarvis.assistant.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Voz reserva: vozes masculinas naturais do Azure, usadas quando acaba o limite dos modelos de voz do Gemini. */
object VozAzure {
    const val PADRAO = "pt-BR-AntonioNeural"
    const val REGIAO_PADRAO = "brazilsouth"
    val VOZES = listOf("pt-BR-AntonioNeural", "pt-BR-DonatoNeural", "pt-BR-FabioNeural", "pt-BR-HumbertoNeural",
        "pt-BR-JulioNeural", "pt-BR-NicolauNeural", "pt-BR-ValerioNeural")
    private val REGIAO = Regex("[a-z0-9]{3,30}")

    fun nome(voz: String) = voz.removePrefix("pt-BR-").removeSuffix("Neural")
    fun limparRegiao(r: String) = r.lowercase(java.util.Locale.ROOT).replace(Regex("[\\s\\-]"), "")
    fun regiaoValida(r: String) = REGIAO.matches(r)

    fun ssml(texto: String, voz: String): String {
        val t = texto.take(1200).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"pt-BR\"><voice name=\"$voz\">" +
            "<prosody pitch=\"-8%\" rate=\"-3%\">$t</prosody></voice></speak>"
    }

    /** Ida e volta com o Azure. Devolve o código HTTP e os bytes. */
    fun interface Transporte { @Throws(IOException::class) fun post(url: String, corpo: String, chave: String): Pair<Int, ByteArray> }

    fun falar(texto: String, voz: String, regiao: String, chave: String?, t: Transporte = HTTP): BrainProtocol.Audio {
        if (chave.isNullOrBlank()) throw BrainError("sem_chave_azure", "Falta a chave da voz reserva do Azure.")
        if (voz !in VOZES || !regiaoValida(regiao)) throw BrainError("azure_ajuste", "Confira a região e a voz do Azure.")
        val (codigo, bytes) = try {
            t.post("https://$regiao.tts.speech.microsoft.com/cognitiveservices/v1", ssml(texto, voz), chave)
        } catch (e: IOException) {
            throw BrainError("sem_internet", "Não consegui chegar ao Azure. Confira a região e a internet.", "Azure: ${e.javaClass.simpleName}")
        }
        if (codigo !in 200..299) throw BrainError("azure_recusou", when (codigo) {
            401, 403 -> "O Azure recusou a chave. Confira a chave e a região."
            429 -> "O limite gratuito da voz do Azure acabou por agora."
            else -> "O Azure não respondeu direito."
        }, "Azure HTTP $codigo")
        return BrainProtocol.wavToPcm(bytes) ?: throw BrainError("sem_audio", "O Azure não devolveu áudio.")
    }

    val HTTP = Transporte { url, corpo, chave ->
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 8_000; c.readTimeout = 20_000; c.doOutput = true
            c.setRequestProperty("Ocp-Apim-Subscription-Key", chave)
            c.setRequestProperty("Content-Type", "application/ssml+xml")
            c.setRequestProperty("X-Microsoft-OutputFormat", "riff-24khz-16bit-mono-pcm")
            c.setRequestProperty("User-Agent", "JARVIS-RMD")
            c.outputStream.use { it.write(corpo.toByteArray(Charsets.UTF_8)) }
            val codigo = c.responseCode
            codigo to ((if (codigo in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0))
        } finally { c.disconnect() }
    }
}
