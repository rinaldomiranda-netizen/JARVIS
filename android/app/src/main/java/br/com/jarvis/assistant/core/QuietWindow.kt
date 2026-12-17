package br.com.jarvis.assistant.core

/**
 * Calcula quando silenciar o bipe do reconhecedor de voz na escuta contínua do "Jarvis".
 * O Android toca um bipe ao abrir e outro ao fechar o microfone; o fechamento por silêncio
 * acontece sempre depois de um tempo parecido. Este cálculo aprende esse tempo pelas últimas
 * sessões e diz quando voltar a silenciar, um pouco antes do fechamento.
 */
class QuietWindow(
    private val defaultSessionMs: Long = 5_000,
    private val marginMs: Long = 900,
    private val minMs: Long = 1_200,
) {
    private val recent = ArrayDeque<Long>()

    /** Quanto tempo depois de o microfone ficar pronto o som deve ser liberado (bipe de abertura já tocou). */
    val releaseAfterReadyMs: Long = 600

    /** Registra quanto durou uma sessão que terminou por silêncio (do "pronto" até o erro de tempo). */
    fun recordSilentSession(ms: Long) {
        if (ms !in 300..60_000) return
        recent.addLast(ms)
        while (recent.size > 5) recent.removeFirst()
    }

    /** Quando voltar a silenciar, contado a partir do "pronto": antes da sessão mais curta já vista. */
    fun remuteAfterReadyMs(): Long {
        val shortest = recent.minOrNull() ?: defaultSessionMs
        return (shortest - marginMs).coerceAtLeast(minMs).coerceAtLeast(releaseAfterReadyMs + 200)
    }
}
