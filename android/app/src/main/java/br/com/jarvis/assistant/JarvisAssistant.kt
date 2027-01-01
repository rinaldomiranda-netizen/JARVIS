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
import br.com.jarvis.assistant.core.Autorizacao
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
    /** Pensando há pouco (no máximo 40 s, para o microfone nunca ficar preso se algo falhar). */
    private var pensandoDesde = 0L
    fun pensandoAgora(): Boolean {
        if (!thinking.value) { pensandoDesde = 0L; return false }
        if (pensandoDesde == 0L) pensandoDesde = System.currentTimeMillis()
        return System.currentTimeMillis() - pensandoDesde < 40_000
    }
    /** Emoção da última resposta (o holograma e a voz mostram). */
    val emocao = mutableStateOf("neutro")
    private var emocaoEm = 0L
    fun emocaoRecente(): String = if (System.currentTimeMillis() - emocaoEm < 25_000) emocao.value else "neutro"
    val pending = mutableStateOf<Pending?>(null)
    /** Último resultado, mostrado no topo de todas as telas (✓ deu certo, ✕ não deu). */
    val result = mutableStateOf("Nenhum comando executado ainda.")
    val wake = WakeGate()

    private fun add(kind: Kind, text: String) {
        lines.add(Line(kind, text))
        while (lines.size > 18) lines.removeAt(0)
    }

    /** Tratamento de quem falou por último (senhor, senhora ou o nome), decidido pelas Vozes da casa. */
    private var tratamentoAtual: String? = null
    private var visitanteAtual = false
    private var perguntasTratamento = 0

    private fun title() = tratamentoAtual ?: JarvisSettings.brain.value.title.ifBlank { "senhor" }

    /** Bloqueia o pedido se quem falou não tem permissão; fala o aviso e avisa o proprietário. */
    private fun bloqueia(app: Context, quem: VozesDaCasa.Quem, pedido: Autorizacao.Pedido, texto: String, spoken: Boolean): Boolean {
        if (Autorizacao.pode(quem.papel, pedido)) return false
        val frase = Autorizacao.recusa(title(), VozesDaCasa.nomeDono())
        add(Kind.WARNING, frase)
        result.value = "✕ Bloqueado: voz não autorizada (só as luzes estão liberadas)."
        if (spoken) JarvisSpeaker.speak(app, frase)
        VozesDaCasa.avisarDono(app, title(), texto)
        wake.follow()
        return true
    }

    private fun say(context: Context, text: String, spoken: Boolean, fixa: Boolean = true) {
        add(Kind.JARVIS, text)
        if (spoken) JarvisSpeaker.speak(context, text, fixa = fixa)
        wake.follow()
    }

    /** Frases do microfone contínuo: só valem com a palavra "Jarvis" (se ligada nos Ajustes). */
    /** Última fala do JARVIS: se o microfone pegar a própria voz dele, a frase é descartada. */
    @Volatile var ultimaFala: String = ""
    @Volatile var ultimaFalaEm = 0L

    fun eco(ouvido: String): Boolean {
        if (System.currentTimeMillis() - ultimaFalaEm > 40_000 || ultimaFala.isBlank()) return false
        fun palavras(t: String) = br.com.jarvis.assistant.core.TextNormalizer.normalize(t).split(' ').filter { it.length > 2 }
        val o = palavras(ouvido); if (o.size < 3) return false
        val f = palavras(ultimaFala).toSet()
        return o.count { it in f } >= (o.size * 0.7)
    }

    fun heard(context: Context, alternatives: List<String>) {
        val first = alternatives.firstOrNull()?.trim().orEmpty()
        if (first.isEmpty()) return
        if (eco(first)) { JarvisDiagnostics.evento("ouviu a própria voz (descartado): $first"); return }
        if (pending.value != null) { JarvisDiagnostics.evento("ouviu (confirmação): $first"); handle(context, first, spoken = true); return }
        val withWake = alternatives.firstOrNull { WakeGate.containsWake(it) } ?: first
        when (val d = wake.hear(withWake, JarvisSettings.wakeWord.value)) {
            is WakeGate.Decision.Run -> { JarvisDiagnostics.evento("ouviu e vai responder: $first"); handle(context, d.text, spoken = true) }
            WakeGate.Decision.Attend -> { JarvisDiagnostics.evento("ouviu só “Jarvis”: $first"); say(context, "Pois não, ${title()}?", spoken = true) }
            WakeGate.Decision.Ignore -> {
                JarvisDiagnostics.evento("ignorado, sem “Jarvis”: $first")
                JarvisListener.heard.value = "Ignorado (sem “Jarvis”): $first"
            }
        }
    }

    /** Comando falado ou digitado. */
    fun handle(context: Context, raw: String, spoken: Boolean) {
        var text = raw.trim()
        if (text.isEmpty()) return
        val app = context.applicationContext
        add(Kind.USER, text)

        // Quem está falando (Vozes da casa): define o tratamento e o que pode ser feito.
        val quem = VozesDaCasa.quem(app, spoken)
        tratamentoAtual = quem.tratamento
        visitanteAtual = quem is VozesDaCasa.Quem.Desconhecido
        if (VozesDaCasa.aguardandoTratamento != null) {
            if (quem is VozesDaCasa.Quem.Desconhecido) {
                val r = VozesDaCasa.responderTratamento(text)
                if (r == null && perguntasTratamento < 2) {
                    perguntasTratamento++
                    say(app, "Desculpe, não entendi. A pessoa que está falando é mulher ou homem?", spoken)
                    return
                }
                perguntasTratamento = 0
                val (trat, guardada) = r ?: ("senhor" to VozesDaCasa.aguardandoTratamento.orEmpty()).also { VozesDaCasa.esquecerPergunta() }
                tratamentoAtual = trat
                say(app, if (trat == "senhora") "Obrigado, senhora. Em que posso ajudar?" else "Certo, senhor. Em que posso ajudar?", spoken)
                if (guardada.isBlank() || r == null) return
                text = guardada
            } else VozesDaCasa.esquecerPergunta()
        } else if (quem is VozesDaCasa.Quem.Desconhecido && spoken && quem.genero == br.com.jarvis.assistant.core.VozDigital.Genero.FEMININA && !quem.confirmado) {
            // Voz feminina que não é de ninguém cadastrado: pergunta com gentileza antes de chamar de "senhora".
            perguntasTratamento = 0
            VozesDaCasa.guardarPergunta(text)
            say(app, Autorizacao.perguntaSenhora(), spoken)
            return
        }

        pending.value?.let { p ->
            when (confirmationAnswer(text)) {
                true -> {
                    if (bloqueia(app, quem, Autorizacao.Pedido.OUTRO, "confirmar: " + p.question, spoken)) { pending.value = null; return }
                    pending.value = null; run(app, p.action, spoken); return
                }
                false -> { pending.value = null; say(app, "Cancelado, ${title()}.", spoken); result.value = "✕ Ação cancelada."; return }
                null -> if (spoken) { say(app, "Diga sim ou não, ${title()}.", true); return } else pending.value = null
            }
        }

        // GPS aberto: "primeiro", "segundo", "encerrar rota", "quanto falta".
        if (NavegacaoGps.interceptar(app, text, spoken)) { wake.follow(); return }

        // Confirmação pedida pelo computador ("sim"/"não").
        if (PcBridge.confirmar.value != null) {
            confirmationAnswer(text)?.let { sim ->
                if (bloqueia(app, quem, Autorizacao.Pedido.OUTRO, "confirmar ação no computador", spoken)) return
                PcBridge.confirmarPendente(app, sim) { r -> say(app, r, spoken) }
                return
            }
        }
        // "Jarvis, no computador abre o RMD Móveis" → ordem para o JARVIS do computador.
        val paraCasa = br.com.jarvis.assistant.core.Ponte.falaDeCasa(text) && PcBridge.conectado(app)
        val parsed = VoiceCommandParser.parse(text)
        val ordemPc = if (paraCasa) null else br.com.jarvis.assistant.core.Ponte.ordemParaComputador(text)
        val tipo = Autorizacao.classificar(text, br.com.jarvis.assistant.core.Ponte.falaDeCasa(text), ordemPc != null,
            parsed.command != VoiceCommand.UNKNOWN && parsed.command != VoiceCommand.HELP && (parsed.strict || !JarvisSettings.geminiConfigured.value))
        if (bloqueia(app, quem, tipo, text, spoken)) return
        (if (paraCasa) text else ordemPc)?.let { ordem ->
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
        val visitante = quem is VozesDaCasa.Quem.Desconhecido
        val outraPessoa = quem is VozesDaCasa.Quem.Desconhecido ||
            (quem is VozesDaCasa.Quem.Conhecido && quem.papel != br.com.jarvis.assistant.core.Autorizacao.Papel.PROPRIETARIO)
        JarvisBrain.chat(app, text, tratamento = title(), visitante = visitante, outraPessoa = outraPessoa) { outcome ->
            // Pergunta antiga que ficou na fila: uma mais nova já está sendo respondida, então esta fica calada.
            if ((outcome.exceptionOrNull() as? BrainError)?.reason == "substituida") return@chat
            thinking.value = false
            outcome.onSuccess { reply ->
                emocao.value = reply.emocao; emocaoEm = System.currentTimeMillis()
                result.value = "✓ " + reply.speech
                reply.remember?.let { if (!MemoryBook.looksSecret(it)) add(Kind.ACTION_OK, "Memória: guardei “$it”.") }
                reply.schedule?.takeIf { !visitante }?.let { pedido ->
                    val (ok, frase) = AgendaAndroid.agendar(app, pedido)
                    add(if (ok) Kind.ACTION_OK else Kind.WARNING, if (ok) "Agenda: $frase." else frase)
                    if (!ok) { say(app, "$frase ${title()}, pode repetir o dia e a hora?", spoken); return@onSuccess }
                    if (reply.action == null) { say(app, reply.speech, spoken, fixa = false); return@onSuccess }
                }
                val action = reply.action
                if (action != null && visitante) {
                    // Voz não autorizada: conversa sim, ações no aparelho não.
                    say(app, reply.speech, spoken, fixa = false)
                    bloqueia(app, quem, Autorizacao.Pedido.OUTRO, text, spoken)
                } else if (action == null) {
                    say(app, reply.speech, spoken, fixa = false)
                } else if (reply.confirm) {
                    val question = "${reply.speech} Posso ${action.action.label.lowercase()}${action.argument?.let { ": \"$it\"" } ?: ""}? Diga sim ou não."
                    pending.value = Pending(action, question)
                    say(app, question, spoken, fixa = false)
                } else {
                    say(app, reply.speech, spoken, fixa = false)
                    run(app, action, spoken = false)
                }
            }.onFailure { e ->
                val speech = (e as? BrainError)?.speech ?: "Não consegui falar com o Gemini agora, ${title()}."
                result.value = "✕ $speech"
                add(Kind.WARNING, speech)
                // Recuperação: se a frase também era um comando fixo, faz o comando mesmo sem a IA.
                if (parsed.command != VoiceCommand.UNKNOWN && !visitante) {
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
        forcarAgora = true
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

    private var captura: VozesDaCasa.Captura? = null
    /** Toque no microfone: ouve mesmo se o JARVIS ainda estiver pensando na pergunta anterior. */
    private var forcarAgora = false

    /**
     * O JARVIS vai falar: fecha o microfone na hora. Antes, a escuta que tinha aberto enquanto ele pensava
     * continuava aberta e ouvia a própria resposta — virava uma "pergunta nova" que cortava a fala e
     * tomava o lugar da pergunta de verdade (por isso ele ouvia e não respondia).
     */
    fun pausarParaFalar() {
        if (!running) return
        captura?.cancelar(); captura = null
        if (recognizer != null) {
            JarvisDiagnostics.evento("microfone fechado para o JARVIS falar")
            release()
        }
        appContext?.let { MicSilencer.restore(it) }
        state.value = State.PAUSED
        schedule(400)
    }

    private fun release() {
        captura?.cancelar(); captura = null
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }

    private fun listenOnce() {
        val app = appContext ?: return
        if (!running) return
        // Não abre o microfone enquanto o JARVIS pensa ou fala (senão ele ouve a própria resposta),
        // nem disputa com o botão "Falar comando". O toque no microfone fura a espera do "pensando".
        val pensando = !forcarAgora && JarvisAssistant.pensandoAgora()
        if (pensando || JarvisSpeaker.busy() || JarvisVoice.state.value == JarvisVoice.State.LISTENING || JarvisVoice.state.value == JarvisVoice.State.PROCESSING) {
            state.value = State.PAUSED
            MicSilencer.restore(app)
            schedule(400)
            return
        }
        forcarAgora = false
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
                captura?.let { c ->
                    captura = null
                    val a = c.terminar()
                    val silencio = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (!silencio || a?.valida == true) VozesDaCasa.escutaFalhou(app)
                }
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
                        JarvisDiagnostics.evento("erro na escuta $error: " + JarvisVoice.errorMessage(error))
                        heard.value = "Escuta: " + JarvisVoice.errorMessage(error)
                        schedule((1_000L * errors).coerceAtMost(10_000))
                    }
                }
            }
            override fun onResults(results: Bundle?) {
                if (recognizer !== sr) return
                captura?.let { c ->
                    captura = null
                    val a = c.terminar()
                    if (a != null) { VozesDaCasa.escutaFuncionou(app); VozesDaCasa.ultimaAmostra = a } else VozesDaCasa.escutaFalhou(app)
                } ?: run { VozesDaCasa.ultimaAmostra = null }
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
        captura = VozesDaCasa.iniciarCaptura(app, intent)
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
