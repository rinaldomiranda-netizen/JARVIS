package br.com.jarvis.assistant.core

import java.io.File
import java.security.MessageDigest
import java.text.Normalizer

/**
 * Falas curtas já gravadas: tocam sem gastar a cota da voz. Primeiro o pacote que vem no aplicativo,
 * depois o que já foi dito neste aparelho. Resposta de conversa só é guardada na segunda vez que aparece,
 * e o texto nunca é anotado, só o código dele. A conta do nome é a mesma do computador (voz.py).
 */
class VozGuardada(private val pasta: File, private val maximo: Int = 300, private val pacote: (String) -> ByteArray? = { null }) {

    fun ler(texto: String, voz: String): BrainProtocol.Audio? {
        val nome = codigo(texto, voz) + ".wav"
        runCatching { pacote(nome) }.getOrNull()?.let { b -> BrainProtocol.wavToPcm(b)?.let { return it } }
        val f = File(pasta, nome)
        if (!f.isFile) return null
        return runCatching { BrainProtocol.wavToPcm(f.readBytes()) }.getOrNull()?.also { f.setLastModified(System.currentTimeMillis()) }
    }

    @Synchronized fun guardar(texto: String, voz: String, audio: BrainProtocol.Audio, fixa: Boolean): Boolean = runCatching {
        if (texto.length > ATE_LETRAS || audio.pcm.isEmpty()) return false
        pasta.mkdirs()
        val nome = codigo(texto, voz)
        if (!fixa && !jaVista(nome)) return false
        val tmp = File(pasta, "$nome.tmp")
        tmp.writeBytes(wav(audio))
        if (!tmp.renameTo(File(pasta, "$nome.wav"))) { tmp.delete(); return false }
        val todos = pasta.listFiles { f -> f.name.endsWith(".wav") }.orEmpty().sortedBy { it.lastModified() }
        todos.take((todos.size - maximo).coerceAtLeast(0)).forEach { it.delete() }
        true
    }.getOrDefault(false)

    private fun jaVista(nome: String): Boolean {
        val lista = File(pasta, "vistas.txt")
        val vistas = if (lista.isFile) lista.readLines().filter { it.isNotBlank() } else emptyList()
        if (nome in vistas) return true
        lista.writeText((vistas + nome).takeLast(500).joinToString("\n"))
        return false
    }

    companion object {
        const val ATE_LETRAS = 160

        fun codigo(texto: String, voz: String): String {
            val t = Normalizer.normalize(texto, Normalizer.Form.NFC).replace(Regex("\\s+"), " ").trim().lowercase(java.util.Locale.ROOT)
            return MessageDigest.getInstance("SHA-256").digest("$voz|$t".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
        }

        /** PCM 16 bits mono com cabeçalho WAV. */
        fun wav(a: BrainProtocol.Audio): ByteArray {
            val b = java.nio.ByteBuffer.allocate(44 + a.pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + a.pcm.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            b.putInt(a.sampleRate).putInt(a.sampleRate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(a.pcm.size).put(a.pcm)
            return b.array()
        }
    }
}
