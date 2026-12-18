package br.com.jarvis.assistant.core

/** Aplicativo instalado que pode ser aberto pelo lançador do Android. */
data class LaunchableApp(val label: String, val packageName: String)

/**
 * Encontra o aplicativo instalado que corresponde ao nome falado ou digitado.
 * Retorna null quando não há correspondência confiável, para nunca abrir um app errado.
 */
object AppMatcher {
    private val aliases = mapOf(
        "zap" to listOf("whatsapp"),
        "zapzap" to listOf("whatsapp"),
        "whats" to listOf("whatsapp"),
        "galeria" to listOf("galeria", "fotos", "gallery", "photos"),
        "fotos" to listOf("fotos", "galeria", "photos", "gallery"),
        "camera" to listOf("camera"),
        "telefone" to listOf("telefone", "phone", "discador"),
        "mensagens" to listOf("mensagens", "messages"),
        "email" to listOf("gmail", "e-mail", "email", "outlook"),
        "e-mail" to listOf("gmail", "e-mail", "email", "outlook"),
        "relogio" to listOf("relogio", "clock"),
        "despertador" to listOf("relogio", "clock", "alarme", "despertador"),
        "alarme" to listOf("relogio", "clock", "alarme", "despertador"),
        "cronometro" to listOf("relogio", "clock"),
        "agenda" to listOf("agenda", "calendario", "calendar"),
        "calendario" to listOf("calendario", "agenda", "calendar"),
        "contatos" to listOf("contatos", "contacts"),
        "arquivos" to listOf("arquivos", "files", "meus arquivos"),
        "configuracoes" to listOf("configuracoes", "settings", "ajustes"),
        "loja" to listOf("play store", "loja"),
        "chrome" to listOf("chrome"),
        "youtube" to listOf("youtube")
    )

    fun bestMatch(query: String, apps: List<LaunchableApp>): LaunchableApp? {
        val q = TextNormalizer.normalize(query)
        if (q.isBlank() || apps.isEmpty()) return null
        val candidates = (listOf(q) + (aliases[q] ?: emptyList())).distinct()
        var best: LaunchableApp? = null
        var bestScore = 0
        for (app in apps) {
            val label = TextNormalizer.normalize(app.label)
            for (candidate in candidates) {
                val score = score(candidate, label)
                if (score > bestScore) { bestScore = score; best = app }
            }
        }
        return if (bestScore >= 40) best else null
    }

    private fun score(query: String, label: String): Int {
        if (label.isBlank()) return 0
        if (label == query) return 100
        if (label.replace(" ", "") == query.replace(" ", "")) return 95
        if (label.startsWith("$query ") || label.startsWith(query) && query.length >= 4) return 80
        val labelWords = label.split(' ')
        if (labelWords.contains(query)) return 70
        if (query.length >= 4 && label.contains(query)) return 60
        val queryWords = query.split(' ').filter { it.length >= 3 }
        if (queryWords.isNotEmpty() && queryWords.all { w -> labelWords.any { it == w } }) return 50
        return 0
    }
}
