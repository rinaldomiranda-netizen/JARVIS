package br.com.jarvis.assistant.core

/** Registro em memória das ações executadas na sessão. Nunca é gravado em disco. */
data class ActionRecord(val timestampMillis: Long, val description: String, val success: Boolean)

class ActionLog(private val capacity: Int = 40) {
    private val items = ArrayDeque<ActionRecord>()

    @Synchronized
    fun add(description: String, success: Boolean, timestampMillis: Long = System.currentTimeMillis()): ActionRecord {
        val record = ActionRecord(timestampMillis, description.take(240), success)
        items.addFirst(record)
        while (items.size > capacity) items.removeLast()
        return record
    }

    @Synchronized
    fun snapshot(): List<ActionRecord> = items.toList()

    @Synchronized
    fun clear() = items.clear()
}
