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
import android.speech.tts.UtteranceProgressListener
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
        JarvisListener.yieldMic()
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

/**
 * Respostas faladas em português do Brasil.
 * - "sistema" usa a voz pt-BR instalada no Android (pode escolher qual).
 * - "gemini:<Voz>" usa uma voz masculina do Gemini; sem chave ou sem internet volta para a do sistema.
 * Nenhuma das vozes imita ou clona a voz de uma pessoa real.
 */
object JarvisSpeaker {
    val status = mutableStateOf("Voz de resposta ainda não iniciada.")
    val ready = mutableStateOf(false)
    val speaking = mutableStateOf(false)
    private var tts: TextToSpeech? = null
    private var pending: String? = null
    private var track: AudioTrack? = null
    private var endedAt = 0L
    private var generation = 0
    private val main = Handler(Looper.getMainLooper())

    /** Ainda falando, ou acabou de falar (o microfone espera um pouco para não ouvir o eco). */
    fun busy(): Boolean = speaking.value || SystemClock.elapsedRealtime() - endedAt < 700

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
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { main.post { speaking.value = true } }
                    override fun onDone(utteranceId: String?) { main.post { finished() } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { main.post { finished() } }
                })
                applySystemVoice()
                pending?.let { speakSystem(it) }
                pending = null
            }
        }
    }

    /** Vozes pt-BR do aparelho (nomes técnicos do Android). */
    fun systemVoices(): List<String> = runCatching {
        tts?.voices.orEmpty()
            .filter { it.locale.language == "pt" && (it.locale.country.equals("BR", true)) && !it.isNetworkConnectionRequired }
            .map { it.name }.sorted()
    }.getOrDefault(emptyList())

    private fun applySystemVoice() {
        val engine = tts ?: return
        val wanted = JarvisSettings.voice.value.removePrefix("sistema:").takeIf { JarvisSettings.voice.value.startsWith("sistema:") }
        val voice = wanted?.let { name -> engine.voices?.firstOrNull { it.name == name } }
        if (voice != null) engine.voice = voice else engine.setLanguage(Locale.forLanguageTag("pt-BR"))
        engine.setSpeechRate(JarvisSettings.rate.floatValue)
        engine.setPitch(0.9f)
    }

    private fun finished() {
        speaking.value = false
        endedAt = SystemClock.elapsedRealtime()
    }

    fun speak(context: Context, text: String, force: Boolean = false) {
        if (text.isBlank()) return
        if (!force && !JarvisSettings.speakReplies.value) return
        stop()
        val choice = JarvisSettings.voice.value
        if (choice.startsWith("gemini:") && JarvisSettings.geminiConfigured.value) {
            val myTurn = ++generation
            speaking.value = true
            JarvisBrain.speech(context, text, choice.removePrefix("gemini:")) { result ->
                if (myTurn != generation) return@speech
                result.onSuccess { play(it.pcm, it.sampleRate) }
                    .onFailure { speaking.value = false; speakSystemOrInit(context, text) }
            }
            return
        }
        speakSystemOrInit(context, text)
    }

    private fun speakSystemOrInit(context: Context, text: String) {
        if (tts == null) { pending = text; init(context); return }
        speakSystem(text)
    }

    private fun speakSystem(text: String) {
        val engine = tts ?: return
        if (!ready.value) return
        applySystemVoice()
        speaking.value = true
        engine.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, null, "jarvis-${System.currentTimeMillis()}")
    }

    private fun play(pcm: ByteArray, sampleRate: Int) {
        runCatching {
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size)
                .build()
            t.write(pcm, 0, pcm.size)
            val rate = JarvisSettings.rate.floatValue
            runCatching { t.playbackParams = PlaybackParams().setSpeed(rate).setPitch(1.0f) }
            track = t
            speaking.value = true
            t.play()
            val millis = (pcm.size / 2L * 1000L / sampleRate / rate).toLong()
            val myTurn = generation
            main.postDelayed({ if (myTurn == generation) { releaseTrack(); finished() } }, millis + 150)
        }.onFailure { releaseTrack(); finished() }
    }

    private fun releaseTrack() {
        track?.let { runCatching { it.stop() }; runCatching { it.release() } }
        track = null
    }

    /** Para a fala atual (por exemplo, quando o usuário toca no microfone). */
    fun stop() {
        generation++
        releaseTrack()
        runCatching { tts?.stop() }
        if (speaking.value) finished()
    }

    fun shutdown() {
        stop()
        tts?.let { try { it.stop(); it.shutdown() } catch (_: Exception) {} }
        tts = null
        ready.value = false
        status.value = "Voz de resposta desligada."
    }
}
