package br.com.jarvis.assistant.core

/**
 * Tira de um texto qualquer coisa que pareça chave de API, antes de mostrar na tela ou
 * guardar no diagnóstico. A chave do Gemini nunca deve aparecer em registros.
 */
object SecretScrub {
    private val GOOGLE_KEY = Regex("AIza[0-9A-Za-z_\\-]{20,}")
    private val KEY_PARAM = Regex("(?i)(key|api[_-]?key|x-goog-api-key)\\s*[=:]\\s*[^\\s&\"',;]+")
    private val LONG_TOKEN = Regex("\\b[A-Za-z0-9_\\-]{32,}\\b")

    fun clean(text: String, known: String? = null): String {
        var out = text
        if (!known.isNullOrBlank() && known.length >= 8) out = out.replace(known, "[chave oculta]")
        out = GOOGLE_KEY.replace(out, "[chave oculta]")
        out = KEY_PARAM.replace(out) { it.groupValues[1] + "=[chave oculta]" }
        out = LONG_TOKEN.replace(out, "[oculto]")
        return out
    }
}
