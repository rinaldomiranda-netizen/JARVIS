package br.com.jarvis.assistant

import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.SecretScrub
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Estado técnico da inteligência e da voz, mostrado na tela Diagnóstico.
 * Nada aqui guarda ou mostra a chave: todo texto passa por [SecretScrub].
 */
object JarvisDiagnostics {
    enum class Level { OK, WARN, BAD, UNKNOWN }
    data class Item(val level: Level, val text: String)

    /** Último teste de conexão com o Gemini (conversa). */
    val chat = mutableStateOf(Item(Level.UNKNOWN, "Ainda não testado."))
    /** Última tentativa da voz principal do Gemini. */
    val voice = mutableStateOf(Item(Level.UNKNOWN, "Ainda não usada."))
    /** Último erro técnico, com hora. */
    val lastError = mutableStateOf("Nenhum erro registrado.")
    val simpleMode = mutableStateOf(false)

    private fun now() = SimpleDateFormat("dd/MM HH:mm:ss", Locale.forLanguageTag("pt-BR")).format(Date())

    /** Registro das últimas coisas que aconteceram (escuta, conversa, voz), enviado ao computador para diagnóstico. */
    private val eventos = ArrayDeque<String>()
    private var enviados = 0L
    private var total = 0L

    @Synchronized fun evento(texto: String) {
        val linha = "${now()} · " + SecretScrub.clean(texto).take(240)
        eventos.addLast(linha); total++
        while (eventos.size > 80) eventos.removeFirst()
        android.util.Log.i("JARVIS", linha)
    }

    /** Eventos ainda não enviados ao computador. */
    @Synchronized fun novosEventos(): List<String> {
        val faltam = (total - enviados).toInt().coerceAtMost(eventos.size)
        return eventos.toList().takeLast(faltam)
    }

    @Synchronized fun marcarEnviados(n: Int) { enviados = (enviados + n).coerceAtMost(total) }

    fun error(where: String, detail: String) {
        val clean = SecretScrub.clean(detail).take(300)
        lastError.value = "${now()} · $where · $clean"
        android.util.Log.w("JARVIS", "$where: $clean")
        evento("ERRO $where: $clean")
    }

    fun chatOk(model: String, millis: Long, simple: Boolean) {
        evento("conversa ok em $millis ms ($model)" + if (simple) " modo simples" else "")
        simpleMode.value = simple
        chat.value = Item(if (simple) Level.WARN else Level.OK,
            "${now()} · respondeu em ${millis} ms com $model" + if (simple) " (modo simples: sem ações)" else "")
    }

    fun chatFail(reason: String, detail: String) {
        chat.value = Item(Level.BAD, "${now()} · falhou: $reason")
        error("Conversa", "$reason · $detail")
    }

    fun voiceOk(voiceName: String, model: String, millis: Long) {
        evento("voz Gemini ok em $millis ms ($voiceName)")
        voice.value = Item(Level.OK, "${now()} · $voiceName falou ($model, ${millis} ms)")
    }

    fun voiceFail(reason: String, detail: String) {
        voice.value = Item(Level.BAD, "${now()} · INDISPONÍVEL: $reason")
        error("Voz", "$reason · $detail")
    }
}
