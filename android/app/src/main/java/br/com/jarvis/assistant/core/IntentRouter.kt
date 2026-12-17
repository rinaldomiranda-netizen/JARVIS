package br.com.jarvis.assistant.core

/**
 * Decide para onde vai cada frase: comando fixo, conversa com o Gemini ou aviso de
 * inteligência indisponível. Lógica pura, para poder ser testada sem o celular.
 *
 * Regras:
 * - Comando claro (frase curta que começa pelo comando) vai direto para o comando fixo.
 * - Com a inteligência pronta, todo o resto vai para o Gemini, com o histórico da conversa:
 *   perguntas gerais nunca viram "comando desconhecido".
 * - Sem a inteligência, frase que não é comando recebe um aviso claro de que a conversa
 *   está indisponível e por quê, em vez de "não reconheci o comando".
 */
object IntentRouter {
    enum class Route { COMMAND, BRAIN, BRAIN_UNAVAILABLE }

    fun route(isCommand: Boolean, strict: Boolean, aiReady: Boolean): Route = when {
        isCommand && strict -> Route.COMMAND
        aiReady -> Route.BRAIN
        isCommand -> Route.COMMAND
        else -> Route.BRAIN_UNAVAILABLE
    }

    /** Fala para quando não há inteligência. [reason] vem do diagnóstico (ex.: falta a chave). */
    fun unavailableSpeech(title: String, reason: String): String =
        "A inteligência para conversar está indisponível, $title: $reason Por enquanto entendo só os comandos fixos. " +
            "Veja os detalhes em Diagnóstico."
}
