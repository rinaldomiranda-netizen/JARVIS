package br.com.jarvis.assistant.core

import java.text.Normalizer

/** Normaliza textos em português para comparação: minúsculas, sem acentos e espaços simples. */
object TextNormalizer {
    private val diacritics = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")
    private val punctuation = Regex("[,.;:!?¿¡\"“”'’()\\[\\]]")

    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed.replace(diacritics, "")
            .replace(punctuation, " ")
            .replace(spaces, " ")
            .trim()
    }
}
