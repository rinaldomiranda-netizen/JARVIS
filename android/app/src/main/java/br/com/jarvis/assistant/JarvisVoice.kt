package br.com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Reconhecimento de fala em pt-BR pelo serviço de voz instalado no Android.
 * O microfone só é aberto quando o usuário toca em "Falar" e fecha ao fim de cada frase.
 */
object JarvisVoice {
    enum class State(val label: String) { IDLE("PRONTO"), LISTENING("OUVINDO"), PROCESSING("PROCESSANDO"), ERROR("ERRO"), UNAVAILABLE("INDISPONÍVEL") }

    val state = mutableStateOf(State.IDLE)
    val message = mutableStateOf("Comandos de voz ainda não iniciados.")
    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(context: Context): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun recognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Diga um comando para o JARVIS")
    }

    /** Ouve uma frase. [onResult] recebe as alternativas reconhecidas, da mais provável para a menos. */
    fun listen(context: Context, onState: () -> Unit = {}, onResult: (List<String>) -> Unit) {
        val app = context.applicationContext
        if (!JarvisSession.isActive) {
            setState(State.IDLE, JarvisSession.blockedReason(), onState)
            return
        }
        if (!hasMicPermission(app)) {
            setState(State.ERROR, "Permissão de microfone não concedida. Autorize o microfone no JARVIS.", onState)
            JarvisSession.record("Voz bloqueada: microfone sem permissão", false)
            return
        }
        if (!isAvailable(app)) {
            setState(State.UNAVAILABLE, "Nenhum serviço de reconhecimento de voz está instalado neste aparelho.", onState)
            JarvisSession.record("Voz indisponível: o Android não informou serviço de reconhecimento", false)
            return
        }
        cancelListening()
        val sr = SpeechRecognizer.createSpeechRecognizer(app)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = setState(State.LISTENING, "Ouvindo… fale o comando.", onState)
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = setState(State.PROCESSING, "Processando o que você disse…", onState)
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onError(error: Int) {
                setState(State.ERROR, errorMessage(error), onState)
                JarvisSession.record("Voz: ${errorMessage(error)}", false)
                release()
            }
            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                release()
                if (list.isEmpty()) {
                    setState(State.ERROR, "Não entendi o comando. Tente novamente.", onState)
                } else {
                    setState(State.IDLE, "Você disse: ${list.first()}", onState)
                    onResult(list)
                }
            }
        })
        try {
            sr.startListening(recognizerIntent())
            setState(State.LISTENING, "Abrindo o microfone…", onState)
        } catch (e: Exception) {
            setState(State.ERROR, "Falha ao abrir o reconhecimento de voz: ${e.message ?: e.javaClass.simpleName}", onState)
            release()
        }
    }

    fun cancelListening() {
        recognizer?.let {
            try { it.cancel() } catch (_: Exception) {}
        }
        release()
        if (state.value == State.LISTENING || state.value == State.PROCESSING) state.value = State.IDLE
    }

    private fun release() {
        recognizer?.let { try { it.destroy() } catch (_: Exception) {} }
        recognizer = null
    }

    private fun setState(newState: State, text: String, onState: () -> Unit) {
        state.value = newState
        message.value = text
        onState()
        JarvisAccessibilityService.instance?.refreshOverlay()
    }

    fun errorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "erro de áudio no microfone"
        SpeechRecognizer.ERROR_CLIENT -> "o reconhecimento foi interrompido"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permissão de microfone insuficiente"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "sem conexão com o serviço de voz"
        SpeechRecognizer.ERROR_NO_MATCH -> "não reconheci nenhuma frase"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "o reconhecimento de voz está ocupado"
        SpeechRecognizer.ERROR_SERVER -> "o serviço de voz retornou erro"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "não ouvi nenhuma fala"
        10 -> "muitas solicitações ao serviço de voz"
        11 -> "o serviço de voz foi desconectado"
        12, 13 -> "português do Brasil não está disponível no serviço de voz"
        else -> "erro de reconhecimento ($code)"
    }
}

/** Respostas faladas (TTS) em pt-BR usando o mecanismo de voz instalado no aparelho. */
object JarvisSpeaker {
    val status = mutableStateOf("Voz de resposta ainda não iniciada.")
    val ready = mutableStateOf(false)
    private var tts: TextToSpeech? = null
    private var pending: String? = null

    fun init(context: Context) {
        if (tts != null) return
        val app = context.applicationContext
        status.value = "Iniciando voz de resposta…"
        tts = TextToSpeech(app) { code ->
            if (code != TextToSpeech.SUCCESS) {
                ready.value = false
                status.value = "Nenhum mecanismo de voz (TTS) disponível neste aparelho."
                return@TextToSpeech
            }
            val engine = tts ?: return@TextToSpeech
            val result = engine.setLanguage(Locale.forLanguageTag("pt-BR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                ready.value = false
                status.value = "O mecanismo de voz não tem português do Brasil instalado. Instale os dados de voz pt-BR nas configurações."
            } else {
                ready.value = true
                status.value = "Voz de resposta em português pronta."
                pending?.let { engine.speak(it, TextToSpeech.QUEUE_FLUSH, null, "jarvis-pending") }
                pending = null
            }
        }
    }

    fun speak(context: Context, text: String) {
        if (text.isBlank()) return
        val engine = tts
        if (engine == null) {
            pending = text
            init(context)
            return
        }
        if (ready.value) engine.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, null, "jarvis-${System.currentTimeMillis()}")
    }

    fun shutdown() {
        tts?.let { try { it.stop(); it.shutdown() } catch (_: Exception) {} }
        tts = null
        ready.value = false
        status.value = "Voz de resposta desligada."
    }
}
