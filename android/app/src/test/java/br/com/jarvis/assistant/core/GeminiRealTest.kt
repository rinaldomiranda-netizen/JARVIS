package br.com.jarvis.assistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Teste com o Gemini de verdade. Só roda se existir a variável GEMINI_TESTE_CHAVE
 * (no GitHub: segredo de mesmo nome, separado de JARVIS_RELEASE_SENHA). Sem ela, é pulado.
 * A chave nunca é impressa. O áudio da voz Charon fica salvo para ser ouvido como prova.
 */
class GeminiRealTest {
    private val key: String? = System.getenv("GEMINI_TESTE_CHAVE")?.trim()?.takeIf { it.length >= 20 }
    private val client = BrainClient(BrainClient.HTTP)
    private val config = BrainConfig()

    private fun log(text: String) = println("[GEMINI REAL] " + SecretScrub.clean(text, key))

    @Test fun conversaRealEmPortuguesComContexto() {
        assumeTrue("sem GEMINI_TESTE_CHAVE: teste real pulado", key != null)
        val h = ConversationHistory()
        val a = client.chat("Qual é a capital da França?", h, config, key, device = "teste automático")
        log("modelo ${config.model} respondeu em ${a.millis} ms (modo simples=${a.simpleMode}): ${a.reply.speech}")
        assertTrue(a.reply.speech.contains("Paris", ignoreCase = true))
        assertFalse("não pode cair no modo simples com o modelo padrão", a.simpleMode)
        client.chat("Para um teste, guarde a palavra jangada. Só confirme.", h, config, key)
        val c = client.chat("Qual palavra eu pedi para guardar?", h, config, key)
        log("memória: ${c.reply.speech}")
        assertTrue(c.reply.speech.contains("jangada", ignoreCase = true))
        val app = client.chat("abre o WhatsApp pra mim", ConversationHistory(), config, key)
        log("ação pedida: ${app.reply.action}")
        assertTrue(app.reply.action?.action == MobileAction.ABRIR_APP)
    }

    @Test fun vozRealCharon() {
        assumeTrue("sem GEMINI_TESTE_CHAVE: teste real pulado", key != null)
        val audio = client.speech("Boa noite, senhor. Todos os sistemas estão funcionando.", GeminiVoices.DEFAULT, config, key)
        val seconds = audio.pcm.size / 2.0 / audio.sampleRate
        log("voz ${GeminiVoices.DEFAULT} (${config.ttsModel}): ${"%.1f".format(seconds)} s a ${audio.sampleRate} Hz")
        assertTrue("áudio curto demais", seconds > 1.0)
        val out = File(System.getProperty("user.dir"), "build/voz-teste/charon.wav")
        out.parentFile?.mkdirs()
        out.writeBytes(wavOf(audio))
        log("áudio salvo em ${out.path}")
    }

    private fun wavOf(a: BrainProtocol.Audio): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        fun i32(v: Int) { for (s in 0..3) o.write((v shr (8 * s)) and 0xff) }
        fun i16(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
        o.write("RIFF".toByteArray()); i32(36 + a.pcm.size); o.write("WAVE".toByteArray())
        o.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(a.sampleRate); i32(a.sampleRate * 2); i16(2); i16(16)
        o.write("data".toByteArray()); i32(a.pcm.size); o.write(a.pcm)
        return o.toByteArray()
    }
}
