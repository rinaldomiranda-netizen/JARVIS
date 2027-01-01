package br.com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import br.com.jarvis.assistant.core.BrainClient
import br.com.jarvis.assistant.core.BrainError
import br.com.jarvis.assistant.core.BrainProtocol
import br.com.jarvis.assistant.core.BrainReply
import br.com.jarvis.assistant.core.ConversationHistory
import br.com.jarvis.assistant.core.MemoryBook
import br.com.jarvis.assistant.core.VozAzure
import br.com.jarvis.assistant.core.VozGuardada
import androidx.compose.runtime.mutableIntStateOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Cliente do Gemini no celular. A chave vai só no cabeçalho x-goog-api-key, nunca na URL,
 * e é lida do cofre do Android a cada pedido. A lógica fica em [BrainClient] (testada fora do celular).
 */
object JarvisBrain {
    private val worker = Executors.newSingleThreadExecutor()
    private val voiceWorker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val client = BrainClient(BrainClient.HTTP)
    val history = ConversationHistory(20)

    // Memória que fica no aparelho (cofre do Android): lembranças e a conversa recente.
    private const val MEMORY_SECRET = "jarvis_memoria"
    val memory = MemoryBook()
    /** Quantas lembranças estão guardadas (para a tela). */
    val memoryCount = mutableIntStateOf(0)
    @Volatile private var memoryLoaded = false

    @Synchronized fun loadMemory(context: Context) {
        if (memoryLoaded) return
        memory.load(SecretStore.read(context.applicationContext, MEMORY_SECRET))
        if (history.list().isEmpty()) memory.talk().forEach { history.add(it.fromJarvis, it.text) }
        memoryLoaded = true
        main.post { memoryCount.intValue = memory.facts().size }
    }

    fun saveMemory(context: Context) {
        runCatching { SecretStore.save(context.applicationContext, MEMORY_SECRET, memory.toJson()) }
        main.post { memoryCount.intValue = memory.facts().size }
    }

    fun forgetAll(context: Context) {
        memory.clearAll()
        history.clear()
        saveMemory(context)
    }

    /** Lê a chave do cofre. Chave guardada que o cofre não abre vira um erro próprio, não "sem chave". */
    private fun key(context: Context): String? {
        val k = SecretStore.read(context, JarvisSettings.GEMINI_SECRET)
        if (k == null && SecretStore.has(context, JarvisSettings.GEMINI_SECRET)) {
            throw BrainError("cofre_falhou", "Não consegui abrir a chave guardada, ${JarvisSettings.brain.value.title}. Guarde a chave de novo em Desenvolvedor RMD.",
                "o Android Keystore não decifrou a chave guardada")
        }
        return k
    }

    /** Situação do aparelho para perguntas como "quanto tenho de bateria?" ou "que horas são?". */
    fun deviceInfo(context: Context): String {
        val now = SimpleDateFormat("EEEE, dd 'de' MMMM 'de' yyyy, HH:mm", Locale.forLanguageTag("pt-BR")).format(Date())
        val battery = runCatching {
            val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            if (level >= 0) "bateria ${level * 100 / scale.coerceAtLeast(1)}%" + if (plugged) " (carregando)" else "" else null
        }.getOrNull()
        return listOfNotNull(
            "data e hora $now",
            "aparelho ${Build.MANUFACTURER} ${Build.MODEL}",
            "Android ${Build.VERSION.RELEASE}",
            battery,
            "JARVIS ${BuildConfig.VERSION_NAME}"
        ).joinToString("; ")
    }

    /** Conversa com o Gemini em segundo plano. A resposta chega na thread principal. */
    /** Número da pergunta mais nova: perguntas antigas ainda na fila são descartadas (responde só a última). */
    private val ultimaPergunta = java.util.concurrent.atomic.AtomicInteger(0)

    fun chat(context: Context, text: String, tratamento: String? = null, visitante: Boolean = false, outraPessoa: Boolean = false,
             onDone: (Result<BrainReply>) -> Unit) {
        val app = context.applicationContext
        val config = JarvisSettings.brain.value.let { c -> (if (tratamento != null) c.copy(title = tratamento) else c).copy(outraPessoa = outraPessoa) }
        val device = runCatching { deviceInfo(app) }.getOrDefault("")
        val numero = ultimaPergunta.incrementAndGet()
        worker.execute {
            // Se a pessoa já perguntou outra coisa enquanto esta esperava na fila, esta não é mais respondida.
            if (numero != ultimaPergunta.get()) {
                main.post { onDone(Result.failure(BrainError("substituida", "", "pergunta mais nova chegou"))) }
                return@execute
            }
            loadMemory(app)
            val result = runCatching { client.chat(text, history, config, key(app), device, memory.facts().map { it.text }) }
            result.onSuccess { r ->
                // Visitante (voz não reconhecida) conversa, mas não mexe na memória do JARVIS.
                if (!visitante) {
                    r.reply.forget?.let { memory.forget(it) }
                    r.reply.remember?.let { memory.remember(it, SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
                }
                memory.addTalk(text, r.reply.speech)
                saveMemory(app)
            }
            main.post {
                result.onSuccess { JarvisDiagnostics.chatOk(config.model, it.millis, it.simpleMode) }
                    .onFailure { e -> JarvisDiagnostics.chatFail((e as? BrainError)?.reason ?: "erro", (e as? BrainError)?.detail ?: e.javaClass.simpleName) }
                onDone(result.map { it.reply })
            }
        }
    }

    /** Teste da chave guardada: uma pergunta curta, sem mexer no histórico da conversa. */
    fun test(context: Context, onDone: (String) -> Unit) {
        val app = context.applicationContext
        val config = JarvisSettings.brain.value
        worker.execute {
            val result = runCatching { client.chat("Responda apenas: sistema pronto.", ConversationHistory(2), config, key(app)) }
            main.post {
                result.onSuccess { JarvisDiagnostics.chatOk(config.model, it.millis, it.simpleMode) }
                    .onFailure { e -> JarvisDiagnostics.chatFail((e as? BrainError)?.reason ?: "erro", (e as? BrainError)?.detail ?: e.javaClass.simpleName) }
                onDone(result.fold({ "✓ O Gemini respondeu: ${it.reply.speech}" }, { "✕ " + ((it as? BrainError)?.speech ?: "Falha no teste.") }))
            }
        }
    }

    /**
     * Teste de contexto para a tela Diagnóstico: duas perguntas seguidas numa conversa separada.
     * Passa se a segunda resposta lembrar a palavra dita na primeira.
     */
    fun contextTest(context: Context, onDone: (String) -> Unit) {
        val app = context.applicationContext
        val config = JarvisSettings.brain.value
        worker.execute {
            val h = ConversationHistory(6)
            val word = listOf("girassol", "farol", "jangada", "cajueiro").random()
            val result = runCatching {
                client.chat("Para um teste de memória, guarde esta palavra: $word. Só confirme que guardou.", h, config, key(app))
                client.chat("Qual foi a palavra que eu pedi para você guardar?", h, config, key(app))
            }
            main.post {
                onDone(result.fold({ r ->
                    val ok = r.reply.speech.lowercase().contains(word)
                    (if (ok) "✓ Lembrou a palavra “$word”: " else "✕ Não lembrou a palavra “$word”: ") + r.reply.speech
                }, { e ->
                    JarvisDiagnostics.chatFail((e as? BrainError)?.reason ?: "erro", (e as? BrainError)?.detail ?: e.javaClass.simpleName)
                    "✕ " + ((e as? BrainError)?.speech ?: "Falha no teste.")
                }))
            }
        }
    }

    /** Uma fala pronta e de onde ela veio (para a tela e o Diagnóstico). */
    data class Fala(val audio: BrainProtocol.Audio, val motor: String)

    @Volatile private var guardadas: VozGuardada? = null
    private fun guardadas(app: Context) = guardadas ?: VozGuardada(java.io.File(app.filesDir, "vozes")) { nome ->
        app.assets.open("hud/ui/falas/$nome").use { it.readBytes() }
    }.also { guardadas = it }

    /**
     * Fala do JARVIS, em segundo plano: 1) gravada, sem gastar cota; 2) Gemini, passando pelos três modelos;
     * 3) voz reserva do Azure, se a chave estiver guardada. Se nada der certo, devolve o erro do Gemini.
     */
    fun speech(context: Context, text: String, voice: String, fixa: Boolean, onDone: (Result<Fala>) -> Unit) {
        val app = context.applicationContext
        val config = JarvisSettings.brain.value
        val regiao = JarvisSettings.azureRegion.value
        val vozAzure = JarvisSettings.azureVoice.value
        val estilo = if (fixa) BrainProtocol.TTS_STYLE else BrainProtocol.estiloDaEmocao(JarvisAssistant.emocaoRecente())
        voiceWorker.execute {
            val started = System.nanoTime()
            val result = runCatching {
                guardadas(app).ler(text, voice)?.let { return@runCatching Fala(it, "Gemini · $voice (gravada)") }
                try {
                    val a = client.speech(text, voice, config, key(app), estilo)
                    guardadas(app).guardar(text, voice, a, fixa)
                    Fala(a, "Gemini · $voice")
                } catch (e: BrainError) {
                    if (!SecretStore.has(app, JarvisSettings.AZURE_SECRET)) throw e
                    val a = runCatching { VozAzure.falar(text, vozAzure, regiao, SecretStore.read(app, JarvisSettings.AZURE_SECRET)) }
                        .getOrElse { r -> throw BrainError(e.reason, e.speech, "${e.detail} / reserva: ${(r as? BrainError)?.detail ?: r.javaClass.simpleName}") }
                    Fala(a, "Azure · ${VozAzure.nome(vozAzure)} (reserva: ${e.reason})")
                }
            }
            val millis = (System.nanoTime() - started) / 1_000_000
            main.post {
                result.onSuccess { JarvisDiagnostics.voiceOk(it.motor, config.ttsModel, millis) }
                    .onFailure { e -> JarvisDiagnostics.voiceFail((e as? BrainError)?.reason ?: "erro", (e as? BrainError)?.detail ?: e.javaClass.simpleName) }
                onDone(result)
            }
        }
    }

    /** Teste da voz reserva, só com o Azure. */
    fun testAzure(context: Context, onDone: (Result<BrainProtocol.Audio>) -> Unit) {
        val app = context.applicationContext
        val regiao = JarvisSettings.azureRegion.value
        val voz = JarvisSettings.azureVoice.value
        voiceWorker.execute {
            val r = runCatching { VozAzure.falar("Esta é a minha voz reserva, senhor.", voz, regiao, SecretStore.read(app, JarvisSettings.AZURE_SECRET)) }
            main.post { onDone(r) }
        }
    }
}
