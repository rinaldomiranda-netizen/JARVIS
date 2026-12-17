package br.com.jarvis.assistant.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Memória do JARVIS no celular: lembranças duradouras ("lembre que…") e a conversa recente.
 * Fica no aparelho, guardada cifrada pelo cofre do Android. Senhas, chaves e números longos
 * (cartão, CPF, conta, telefone) nunca entram.
 */
class MemoryBook(private val maxFacts: Int = 60, private val maxTalk: Int = 20) {
    data class Fact(val text: String, val date: String)

    private val facts = ArrayList<Fact>()
    private val talk = ArrayList<ConversationHistory.Item>()

    @Synchronized fun facts(): List<Fact> = facts.toList()
    @Synchronized fun talk(): List<ConversationHistory.Item> = talk.toList()

    /** Guarda um fato. Devolve false se for repetido, curto demais ou parecer segredo. */
    @Synchronized fun remember(raw: String, date: String = ""): Boolean {
        val text = raw.replace(Regex("\\s+"), " ").trim().take(200)
        if (text.length < 3 || looksSecret(text)) return false
        if (facts.any { it.text.equals(text, ignoreCase = true) }) return false
        facts.add(Fact(text, date))
        while (facts.size > maxFacts) facts.removeAt(0)
        return true
    }

    /** Esquece as lembranças que contêm o assunto. Devolve quantas saíram. */
    @Synchronized fun forget(subject: String): Int {
        val term = subject.replace(Regex("\\s+"), " ").trim().lowercase()
        if (term.length < 3) return 0
        val before = facts.size
        facts.removeAll { term in it.text.lowercase() }
        return before - facts.size
    }

    @Synchronized fun forgetAt(index: Int): Boolean = if (index in facts.indices) { facts.removeAt(index); true } else false

    @Synchronized fun addTalk(question: String, answer: String) {
        if (question.isNotBlank()) talk.add(ConversationHistory.Item(false, question.take(600)))
        if (answer.isNotBlank()) talk.add(ConversationHistory.Item(true, answer.take(600)))
        while (talk.size > maxTalk) talk.removeAt(0)
    }

    @Synchronized fun clearTalk() = talk.clear()
    @Synchronized fun clearAll() { facts.clear(); talk.clear() }

    @Synchronized fun toJson(): String = JSONObject()
        .put("fatos", JSONArray().apply { facts.forEach { put(JSONObject().put("texto", it.text).put("quando", it.date)) } })
        .put("conversa", JSONArray().apply { talk.forEach { put(JSONObject().put("quem", if (it.fromJarvis) "jarvis" else "usuario").put("texto", it.text)) } })
        .toString()

    @Synchronized fun load(json: String?) {
        facts.clear(); talk.clear()
        val root = runCatching { JSONObject(json ?: return) }.getOrNull() ?: return
        root.optJSONArray("fatos")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                val t = o.optString("texto", "")
                if (t.isNotBlank() && !looksSecret(t)) facts.add(Fact(t.take(200), o.optString("quando", "")))
            }
        }
        root.optJSONArray("conversa")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                val t = o.optString("texto", "")
                if (t.isNotBlank()) talk.add(ConversationHistory.Item(o.optString("quem") == "jarvis", t.take(600)))
            }
        }
        while (facts.size > maxFacts) facts.removeAt(0)
        while (talk.size > maxTalk) talk.removeAt(0)
    }

    companion object {
        private val SECRET_WORDS = Regex("(?i)\\b(senha|password|pin|token|chave de acesso|cvv)\\b")
        private val API_KEY = Regex("AIza[0-9A-Za-z_\\-]{10,}")
        private val LONG_TOKEN = Regex("[A-Za-z0-9_\\-]{28,}")

        fun looksSecret(text: String): Boolean =
            SECRET_WORDS.containsMatchIn(text) || API_KEY.containsMatchIn(text) || LONG_TOKEN.containsMatchIn(text) ||
                text.count { it.isDigit() } >= 9
    }
}
