package br.com.jarvis.assistant.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Despertadores e lembretes do JARVIS no celular (parte sem Android, testável).
 * O Gemini devolve "agendar" com data e hora; aqui conferimos e calculamos a próxima vez.
 */
object Agenda {
    val TIPOS = listOf("despertador", "lembrete")
    val REPETIR = listOf("nunca", "todo_dia", "dias_uteis", "fim_de_semana", "toda_semana")
    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    data class Item(val id: String, val quando: LocalDateTime, val texto: String, val tipo: String, val repetir: String,
                    val estado: String = "ativo", val noRelogio: Boolean = false) {
        fun json(): JSONObject = JSONObject().put("id", id).put("quando", quando.format(FMT)).put("texto", texto).put("tipo", tipo)
            .put("repetir", repetir).put("estado", estado).put("relogio", noRelogio)

        val despertador get() = tipo == "despertador"

        companion object {
            fun de(o: JSONObject): Item? = runCatching {
                Item(o.getString("id"), LocalDateTime.parse(o.getString("quando"), FMT), o.getString("texto"), o.getString("tipo"),
                    o.optString("repetir", "nunca"), o.optString("estado", "ativo"), o.optBoolean("relogio", false))
            }.getOrNull()
        }
    }

    /** Confere o pedido do Gemini. Null se não houver pedido válido. */
    fun interpretar(pedido: JSONObject?, agora: LocalDateTime = LocalDateTime.now()): Item? {
        if (pedido == null) return null
        val q = pedido.optString("quando", "").trim().removeSuffix("Z").take(16)
        if (q.isEmpty()) return null
        var momento = runCatching { LocalDateTime.parse(q, FMT) }.getOrNull() ?: return null
        val tipo = pedido.optString("tipo").takeIf { it in TIPOS } ?: "lembrete"
        val repetir = pedido.optString("repetir").takeIf { it in REPETIR } ?: "nunca"
        val texto = pedido.optString("texto").replace(Regex("\\s+"), " ").trim().take(200)
            .ifEmpty { if (tipo == "despertador") "Hora de acordar" else "Lembrete" }
        if (!momento.isAfter(agora.minusMinutes(1))) {
            if (repetir == "nunca") {
                // "às 7" dito à noite: às vezes vem com o dia de hoje; vale amanhã.
                if (momento.isAfter(agora.minusHours(24))) momento = momento.plusDays(1) else return null
            }
            momento = proxima(momento, repetir, agora)
        }
        if (momento.isAfter(agora.plusDays(366))) return null
        return Item(UUID.randomUUID().toString().take(10), momento, texto, tipo, repetir)
    }

    fun proxima(inicio: LocalDateTime, repetir: String, agora: LocalDateTime): LocalDateTime {
        var m = inicio
        val passo = if (repetir == "toda_semana") 7L else 1L
        while (!m.isAfter(agora)) m = m.plusDays(passo)
        val fds = { d: DayOfWeek -> d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY }
        if (repetir == "dias_uteis") while (fds(m.dayOfWeek)) m = m.plusDays(1)
        if (repetir == "fim_de_semana") while (!fds(m.dayOfWeek)) m = m.plusDays(1)
        return m
    }

    fun descrever(i: Item, hoje: LocalDate = LocalDate.now()): String {
        val dia = when (i.quando.toLocalDate()) {
            hoje -> "hoje"; hoje.plusDays(1) -> "amanhã"
            else -> "%02d/%02d".format(i.quando.dayOfMonth, i.quando.monthValue)
        }
        val rep = mapOf("todo_dia" to ", todo dia", "dias_uteis" to ", de segunda a sexta", "fim_de_semana" to ", nos fins de semana",
            "toda_semana" to ", toda semana")[i.repetir].orEmpty()
        return "${if (i.despertador) "Despertador" else "Lembrete"} $dia às %02d:%02d$rep: ${i.texto}".format(i.quando.hour, i.quando.minute)
    }

    /** Dias da semana no formato do app Relógio do Android (Calendar.SUNDAY=1 … SATURDAY=7). */
    fun diasRelogio(repetir: String, quando: LocalDateTime): List<Int> {
        fun cal(d: DayOfWeek) = d.value % 7 + 1
        return when (repetir) {
            "todo_dia" -> DayOfWeek.entries.map(::cal)
            "dias_uteis" -> listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY).map(::cal)
            "fim_de_semana" -> listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY).map(::cal)
            "toda_semana" -> listOf(cal(quando.dayOfWeek))
            else -> emptyList()
        }
    }

    fun listaDe(json: String?): List<Item> = runCatching {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).mapNotNull { Item.de(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun listaPara(itens: List<Item>): String = JSONArray().apply { itens.forEach { put(it.json()) } }.toString()

    /** Texto que ensina o Gemini a usar o campo agendar. */
    fun instrucao(agora: LocalDateTime = LocalDateTime.now()): String {
        val dias = listOf("segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo")
        return "Você tem despertador e lembretes de verdade neste celular. Quando o usuário pedir para acordá-lo, despertar, tocar alarme, " +
            "lembrar de algo num horário ou avisar daqui a X minutos, preencha o campo agendar com a data e hora exatas " +
            "(agora é ${agora.format(FMT)}, ${dias[agora.dayOfWeek.value - 1]}), o texto e o tipo, e diga na resposta o dia e a hora marcados. " +
            "Se ele não disser o dia e a hora já passou hoje, marque para amanhã. Se faltar o horário, pergunte. " +
            "Nunca diga que não consegue colocar despertador ou lembrete, e não use abrir_app para isso. "
    }
}
