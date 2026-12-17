package br.com.jarvis.assistant

import android.Manifest
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.TestSupport.waitUntil
import org.junit.After
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Voz: o emulador de CI não tem microfone real. Aqui se verifica que o JARVIS informa com
 * honestidade se o reconhecimento e a voz pt-BR existem, e que o microfone não fica aberto.
 */
@RunWith(AndroidJUnit4::class)
class VoiceTest {
    @get:Rule
    val perms = ShellGrantRule(Manifest.permission.RECORD_AUDIO)

    @After
    fun tearDown() {
        TestSupport.onMain { JarvisVoice.cancelListening() }
        TestSupport.endSession()
    }

    @Test
    fun reconhecimentoUsaPtBrEEsperaFraseCompleta() {
        val intent = JarvisVoice.recognizerIntent()
        assertTrue(intent.getBooleanExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertTrue(intent.getLongExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 0L) >= 1_000L)
        assertTrue(intent.getLongExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 0L) >= 2_000L)
        assertTrue(intent.getStringExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE) == "pt-BR")
    }

    @Test
    fun vozBloqueadaSemSessao() {
        TestSupport.endSession()
        TestSupport.onMain { JarvisVoice.listen(context) { } }
        assertTrue(JarvisVoice.message.value.contains("Inicie uma sessão"))
        assertNotEquals(JarvisVoice.State.LISTENING, JarvisVoice.state.value)
    }

    @Test
    fun vozInformaDisponibilidadeRealEFechaMicrofone() {
        TestSupport.startSession()
        val available = TestSupport.onMain { JarvisVoice.isAvailable(context) }
        TestSupport.onMain { JarvisVoice.listen(context) { } }
        Log.i(TestSupport.TAG, "Reconhecimento disponível=$available estado=${JarvisVoice.state.value} msg=${JarvisVoice.message.value}")
        if (!available) {
            assertTrue(JarvisVoice.state.value == JarvisVoice.State.UNAVAILABLE)
        } else {
            assertTrue(waitUntil(5_000) { JarvisVoice.state.value != JarvisVoice.State.IDLE })
        }
        TestSupport.onMain { JarvisVoice.cancelListening() }
        assertTrue(waitUntil(5_000) { JarvisVoice.state.value != JarvisVoice.State.LISTENING })
        // Pausar a sessão também fecha o microfone.
        TestSupport.onMain { JarvisVoice.listen(context) { } }
        JarvisSession.pause()
        assertTrue(waitUntil(5_000) { JarvisVoice.state.value != JarvisVoice.State.LISTENING })
    }

    @Test
    fun respostaFaladaInformaSeExisteVozPtBr() {
        TestSupport.onMain { JarvisSpeaker.init(context) }
        assertTrue(waitUntil(20_000) { !JarvisSpeaker.status.value.startsWith("Iniciando") })
        Log.i(TestSupport.TAG, "TTS pronto=${JarvisSpeaker.ready.value} status=${JarvisSpeaker.status.value}")
        assertTrue(JarvisSpeaker.status.value.isNotBlank())
        if (JarvisSpeaker.ready.value) TestSupport.onMain { JarvisSpeaker.speak(context, "Teste do JARVIS em português.") }
    }
}
