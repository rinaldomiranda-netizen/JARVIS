package br.com.jarvis.assistant.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Ações que a IA pode pedir no celular. São as mesmas dos comandos fixos do JARVIS:
 * a IA só escolhe entre elas, e cada uma pode ser desligada na área Desenvolvedor RMD.
 * [command] é o nome do comando fixo (VoiceCommand) que executa a ação.
 */
enum class MobileAction(val id: String, val command: String, val label: String, val needsArgument: Boolean = false, val alwaysConfirm: Boolean = false) {
    ABRIR_APP("abrir_app", "OPEN_APP", "Abrir aplicativos", needsArgument = true),
    VOLTAR("voltar", "BACK", "Voltar"),
    INICIO("inicio", "HOME", "Ir para o início"),
    RECENTES("recentes", "RECENTS", "Apps recentes"),
    ALTERNAR_APP("alternar_app", "SWITCH_APP", "Alternar aplicativo"),
    ROLAR_CIMA("rolar_cima", "SCROLL_UP", "Rolar para cima"),
    ROLAR_BAIXO("rolar_baixo", "SCROLL_DOWN", "Rolar para baixo"),
    CONFIGURACOES("configuracoes", "OPEN_SETTINGS", "Abrir configurações"),
    MAPAS("mapas", "OPEN_MAPS", "Abrir mapas"),
    NAVEGADOR("navegador", "OPEN_BROWSER", "Abrir navegador"),
    CALCULADORA("calculadora", "OPEN_CALCULATOR", "Abrir calculadora"),
    QUAL_APP("qual_app", "WHICH_APP", "Dizer o app aberto"),
    LER_TELA("ler_tela", "READ_SCREEN", "Ler a tela"),
    LER_TELA_OCR("ler_tela_ocr", "READ_SCREEN_OCR", "Ler a tela por OCR"),
    TOCAR_TEXTO("tocar_texto", "TAP_TEXT", "Tocar em item da tela", needsArgument = true),
    DIGITAR("digitar", "TYPE_TEXT", "Digitar texto", needsArgument = true, alwaysConfirm = true),
    MINHA_LOCALIZACAO("minha_localizacao", "MY_LOCATION", "Dizer minha localização"),
    ROTA("rota", "ROUTE_TO", "Abrir rota", needsArgument = true),
    CAMERA_LIGAR("camera_ligar", "CAMERA_ON", "Ligar câmera"),
    CAMERA_DESLIGAR("camera_desligar", "CAMERA_OFF", "Desligar câmera");

    companion object {
        fun byId(id: String?): MobileAction? = entries.firstOrNull { it.id == id }
    }
}

data class BrainConfig(
    val model: String = DEFAULT_MODEL,
    val ttsModel: String = DEFAULT_TTS_MODEL,
    val voice: String = GeminiVoices.DEFAULT,
    val title: String = "senhor",
    val userName: String = "Rinaldo",
    val allowed: Set<MobileAction> = MobileAction.entries.toSet()
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
        const val DEFAULT_TTS_MODEL = "gemini-3.8-flash-tts"
        val MODELS = listOf("gemini-flash-latest", "gemini-3.8-flash", "gemini-3.5-flash-lite")
        val TTS_MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts")
        private val MODEL_NAME = Regex("^[a-z0-9][a-z0-9.\\-]{2,60}$")
        fun isValidModel(name: String) = MODEL_NAME.matches(name)
    }
}

/** Vozes masculinas do Gemini oferecidas. Nenhuma imita ou clona a voz de uma pessoa real. */
object GeminiVoices {
    const val DEFAULT = "Charon"
    val MALE = linkedMapOf(
        "Charon" to "grave e informativa",
        "Orus" to "firme",
        "Algenib" to "rouca, grave",
        "Iapetus" to "clara",
        "Alnilam" to "firme e segura",
        "Rasalgethi" to "informativa",
        "Schedar" to "calma e equilibrada"
    )
    fun isValid(name: String) = name in MALE
}

data class BrainAction(val action: MobileAction, val argument: String?)

data class BrainReply(val speech: String, val action: BrainAction?, val confirm: Boolean, val blocked: Boolean)

/** Por que a conversa com o Gemini falhou. A fala já vem pronta, em português. */
class BrainError(val reason: String, val speech: String) : Exception(reason)

/**
 * Protocolo da conversa com o Gemini: monta o pedido e confere a resposta.
 * Não faz rede nem guarda a chave: isso fica com o cliente HTTP e o cofre do Android.
 */
object BrainProtocol {
    const val API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private val SENSITIVE = Regex("\\b(enviar|envia|mandar|apagar|apaga|excluir|exclui|deletar|remover|pagar|paga|pagamento|comprar|compra|transferir|transferencia|pix|confirmar|finalizar|desinstalar|sair da conta)\\b")

    fun systemInstruction(config: BrainConfig): String {
        val allowed = config.allowed.joinToString(", ") { it.id }.ifEmpty { "nenhuma" }
        return "Você é o JARVIS, um mordomo digital educado, calmo e eficiente, que trabalha no celular Android de ${config.userName.ifBlank { "seu usuário" }}. " +
            "Chame o usuário sempre de \"${config.title.ifBlank { "senhor" }}\". " +
            "Responda SEMPRE em português do Brasil, em no máximo 2 frases curtas, porque a resposta será falada em voz alta. " +
            "Não use listas, emojis nem markdown. Não invente fatos: se não souber, diga que não sabe. " +
            "Quando o pedido for uma tarefa no celular, escolha UMA ação no campo acao; se for só conversa, use tipo \"nenhuma\". " +
            "Ações liberadas agora: $allowed. Nunca use ação fora dessa lista; se o pedido precisar de outra coisa, explique com educação que ainda não pode fazer isso. " +
            "abrir_app usa argumento com o nome do aplicativo. tocar_texto usa argumento com o texto do botão. digitar usa argumento com o texto. rota usa argumento com o destino. " +
            "Marque sensivel=true quando a ação apagar algo, enviar mensagem, pagar, comprar ou não puder ser desfeita."
    }

    fun schema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("resposta", JSONObject().put("type", "STRING").put("description", "O que o JARVIS fala, em português do Brasil, no máximo 2 frases curtas."))
            put("acao", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    put("tipo", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("nenhuma") + MobileAction.entries.map { it.id })))
                    put("argumento", JSONObject().put("type", "STRING"))
                })
                put("required", JSONArray(listOf("tipo")))
            })
            put("sensivel", JSONObject().put("type", "BOOLEAN"))
        })
        put("required", JSONArray(listOf("resposta", "acao", "sensivel")))
    }

    fun chatRequest(text: String, history: List<ConversationHistory.Item>, config: BrainConfig): String {
        val contents = JSONArray()
        history.takeLast(10).forEach { item ->
            contents.put(JSONObject().put("role", if (item.fromJarvis) "model" else "user")
                .put("parts", JSONArray().put(JSONObject().put("text", item.text.take(600)))))
        }
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text.take(1000)))))
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction(config)))))
            .put("contents", contents)
            .put("generationConfig", JSONObject()
                .put("temperature", 0.4)
                .put("maxOutputTokens", 400)
                .put("responseMimeType", "application/json")
                .put("responseSchema", schema()))
            .toString()
    }

    private fun firstText(raw: String): String {
        val root = JSONObject(raw)
        val parts = root.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.optJSONObject(i)?.optString("text", "") ?: "")
        return sb.toString()
    }

    /** Confere a resposta do Gemini e devolve só ações liberadas. */
    fun parseChat(raw: String, config: BrainConfig): BrainReply {
        val text = runCatching { firstText(raw) }.getOrDefault("").trim()
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return BrainReply(text.take(600).ifBlank { "Pronto, ${config.title}." }, null, confirm = false, blocked = false)
        var speech = obj.optString("resposta", "").trim().take(600).ifBlank { "Pronto, ${config.title}." }
        val acao = obj.optJSONObject("acao")
        val tipo = acao?.optString("tipo", "nenhuma")?.trim().orEmpty()
        if (tipo.isEmpty() || tipo == "nenhuma") return BrainReply(speech, null, confirm = false, blocked = false)
        val action = MobileAction.byId(tipo)
        val argument = acao?.optString("argumento", "")?.trim()?.take(300)?.ifBlank { null }
        if (action == null || action !in config.allowed || (action.needsArgument && argument == null)) {
            speech = "Desculpe, ${config.title}, essa ação não está liberada para mim."
            return BrainReply(speech, null, confirm = false, blocked = true)
        }
        val sensitiveWords = argument != null && SENSITIVE.containsMatchIn(TextNormalizer.normalize(argument))
        val confirm = action.alwaysConfirm || obj.optBoolean("sensivel", false) || sensitiveWords
        return BrainReply(speech, BrainAction(action, if (action.needsArgument) argument else null), confirm, blocked = false)
    }

    /** Traduz o código HTTP do Gemini em um motivo e numa fala educada. */
    fun errorFor(code: Int, body: String, title: String = "senhor"): BrainError = when {
        code == 401 || code == 403 || (code == 400 && body.contains("API_KEY")) ->
            BrainError("chave_recusada", "A chave do Gemini foi recusada, $title. Confira a chave na área Desenvolvedor RMD.")
        code == 404 -> BrainError("modelo_inexistente", "O modelo de IA escolhido não existe mais, $title. Troque o modelo na área Desenvolvedor RMD.")
        code == 429 -> BrainError("limite", "O limite de uso do Gemini acabou por agora, $title. Sigo com os comandos fixos.")
        code == 400 -> BrainError("pedido_recusado", "O Gemini recusou o pedido, $title.")
        else -> BrainError("falha_servico", "O Gemini não respondeu direito agora, $title. Sigo com os comandos fixos.")
    }

    fun offline(title: String = "senhor") =
        BrainError("sem_internet", "Estou sem internet, $title. Sigo só com os comandos fixos.")

    fun noKey(title: String = "senhor") =
        BrainError("sem_chave", "A inteligência artificial ainda não foi ligada, $title. Coloque a chave do Gemini na área Desenvolvedor RMD. Por enquanto entendo só os comandos fixos.")

    fun ttsRequest(text: String, voice: String): String = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject()
            .put("text", "Leia em português do Brasil, com voz calma, grave e natural, sem pressa: " + text.take(800))))))
        .put("generationConfig", JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                .put("prebuiltVoiceConfig", JSONObject().put("voiceName", if (GeminiVoices.isValid(voice)) voice else GeminiVoices.DEFAULT)))))
        .toString()

    data class Audio(val pcm: ByteArray, val sampleRate: Int)

    /** Áudio PCM 16 bits mono devolvido pela voz do Gemini. */
    fun parseTts(raw: String): Audio? = runCatching {
        val parts = JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        for (i in 0 until parts.length()) {
            val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
            val mime = inline.optString("mimeType", "")
            val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24_000
            val pcm = Base64.getDecoder().decode(inline.getString("data"))
            if (pcm.isNotEmpty()) return@runCatching Audio(pcm, rate)
        }
        null
    }.getOrNull()
}
