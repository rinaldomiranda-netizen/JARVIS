package br.com.jarvis.assistant

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.BrainAction
import br.com.jarvis.assistant.core.BrainError
import br.com.jarvis.assistant.core.IntentRouter
import br.com.jarvis.assistant.core.WakeGate
import br.com.jarvis.assistant.core.confirmationAnswer

/**
 * O "maestro" da conversa: decide se o que foi dito é um comando fixo, uma conversa para o
 * Gemini, ou a resposta a uma confirmação. Ações sensíveis sempre esperam um "sim".
 */
object JarvisAssistant {
    enum class Kind { USER, JARVIS, ACTION_OK, ACTION_FAIL, WARNING }
    data class Line(val kind: Kind, val text: String)
    data class Pending(val action: BrainAction, val question: String)

    val lines = mutableStateListOf<Line>()
    val thinking = mutableStateOf(false)
    val pending = mutableStateOf<Pending?>(null)
    /** Último resultado, mostrado no topo de todas as telas (✓ deu certo, ✕ não deu). */
    val result = mutableStateOf("Nenhum comando executado ainda.")
    val wake = WakeGate(attentiveMs = 8_000, followMs = 8_000)

    private fun add(kind: Kind, text: String) {
        lines.add(Line(kind, text))
        while (lines.size > 18) lines.removeAt(0)
    }

    private fun title() = JarvisSettings.brain.value.title.ifBlank { "senhor" }

    private fun say(context: Context, text: String, spoken: Boolean) {
        add(Kind.JARVIS, text)
        if (spoken) JarvisSpeaker.speak(context, text)
        wake.follow()
        JarvisListener.resumeAfterResponse()
    }

    /** Frases do microfone contínuo: só valem com a palavra "Jarvis" (se ligada nos Ajustes). */
    fun heard(context: Context, alternatives: List<String>) {
        val first = alternatives.firstOrNull()?.trim().orEmpty()
        if (first.isEmpty()) return
        if (pending.value != null) { handle(context, first, spoken = true); return }
        val withWake = alternatives.firstOrNull { WakeGate.containsWake(it) } ?: first
        when (val d = wake.hear(withWake, JarvisSettings.wakeWord.value)) {
            is WakeGate.Decision.Run -> handle(context, d.text, spoken = true)
            WakeGate.Decision.Attend -> say(context, "Pois não, ${title()}?", spoken = true)
            WakeGate.Decision.Ignore -> JarvisListener.heard.value = "Ignorado (sem “Jarvis”): $first"
        }
    }

    /** Comando falado ou digitado. */
    fun handle(context: Context, raw: String, spoken: Boolean) {
        val text = raw.trim()
        if (text.isEmpty()) return
        JarvisListener.pauseForProcessing()
        val app = context.applicationContext
        add(Kind.USER, text)

        pending.value?.let { p ->
            when (confirmationAnswer(text)) {
                true -> { pending.value = null; run(app, p.action, spoken); return }
                false -> { pending.value = null; say(app, "Cancelado, ${title()}.", spoken); result.value = "✕ Ação cancelada."; return }
                null -> if (spoken) { say(app, "Diga sim ou não, ${title()}.", true); return } else pending.value = null
            }
        }

        val parsed = VoiceCommandParser.parse(text)
        val route = IntentRouter.route(
            isCommand = parsed.command != VoiceCommand.UNKNOWN,
            strict = parsed.strict,
            aiReady = JarvisSettings.geminiConfigured.value
        )
        when (route) {
            IntentRouter.Route.COMMAND -> {
                CommandExecutor(app).execute(parsed, speak = spoken, spokenText = text) { r ->
                    add(if (r.success) Kind.ACTION_OK else Kind.ACTION_FAIL, r.message)
                    result.value = (if (r.success) "✓ " else "✕ ") + r.message
                    wake.follow()
                    JarvisListener.resumeAfterResponse()
                }
                return
            }
            IntentRouter.Route.BRAIN_UNAVAILABLE -> {
                // Pergunta comum sem a inteligência: diz claramente o motivo, não "comando desconhecido".
                val speech = IntentRouter.unavailableSpeech(title(), "falta a chave do Gemini na área Desenvolvedor RMD.")
                JarvisDiagnostics.chatFail("sem_chave", "pergunta livre recebida, mas não há chave do Gemini no cofre")
                result.value = "✕ Inteligência indisponível: falta a chave do Gemini."
                add(Kind.WARNING, speech)
                if (spoken) JarvisSpeaker.speak(app, speech)
                wake.follow()
                JarvisListener.resumeAfterResponse()
                return
            }
            IntentRouter.Route.BRAIN -> Unit
        }

        thinking.value = true
        result.value = "… Pensando"
        JarvisBrain.chat(app, text) { outcome ->
            thinking.value = false
            outcome.onSuccess { reply ->
                result.value = "✓ " + reply.speech
                val action = reply.action
                if (action == null) {
                    say(app, reply.speech, spoken)
                } else if (reply.confirm) {
                    val question = "${reply.speech} Posso ${action.action.label.lowercase()}${action.argument?.let { ": \"$it\"" } ?: ""}? Diga sim ou não."
                    pending.value = Pending(action, question)
                    say(app, question, spoken)
                } else {
                    say(app, reply.speech, spoken)
                    run(app, action, spoken = false)
                }
            }.onFailure { e ->
                val speech = (e as? BrainError)?.speech ?: "Não consegui falar com o Gemini agora, ${title()}."
                result.value = "✕ $speech"
                add(Kind.WARNING, speech)
                // Recuperação: se a frase também era um comando fixo, faz o comando mesmo sem a IA.
                if (parsed.command != VoiceCommand.UNKNOWN) {
                    CommandExecutor(app).execute(parsed, speak = spoken, spokenText = text) { r ->
                        add(if (r.success) Kind.ACTION_OK else Kind.ACTION_FAIL, r.message)
                        result.value = (if (r.success) "✓ " else "✕ ") + r.message
                    }
                } else if (spoken) JarvisSpeaker.speak(app, speech)
                wake.follow()
                JarvisListener.resumeAfterResponse()
            }
        }
    }

    /** Aviso visível quando a voz principal falha (chamado pelo [JarvisSpeaker]). */
    fun voiceWarning(text: String) = add(Kind.WARNING, text)

    fun confirmPending(context: Context, yes: Boolean) {
        val p = pending.value ?: return
        pending.value = null
        if (yes) run(context.applicationContext, p.action, spoken = false)
        else { add(Kind.JARVIS, "Cancelado, ${title()}."); result.value = "✕ Ação cancelada." }
    }

    private fun run(context: Context, action: BrainAction, spoken: Boolean) {
        val command = runCatching { VoiceCommand.valueOf(action.action.command) }.getOrNull() ?: return
        CommandExecutor(context).execute(ParsedCommand(command, action.argument), speak = spoken) { r ->
            add(if (r.success) Kind.ACTION_OK else Kind.ACTION_FAIL, (if (r.success) "Ação: " else "Não deu: ") + r.message)
            result.value = (if (r.success) "✓ " else "✕ ") + r.message
            JarvisListener.resumeAfterResponse()
        }
    }

    fun clear() {
        lines.clear()
        pending.value = null
        JarvisBrain.history.clear()
    }
}

/**
 * Escuta contínua enquanto a tela do JARVIS está aberta. Pausa sozinha enquanto o JARVIS fala,
 * para não ouvir a própria voz, e mostra na tela o que está entendendo.
 */
object JarvisListener {
    enum class State(val label: String) {
        OFF("DESLIGADA"),
        WAITING("AGUARDANDO JARVIS"),
        LISTENING("OUVINDO COMANDO"),
        PAUSED("PREPARANDO ESCUTA"),
        UNAVAILABLE("INDISPONÍVEL")
    }

    val state = mutableStateOf(State.OFF)
    val heard = mutableStateOf("")
    val detail = mutableStateOf("")

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var appContext: Context? = null
    private var running = false
    private var forceAttentive = false
    private var commandInProgress = false

    init {
        JarvisWakeWord.status = { message ->
            detail.value = message
            if (running && !commandInProgress && message == "Aguardando JARVIS") {
                state.value = State.WAITING
            } else if (running && message.startsWith("Falha na escuta local:")) {
                state.value = State.UNAVAILABLE
            }
        }
    }

    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (!JarvisVoice.hasMicPermission(app)) {
            state.value = State.OFF
            heard.value = "Autorize o microfone em Ajustes para eu ouvir Jarvis."
            return
        }
        if (!JarvisVoice.isAvailable(app)) {
            state.value = State.UNAVAILABLE
            heard.value = "Este aparelho não tem serviço de reconhecimento de voz para receber os comandos."
            return
        }
        if (running) return
        running = true
        commandInProgress = false
        errors = 0
        startWakeDetector()
    }

    private var errors = 0

    fun stop() {
        running = false
        commandInProgress = false
        main.removeCallbacksAndMessages(null)
        release()
        JarvisWakeWord.stop()
        state.value = State.OFF
        detail.value = "Escuta desligada."
    }

    /** O botão permite falar um comando sem dizer a palavra de ativação. */
    fun listenNow(context: Context) {
        JarvisSpeaker.stop()
        if (!running) {
            start(context)
            if (!running) return
        }
        forceAttentive = true
        JarvisAssistant.wake.follow()
        JarvisWakeWord.stop()
        main.post { listenCommand() }
    }

    /** O reconhecedor de comando manual precisa do microfone; pausa o detector local. */
    fun yieldMic() {
        JarvisWakeWord.stop()
        commandInProgress = true
        if (running) scheduleResume(500)
    }

    fun pauseForProcessing() {
        JarvisWakeWord.stop()
        commandInProgress = true
        if (running) scheduleResume(700)
    }

    fun resumeAfterResponse() {
        if (running) scheduleResume(900)
    }

    private fun startWakeDetector() {
        val app = appContext ?: return
        if (!running || JarvisSpeaker.busy() ||
            JarvisAssistant.thinking.value ||
            JarvisVoice.state.value == JarvisVoice.State.LISTENING ||
            JarvisVoice.state.value == JarvisVoice.State.PROCESSING) {
            state.value = State.PAUSED
            scheduleResume(500)
            return
        }
        commandInProgress = false
        state.value = State.PAUSED
        JarvisWakeWord.start(app) {
            if (!running) return@start
            commandInProgress = true
            forceAttentive = true
            JarvisAssistant.wake.follow()
            state.value = State.LISTENING
            listenCommand()
        }
    }

    private fun scheduleResume(delayMs: Long) {
        main.removeCallbacks(resumeRunnable)
        main.postDelayed(resumeRunnable, delayMs)
    }

    private val resumeRunnable = Runnable {
        if (!running) return@Runnable
        if (JarvisSpeaker.busy() || JarvisAssistant.thinking.value ||
            JarvisVoice.state.value == JarvisVoice.State.LISTENING ||
            JarvisVoice.state.value == JarvisVoice.State.PROCESSING ||
            recognizer != null) {
            state.value = State.PAUSED
            scheduleResume(500)
        } else {
            startWakeDetector()
        }
    }

    private fun release() {
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    /** Uma única sessão do reconhecedor Android, somente depois da palavra de ativação. */
    private fun listenCommand() {
        val app = appContext ?: return
        if (!running) return
        JarvisWakeWord.stop()
        release()
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(app) }.getOrNull()
        if (sr == null) {
            state.value = State.UNAVAILABLE
            heard.value = "Não consegui abrir o reconhecedor de comandos do Android."
            scheduleResume(1_500)
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (recognizer !== sr) return
                state.value = State.LISTENING
                detail.value = "Ouvindo comando em português."
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { state.value = State.PAUSED }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard.value = it }
            }
            override fun onError(error: Int) {
                if (recognizer !== sr) return
                release()
                commandInProgress = false
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    stop()
                    heard.value = "Autorize o microfone em Ajustes para eu ouvir Jarvis."
                } else {
                    detail.value = "Comando não reconhecido: ${JarvisVoice.errorMessage(error)}"
                    scheduleResume(900)
                }
            }
            override fun onResults(results: Bundle?) {
                if (recognizer !== sr) return
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty().filter { it.isNotBlank() }
                release()
                commandInProgress = false
                errors = 0
                if (list.isNotEmpty()) {
                    heard.value = list.first()
                    if (forceAttentive) JarvisAssistant.wake.follow()
                    forceAttentive = false
                    JarvisAssistant.heard(app, list)
                } else {
                    detail.value = "Não entendi. Diga Jarvis novamente."
                }
                scheduleResume(900)
            }
        })
        try {
            sr.startListening(JarvisVoice.recognizerIntent().apply {
                putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                removeExtra(android.speech.RecognizerIntent.EXTRA_PROMPT)
            })
        } catch (e: Exception) {
            release()
            commandInProgress = false
            detail.value = "Falha ao iniciar o comando: ${e.message ?: "erro do Android"}"
            scheduleResume(1_200)
        }
    }
}
