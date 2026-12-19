package br.com.jarvis.assistant

import android.content.Context
import br.com.jarvis.assistant.core.MemoryBook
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
    val wake = WakeGate()

    private fun add(kind: Kind, text: String) {
        lines.add(Line(kind, text))
        while (lines.size > 18) lines.removeAt(0)
    }

    private fun title() = JarvisSettings.brain.value.title.ifBlank { "senhor" }

    private fun say(context: Context, text: String, spoken: Boolean) {
        add(Kind.JARVIS, text)
        if (spoken) JarvisSpeaker.speak(context, text)
        wake.follow()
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
        val app = context.applicationContext
        add(Kind.USER, text)

        pending.value?.let { p ->
            when (confirmationAnswer(text)) {
                true -> { pending.value = null; run(app, p.action, spoken); return }
                false -> { pending.value = null; say(app, "Cancelado, ${title()}.", spoken); result.value = "✕ Ação cancelada."; return }
                null -> if (spoken) { say(app, "Diga sim ou não, ${title()}.", true); return } else pending.value = null
            }
        }

        // Confirmação pedida pelo computador ("sim"/"não").
        if (PcBridge.confirmar.value != null) {
            confirmationAnswer(text)?.let { sim ->
                PcBridge.confirmarPendente(app, sim) { r -> say(app, r, spoken) }
                return
            }
        }
        // "Jarvis, no computador abre o RMD Móveis" → ordem para o JARVIS do computador.
        val paraCasa = br.com.jarvis.assistant.core.Ponte.falaDeCasa(text) && PcBridge.conectado(app)
        (if (paraCasa) text else br.com.jarvis.assistant.core.Ponte.ordemParaComputador(text))?.let { ordem ->
            if (!PcBridge.conectado(app)) {
                say(app, "Ainda não estou conectado ao computador, ${title()}. Abra o menu Computador e leia o QR Code.", spoken)
                return
            }
            thinking.value = true
            result.value = if (paraCasa) "… Falando com a casa" else "… Falando com o computador"
            PcBridge.ordem(app, ordem) { r ->
                thinking.value = false
                r.onSuccess { fala -> result.value = (if (paraCasa) "✓ Casa: " else "✓ Computador: ") + fala; say(app, fala, spoken); if (paraCasa) PcBridge.atualizarCasa(app) }
                    .onFailure { e -> result.value = "✕ Computador: ${e.message}"; add(Kind.WARNING, e.message ?: "Falhou."); if (spoken) JarvisSpeaker.speak(app, e.message ?: "Falhou.") }
            }
            return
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
                reply.remember?.let { if (!MemoryBook.looksSecret(it)) add(Kind.ACTION_OK, "Memória: guardei “$it”.") }
                reply.schedule?.let { pedido ->
                    val (ok, frase) = AgendaAndroid.agendar(app, pedido)
                    add(if (ok) Kind.ACTION_OK else Kind.WARNING, if (ok) "Agenda: $frase." else frase)
                    if (!ok) { say(app, "$frase ${title()}, pode repetir o dia e a hora?", spoken); return@onSuccess }
                    if (reply.action == null) { say(app, reply.speech, spoken); return@onSuccess }
                }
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
    enum class State(val label: String) { OFF("DESLIGADA"), LISTENING("OUVINDO"), PAUSED("PAUSADA"), UNAVAILABLE("INDISPONÍVEL") }

    val state = mutableStateOf(State.OFF)
    val heard = mutableStateOf("")
    /** Nível do microfone (0 a 1), para a onda e o reator do painel do tablet. */
    val level = mutableStateOf(0f)
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var appContext: Context? = null
    private var running = false
    private var errors = 0
    private var forceAttentive = false

    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (!JarvisVoice.hasMicPermission(app)) { state.value = State.OFF; heard.value = "Autorize o microfone em Ajustes para eu ouvir “Jarvis”."; return }
        if (!JarvisVoice.isAvailable(app)) { state.value = State.UNAVAILABLE; heard.value = "Este aparelho não tem serviço de reconhecimento de voz."; return }
        if (running) return
        MicSilencer.recover(app)
        running = true
        errors = 0
        schedule(200)
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        release()
        appContext?.let { MicSilencer.restore(it) }
        state.value = State.OFF
    }

    /** Toque no microfone: a próxima frase vale mesmo sem dizer "Jarvis". */
    fun listenNow(context: Context) {
        JarvisSpeaker.stop()
        forceAttentive = true
        JarvisAssistant.wake.follow()
        if (!running) start(context) else { release(); schedule(50) }
    }

    /** Libera o microfone para o botão "Falar comando"; a escuta volta sozinha depois. */
    fun yieldMic() {
        release()
        appContext?.let { MicSilencer.restore(it) }
        if (running) schedule(600)
    }

    private fun schedule(delayMs: Long) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ listenOnce() }, delayMs)
    }

    private fun release() {
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }

    private fun listenOnce() {
        val app = appContext ?: return
        if (!running) return
        // Não abre o microfone enquanto o JARVIS fala, nem disputa com o botão "Falar comando".
        if (JarvisSpeaker.busy() || JarvisVoice.state.value == JarvisVoice.State.LISTENING || JarvisVoice.state.value == JarvisVoice.State.PROCESSING) {
            state.value = State.PAUSED
            MicSilencer.restore(app)
            schedule(400)
            return
        }
        release()
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(app) }.getOrNull() ?: run { state.value = State.UNAVAILABLE; return }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (recognizer !== sr) return
                state.value = State.LISTENING
                MicSilencer.mute(app)
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) { level.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            // Fala terminou: o bipe de fechamento vem a seguir, então abafa de novo.
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard.value = it }
            }
            override fun onError(error: Int) {
                if (recognizer !== sr) return
                release()
                // O bipe de fechamento toca agora; o som volta logo depois, se a escuta não reabrir antes.
                MicSilencer.restoreLater(app, 1_200)
                if (!running) return
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> schedule(1_000)
                    SpeechRecognizer.ERROR_CLIENT -> schedule(1_200)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { errors++; schedule((1_500L * errors).coerceAtMost(8_000)) }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { stop(); heard.value = "Autorize o microfone em Ajustes para eu ouvir “Jarvis”." }
                    else -> {
                        errors++
                        heard.value = "Escuta: " + JarvisVoice.errorMessage(error)
                        schedule((1_000L * errors).coerceAtMost(10_000))
                    }
                }
            }
            override fun onResults(results: Bundle?) {
                if (recognizer !== sr) return
                release()
                // Devolve o som antes de o JARVIS responder falando.
                MicSilencer.restoreLater(app, 1_200)
                errors = 0
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
                if (list.isNotEmpty()) {
                    heard.value = list.first()
                    if (forceAttentive) JarvisAssistant.wake.follow()
                    forceAttentive = false
                    JarvisAssistant.heard(app, list)
                }
                if (running) schedule(900)
            }
        })
        val intent = JarvisVoice.recognizerIntent().apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            removeExtra(android.speech.RecognizerIntent.EXTRA_PROMPT)
        }
        try {
            MicSilencer.mute(app)
            sr.startListening(intent)
        } catch (e: Exception) {
            release()
            MicSilencer.restore(app)
            errors++
            schedule((1_000L * errors).coerceAtMost(10_000))
        }
    }
}
