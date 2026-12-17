package br.com.jarvis.assistant.core

/**
 * Palavra de ativação "Jarvis".
 * - "Jarvis, abrir calculadora" → executa "abrir calculadora".
 * - "Jarvis" sozinho → fica atento por alguns segundos e executa a próxima frase.
 * - Logo depois de uma resposta, dá para continuar a conversa sem repetir "Jarvis".
 * - Frases sem "Jarvis" fora dessas janelas são ignoradas.
 */
class WakeGate(
    private val attentiveMs: Long = 12_000,
    private val followMs: Long = 20_000,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    sealed class Decision {
        data class Run(val text: String) : Decision()
        data object Attend : Decision()
        data object Ignore : Decision()
    }

    private var openUntil = 0L
    private var armed = false

    fun hear(text: String, enabled: Boolean = true): Decision {
        val raw = text.trim()
        if (raw.isEmpty()) return Decision.Ignore
        if (!enabled) return Decision.Run(raw)
        val match = WAKE.find(raw)
        if (match != null) {
            val after = raw.substring(match.range.last + 1).trimStart(' ', ',', '.', '!', '?', ':').trim()
            val before = raw.substring(0, match.range.first).replace(FILLER, "").trimEnd(' ', ',', '.', '!', '?', ':').trim()
            val command = after.ifEmpty { before }
            return if (command.isEmpty()) {
                openUntil = now() + attentiveMs
                Decision.Attend
            } else {
                openUntil = 0
                armed = false
                Decision.Run(command)
            }
        }
        if (now() < openUntil) {
            openUntil = 0
            armed = false
            return Decision.Run(raw)
        }
        return Decision.Ignore
    }

    /** Abre a janela de continuação depois que o JARVIS responde. */
    fun follow() { openUntil = now() + followMs; armed = true }

    /**
     * O JARVIS terminou de falar: a janela de continuação passa a contar do fim da fala.
     * Antes ela contava do começo da resposta e fechava enquanto ele ainda falava, e a
     * pergunta seguinte (sem dizer "Jarvis") era ignorada.
     */
    fun speechEnded() { if (armed) openUntil = now() + followMs }

    fun attentive(): Boolean = now() < openUntil
    fun close() { openUntil = 0; armed = false }

    companion object {
        /** Como o reconhecimento costuma escrever "Jarvis" em português. */
        val WAKE = Regex("\\b(jarvis|jarbas|javis|jarvi|jarves|djarvis|jarviz|jarvys|jarvas|java)\\b[,.!?:]?", RegexOption.IGNORE_CASE)
        private val FILLER = Regex("^(ok|okay|ei|hey|oi|olá|ola|e aí|e ai|alô|alo)[,.!\\s]*", RegexOption.IGNORE_CASE)

        fun containsWake(text: String): Boolean = WAKE.containsMatchIn(text)
    }
}

/** Resposta falada a uma confirmação: true (sim), false (não) ou null (não entendi). */
fun confirmationAnswer(text: String): Boolean? {
    val t = TextNormalizer.normalize(text.replace(WakeGate.WAKE, " "))
    if (Regex("^(nao|negativo|cancela|cancelar|cancelado|pare|para|deixa|esquece)\\b").containsMatchIn(t)) return false
    if (Regex("^(sim|pode|confirmo|confirmado|confirma|confirmar|claro|isso|positivo|faca|faz|manda|ok)\\b").containsMatchIn(t)) return true
    return null
}

/** Histórico curto da conversa, só na memória do aparelho enquanto o app está aberto. */
class ConversationHistory(private val max: Int = 10) {
    data class Item(val fromJarvis: Boolean, val text: String)

    private val items = ArrayDeque<Item>()

    @Synchronized fun add(fromJarvis: Boolean, text: String) {
        if (text.isBlank()) return
        items.addLast(Item(fromJarvis, text.take(600)))
        while (items.size > max) items.removeFirst()
    }

    @Synchronized fun list(): List<Item> = items.toList()
    @Synchronized fun clear() = items.clear()
}
