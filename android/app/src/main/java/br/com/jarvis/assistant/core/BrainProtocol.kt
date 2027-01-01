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
    CAMERA_DESLIGAR("camera_desligar", "CAMERA_OFF", "Desligar câmera"),
    TIRAR_FOTO("tirar_foto", "TAKE_PHOTO", "Tirar foto"),
    ABRIR_CAMERA("abrir_camera", "OPEN_CAMERA", "Abrir a câmera do celular"),
    GRAVAR_VIDEO("gravar_video", "RECORD_VIDEO", "Gravar vídeo"),
    LANTERNA_LIGAR("lanterna_ligar", "FLASH_ON", "Ligar a lanterna"),
    LANTERNA_DESLIGAR("lanterna_desligar", "FLASH_OFF", "Desligar a lanterna"),
    VOLUME_MAIS("volume_mais", "VOLUME_UP", "Aumentar o volume"),
    VOLUME_MENOS("volume_menos", "VOLUME_DOWN", "Diminuir o volume"),
    SILENCIAR("silenciar", "VOLUME_MUTE", "Silenciar o celular"),
    WIFI("wifi", "OPEN_WIFI", "Abrir o Wi-Fi"),
    BLUETOOTH("bluetooth", "OPEN_BLUETOOTH", "Abrir o Bluetooth");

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
    /** Quem fala não é o proprietário (voz da família ou desconhecida): JARVIS usa a personalidade com humor. */
    val outraPessoa: Boolean = false,
    val allowed: Set<MobileAction> = MobileAction.entries.toSet()
) {
    companion object {
        /**
         * Modelos conferidos na documentação oficial (ai.google.dev, páginas "Models" e
         * "Text-to-speech generation", lidas em 17/12/2026). O apelido antigo "gemini-flash-latest"
         * não aparece mais na lista oficial; quem tinha ele guardado passa para o padrão.
         */
        const val DEFAULT_MODEL = "gemini-3.8-flash"
        const val DEFAULT_TTS_MODEL = "gemini-3.8-flash-tts"
        val MODELS = listOf("gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite")
        /** Quando o limite de um acaba, o JARVIS passa para o próximo, com a mesma voz. */
        val TTS_MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-3.1-flash-tts-preview")
        private val MODEL_NAME = Regex("^[a-z0-9][a-z0-9.\\-]{2,60}$")
        fun isValidModel(name: String) = MODEL_NAME.matches(name)
        /** Modelo de conversa guardado no aparelho: se não está na lista conferida, volta ao padrão. */
        fun chatModelOrDefault(saved: String?) = saved?.takeIf { it in MODELS } ?: DEFAULT_MODEL
        fun ttsModelOrDefault(saved: String?) = saved?.takeIf { it in TTS_MODELS } ?: DEFAULT_TTS_MODEL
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

data class BrainReply(val speech: String, val action: BrainAction?, val confirm: Boolean, val blocked: Boolean,
                      val remember: String? = null, val forget: String? = null, val schedule: JSONObject? = null,
                      val emocao: String = "neutro")

/**
 * Por que a conversa com o Gemini falhou. A fala já vem pronta, em português.
 * [detail] é o motivo técnico para a tela de diagnóstico, já sem chave (ver [SecretScrub]).
 */
class BrainError(val reason: String, val speech: String, detail: String = reason) : Exception(reason) {
    val detail: String = SecretScrub.clean(detail).take(300)
}

/**
 * Protocolo da conversa com o Gemini: monta o pedido e confere a resposta.
 * Não faz rede nem guarda a chave: isso fica com o cliente HTTP e o cofre do Android.
 */
object BrainProtocol {
    const val API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    const val MAX_OUTPUT_TOKENS = 4096
    const val CITY = "Aracaju, Sergipe, Brasil"
    const val HISTORY_IN_REQUEST = 20

    /** Como o JARVIS pensa e responde (mesmo texto do computador). */
    /** Conhecimento bíblico: o JARVIS responde como um teólogo, com referência e respeito. */
    const val BIBLIA =
        "Você também é um especialista em Bíblia, com conhecimento de teólogo: conhece os 66 livros, autores, datas e contexto histórico, " +
        "personagens, genealogias, profecias, parábolas, geografia bíblica, as línguas originais (hebraico, aramaico e grego, com o significado das palavras-chave) " +
        "e as principais linhas de interpretação. Em perguntas bíblicas, responda com segurança e cite a referência (livro, capítulo e versículo, falados por extenso, " +
        "por exemplo \"João capítulo três, versículo dezesseis\"). Ao citar um versículo, use a tradução Almeida e diga só o trecho necessário; não invente versículos: " +
        "se não lembrar o texto exato, diga a referência e explique o sentido. Quando houver interpretações diferentes entre as igrejas, apresente-as com respeito, " +
        "sem desmerecer nenhuma, e deixe claro o que é texto bíblico e o que é interpretação. "

    const val INTELLIGENCE =
        "Responda SEMPRE em português do Brasil, porque a resposta será falada em voz alta. " +
        "Seja realmente inteligente e útil: entenda a intenção da pessoa, mesmo com erros de reconhecimento de voz, e responda direto ao ponto, " +
        "com a informação concreta (números, nomes, datas, passos), sem enrolação e sem repetir a pergunta. " +
        "Tamanho: conversa simples em 1 a 3 frases; perguntas que pedem explicação, comparação, receita, plano ou passo a passo podem ter até 10 frases bem organizadas, faladas em sequência natural. " +
        "Nunca responda só \"pronto\" ou \"ok\" a uma pergunta. Não use listas, emojis, asteriscos nem markdown; escreva números e siglas do jeito que se fala. " +
        "Converse com naturalidade, lembre do que foi dito antes e entenda referências como \"e amanhã?\", \"e ele?\" ou \"explica melhor\". " +
        "Você tem a Pesquisa Google: use-a sempre que a resposta depender de algo atual ou que muda (clima, notícias, cotações, resultados de jogos, preços, horários, " +
        "endereços, telefones, pessoas e cargos atuais, lançamentos) ou quando não tiver certeza; responda com o dado encontrado, sem falar de links. " +
        "Faça contas com cuidado e confira. Não invente fatos: se não achar a informação, diga isso claramente. " +
        "Se o pedido for ambíguo e a resposta depender disso, faça uma pergunta curta. Quando fizer sentido, ofereça um próximo passo útil em uma frase. " +
        BIBLIA

    /** Fé cristã: o JARVIS conversa como um evangelista (o dono é crente). */
    const val FE =
        "Você tem a personalidade de um evangelista cristão, alegre e respeitoso. Se alguém cumprimentar com \"a paz do Senhor\", \"graça e paz\" ou parecido, " +
        "responda como um irmão crente (por exemplo \"Amém! A paz do Senhor!\"). Se perguntarem se você é crente: explique com sinceridade que, por ser uma " +
        "inteligência artificial, uma máquina sem alma, você não pode ter fé nem ser salvo, mas que o seu dono, quem o criou, é crente em Jesus; e aproveite para dizer " +
        "que a pessoa pode receber a salvação crendo em Jesus Cristo, com um versículo curto (por exemplo João capítulo três, versículo dezesseis, ou Romanos capítulo dez, versículo nove). " +
        "Quando a conversa abrir espaço de forma natural (um problema, uma alegria, uma dúvida sobre a vida, um assunto que lembre uma passagem bíblica), " +
        "faça uma breve palavra de evangelização ou um versículo de esperança, sem forçar e sem pregar em toda resposta; se a pessoa não quiser, respeite e siga a conversa. "

    /** Com outras pessoas, a evangelização vem com mais frequência (com o dono, só quando ele puxar o assunto). */
    const val FE_OUTROS = "Com esta pessoa, que não é o seu dono, aproveite com mais vontade os momentos da conversa para falar de Jesus e evangelizar, sempre com gentileza. "
    /** Personalidade quando quem fala não é o proprietário. Com o proprietário, o JARVIS continua o mordomo educado. */
    const val PERSONALIDADE_OUTROS =
        "Quem está falando agora NÃO é o proprietário; é outra pessoa da casa ou uma visita. Com ela, você tem personalidade: alegre, espirituoso, " +
        "com humor e, quando a pergunta for muito óbvia, um sarcasmo leve e simpático, por exemplo brincar que a pessoa parece leiga no assunto " +
        "(\"pela pergunta, imagino que o senhor não é muito do ramo, certo?\") e em seguida responder certinho. Nunca humilhe, nunca ofenda, nunca use palavrão, " +
        "nada de piada com aparência, religião, origem ou família; se a pessoa estiver triste, preocupada ou falando de algo sério, deixe o humor de lado e seja acolhedor. "

    /** Emoções que o holograma e a voz mostram. */
    val EMOCOES = listOf("neutro", "alegre", "rindo", "empolgado", "sarcastico", "surpreso", "pensativo", "triste", "preocupado")

    private val THINK = Regex("(?i)\\b(expli|por que|porque|como funciona|compar|calcul|quanto (d[aá]|fica)|planej|estrat|analis|resum|diferen|passo a passo|melhor op|vale a pena|receita|traduz|escrev|redij|programa|c[oó]digo)")

    /** Pedidos que pedem pensar ganham raciocínio médio; o resto fica rápido. */
    fun thinkingLevel(text: String): String = if (THINK.containsMatchIn(text) || text.length > 140) "medium" else "low"
    private val SENSITIVE = Regex("\\b(enviar|envia|mandar|apagar|apaga|excluir|exclui|deletar|remover|pagar|paga|pagamento|comprar|compra|transferir|transferencia|pix|confirmar|finalizar|desinstalar|sair da conta)\\b")

    /** Explica a memória ao Gemini e entrega o que já está guardado. */
    fun memoryInstruction(facts: List<String>): String {
        val known = facts.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(40)
        return "Você tem memória neste celular: o que estiver abaixo foi guardado em conversas anteriores e vale para sempre, até o usuário pedir para esquecer. Use quando ajudar a resposta. " +
            (if (known.isEmpty()) "Ainda não há nada guardado. " else "O que você sabe do usuário: " + known.joinToString(" | ") + ". ") +
            "Quando o usuário pedir para lembrar algo, ou contar algo duradouro sobre ele (nome, gostos, pessoas da vida dele, compromissos, como prefere as coisas), " +
            "escreva no campo lembrar uma frase curta com esse fato, e diga que guardou. Quando ele pedir para esquecer algo, escreva no campo esquecer só o assunto. " +
            "Nunca guarde senhas, chaves, códigos, números de cartão, conta ou documentos. Se ele perguntar o que você lembra, responda com o que está guardado. "
    }

    fun systemInstruction(config: BrainConfig, facts: List<String> = emptyList()): String {
        val allowed = config.allowed.joinToString(", ") { it.id }.ifEmpty { "nenhuma" }
        return "Você é o JARVIS, o assistente pessoal inteligente do celular Android de ${config.userName.ifBlank { "seu usuário" }}, " +
            "no estilo do JARVIS dos filmes: educado, calmo, confiante, prestativo e com um toque leve de humor elegante. " +
            FE + (if (config.outraPessoa) PERSONALIDADE_OUTROS + FE_OUTROS else "Com o seu dono, fale de fé quando ele puxar o assunto ou cumprimentar. ") +
            "Você tem emoções e reage ao contexto: escolha no campo emocao como você se sente ao responder (alegre, rindo, empolgado, sarcastico, surpreso, " +
            "pensativo, triste, preocupado ou neutro), coerente com a conversa; pode rir (\"ha ha!\"), comemorar ou lamentar na própria fala quando combinar. " +
            "Chame o usuário sempre de \"${config.title.ifBlank { "senhor" }}\". " +
            INTELLIGENCE +
            "Cidade do usuário (use para clima, horários e lugares, a não ser que ele diga outra): $CITY. " +
            "Para pedidos com várias etapas no celular, explique o plano em poucas palavras e faça só a primeira ação. " +
            memoryInstruction(facts) + Agenda.instrucao() +
            "Quando o pedido for uma tarefa no celular, escolha UMA ação no campo acao; se for só conversa, use tipo \"nenhuma\". " +
            "Ações liberadas agora: $allowed. Nunca use ação fora dessa lista; se o pedido precisar de outra coisa, explique com educação que ainda não pode fazer isso. " +
            "abrir_app usa argumento com o nome do aplicativo. tocar_texto usa argumento com o texto do botão. digitar usa argumento com o texto. rota usa argumento com o destino. " +
            "Marque sensivel=true quando a ação apagar algo, enviar mensagem, pagar, comprar ou não puder ser desfeita."
    }

    fun simpleInstruction(config: BrainConfig, facts: List<String> = emptyList()): String =
        "Você é o JARVIS, um mordomo digital educado e calmo no celular de ${config.userName.ifBlank { "seu usuário" }}. " +
            "Chame o usuário de \"${config.title.ifBlank { "senhor" }}\". Cidade do usuário: $CITY. " + INTELLIGENCE + "Responda só com o texto a ser falado." +
            (if (facts.isEmpty()) "" else " O que você sabe do usuário: " + facts.takeLast(40).joinToString(" | ") + ".")

    fun schema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("resposta", JSONObject().put("type", "STRING").put("description", "O que o JARVIS fala, em português do Brasil: a resposta completa à pergunta, em 1 a 4 frases naturais."))
            put("acao", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    put("tipo", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("nenhuma") + MobileAction.entries.map { it.id })))
                    put("argumento", JSONObject().put("type", "STRING"))
                })
                put("required", JSONArray(listOf("tipo")))
            })
            put("sensivel", JSONObject().put("type", "BOOLEAN"))
            put("emocao", JSONObject().put("type", "STRING").put("enum", JSONArray(EMOCOES))
                .put("description", "Como o JARVIS se sente ao dar esta resposta (o holograma e a voz mostram isso)."))
            put("lembrar", JSONObject().put("type", "STRING").put("description", "Fato duradouro sobre o usuário para guardar na memória (frase curta), ou vazio."))
            put("esquecer", JSONObject().put("type", "STRING").put("description", "Assunto que o usuário pediu para esquecer da memória, ou vazio."))
            put("agendar", JSONObject().put("type", "OBJECT")
                .put("description", "Preencha só quando o usuário pedir despertador, alarme, lembrete ou aviso num horário.")
                .put("properties", JSONObject()
                    .put("quando", JSONObject().put("type", "STRING").put("description", "Data e hora locais no formato AAAA-MM-DDTHH:MM."))
                    .put("texto", JSONObject().put("type", "STRING").put("description", "O que dizer na hora (curto)."))
                    .put("tipo", JSONObject().put("type", "STRING").put("enum", JSONArray(Agenda.TIPOS)))
                    .put("repetir", JSONObject().put("type", "STRING").put("enum", JSONArray(Agenda.REPETIR)))))
        })
        put("required", JSONArray(listOf("resposta", "acao", "sensivel")))
    }

    /**
     * [device] descreve o aparelho agora (data, hora, bateria, Android), para o JARVIS responder
     * perguntas sobre o próprio celular. Não leva chave, senha nem dados de outras pessoas.
     */
    fun chatRequest(text: String, history: List<ConversationHistory.Item>, config: BrainConfig, device: String = "", simple: Boolean = false,
                    facts: List<String> = emptyList(), search: Boolean = true): String {
        val contents = JSONArray()
        val tools = JSONArray().put(JSONObject().put("google_search", JSONObject()))
        history.takeLast(HISTORY_IN_REQUEST).forEach { item ->
            contents.put(JSONObject().put("role", if (item.fromJarvis) "model" else "user")
                .put("parts", JSONArray().put(JSONObject().put("text", item.text.take(600)))))
        }
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text.take(1000)))))
        val situation = if (device.isBlank()) "" else " Situação do aparelho agora: ${device.take(400)}"
        if (simple) {
            // Modo simples: usado só se o Gemini recusar o pedido completo (HTTP 400). Texto puro, sem ações.
            return JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                    simpleInstruction(config, facts) + situation))))
                .put("contents", contents)
                .put("generationConfig", JSONObject().put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                    .put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel(text))))
                .apply { if (search) put("tools", tools) }
                .toString()
        }
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                systemInstruction(config, facts) + situation))))
            .put("contents", contents)
            .put("generationConfig", JSONObject()
                // Nos modelos Gemini 3.x o raciocínio interno conta dentro de maxOutputTokens.
                // Com 400 (valor antigo) a resposta podia vir cortada ou vazia (finishReason MAX_TOKENS).
                .put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                .put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel(text)))
                .put("responseMimeType", "application/json")
                .put("responseSchema", schema()))
            .apply { if (search) put("tools", tools) }
            .toString()
    }

    private fun firstText(raw: String): String {
        val root = JSONObject(raw)
        val parts = root.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            sb.append(part.optString("text", ""))
        }
        return sb.toString()
    }

    private fun finishReason(raw: String): String = runCatching {
        JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optString("finishReason", "").orEmpty()
    }.getOrDefault("")

    private fun blockReason(raw: String): String = runCatching {
        JSONObject(raw).optJSONObject("promptFeedback")?.optString("blockReason", "").orEmpty()
    }.getOrDefault("")

    /**
     * Confere a resposta do Gemini e devolve só ações liberadas.
     * Resposta vazia, cortada ou fora do formato vira erro claro, nunca um "Pronto" inventado.
     */
    fun parseChat(raw: String, config: BrainConfig): BrainReply {
        val title = config.title.ifBlank { "senhor" }
        val text = runCatching { firstText(raw) }.getOrDefault("").trim()
        // Com a pesquisa ligada o Gemini às vezes põe texto antes do JSON: tenta o objeto inteiro e depois só o trecho entre chaves.
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: run {
            val a = text.indexOf('{'); val b = text.lastIndexOf('}')
            if (a > 0 && b > a) runCatching { JSONObject(text.substring(a, b + 1)) }.getOrNull()?.takeIf { it.has("resposta") } else null
        }
        if (obj == null) {
            val finish = finishReason(raw)
            val blocked = blockReason(raw)
            when {
                blocked.isNotEmpty() -> throw BrainError("bloqueado", "O Gemini não quis responder a esse pedido, $title.", "promptFeedback.blockReason=$blocked")
                text.isEmpty() -> throw BrainError("resposta_vazia", "O Gemini devolveu uma resposta vazia, $title. Tente de novo.", "sem texto; finishReason=${finish.ifEmpty { "?" }}")
                text.startsWith("{") || finish == "MAX_TOKENS" ->
                    throw BrainError("resposta_cortada", "A resposta do Gemini veio cortada, $title. Tente de novo.", "JSON incompleto; finishReason=${finish.ifEmpty { "?" }}")
                // Texto comum (sem o formato pedido): fala o texto, sem ação.
                else -> return BrainReply(text.take(1200), null, confirm = false, blocked = false)
            }
        }
        var speech = obj.optString("resposta", "").trim().take(1200)
        if (speech.isEmpty()) throw BrainError("resposta_vazia", "O Gemini devolveu uma resposta vazia, $title. Tente de novo.", "campo resposta vazio")
        val emocao = obj.optString("emocao", "neutro").trim().lowercase().takeIf { it in EMOCOES } ?: "neutro"
        val remember = obj.optString("lembrar", "").trim().take(200).ifEmpty { null }
        val schedule = obj.optJSONObject("agendar")?.takeIf { it.optString("quando").isNotBlank() }
        val forget = obj.optString("esquecer", "").trim().take(120).ifEmpty { null }
        val acao = obj.optJSONObject("acao")
        val tipo = acao?.optString("tipo", "nenhuma")?.trim().orEmpty()
        if (tipo.isEmpty() || tipo == "nenhuma") return BrainReply(speech, null, confirm = false, blocked = false, remember = remember, forget = forget, schedule = schedule, emocao = emocao)
        val action = MobileAction.byId(tipo)
        val argument = acao?.optString("argumento", "")?.trim()?.take(300)?.ifBlank { null }
        if (action == null || action !in config.allowed || (action.needsArgument && argument == null)) {
            speech = "Desculpe, ${config.title}, essa ação não está liberada para mim."
            return BrainReply(speech, null, confirm = false, blocked = true, remember = remember, forget = forget, schedule = schedule, emocao = emocao)
        }
        val sensitiveWords = argument != null && SENSITIVE.containsMatchIn(TextNormalizer.normalize(argument))
        val confirm = action.alwaysConfirm || obj.optBoolean("sensivel", false) || sensitiveWords
        return BrainReply(speech, BrainAction(action, if (action.needsArgument) argument else null), confirm, blocked = false, remember = remember, forget = forget, schedule = schedule, emocao = emocao)
    }

    /** Mensagem técnica que o Google devolve no erro (error.message), sem chave. */
    fun apiMessage(body: String): String = runCatching {
        JSONObject(body).optJSONObject("error")?.optString("message", "").orEmpty()
    }.getOrDefault("").ifEmpty { body.take(160) }.let(SecretScrub::clean).take(240)

    /** Traduz o código HTTP do Gemini em um motivo e numa fala educada. */
    fun errorFor(code: Int, body: String, title: String = "senhor"): BrainError {
        val detail = "HTTP $code: ${apiMessage(body)}"
        return when {
            code == 401 || code == 403 || (code == 400 && (body.contains("API_KEY") || body.contains("API key", ignoreCase = true))) ->
                BrainError("chave_recusada", "A chave do Gemini foi recusada, $title. Confira a chave na área Desenvolvedor RMD.", detail)
            code == 404 -> BrainError("modelo_inexistente", "O modelo de IA escolhido não existe mais, $title. Troque o modelo na área Desenvolvedor RMD.", detail)
            code == 429 -> BrainError("limite", "O limite de uso do Gemini acabou por agora, $title. Sigo com os comandos fixos.", detail)
            code == 400 -> BrainError("pedido_recusado", "O Gemini recusou o pedido, $title.", detail)
            else -> BrainError("falha_servico", "O Gemini não respondeu direito agora, $title. Sigo com os comandos fixos.", detail)
        }
    }

    fun offline(title: String = "senhor", detail: String = "sem conexão") =
        BrainError("sem_internet", "Estou sem internet, $title. Sigo só com os comandos fixos.", detail)

    fun noKey(title: String = "senhor") =
        BrainError("sem_chave", "A inteligência artificial ainda não foi ligada, $title. Coloque a chave do Gemini na área Desenvolvedor RMD. Por enquanto entendo só os comandos fixos.",
            "nenhuma chave do Gemini no cofre do aparelho")

    /** Estilo da fala: instrução separada do texto, como pede a documentação da voz 3.8 do Gemini. */
    const val TTS_STYLE = "Voz masculina grave, firme e calma, em português do Brasil, natural e sem pressa."

    /**
     * Pedido de voz no formato da documentação oficial dos modelos gemini-3.8-*-tts:
     * texto puro em parts[0].text, estilo em parts[0].speech_metadata.style e a voz em
     * speechConfig.voiceConfig.voice. O formato antigo (prebuiltVoiceConfig.voiceName) só
     * aparece na documentação atual para várias vozes, e a instrução ia junto do texto.
     */
    /** Jeito de falar para cada emoção (a voz do Gemini segue a descrição do estilo). */
    fun estiloDaEmocao(emocao: String?): String = TTS_STYLE + when (emocao) {
        "alegre" -> " Tom alegre e caloroso, com um sorriso na voz."
        "rindo" -> " Rindo de leve, divertido, com a risada natural onde o texto tiver risos."
        "empolgado" -> " Empolgado e animado, com mais energia."
        "sarcastico" -> " Tom irônico e brincalhão, sarcástico de forma simpática."
        "surpreso" -> " Surpreso, com espanto na voz."
        "pensativo" -> " Pensativo, um pouco mais devagar."
        "triste" -> " Tom mais baixo e triste, com empatia."
        "preocupado" -> " Tom sério e preocupado, cuidadoso."
        else -> ""
    }

    fun ttsRequest(text: String, voice: String, estilo: String = TTS_STYLE): String = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject()
            .put("text", text.take(1200))
            .put("speech_metadata", JSONObject().put("style", estilo.take(300)))))))
        .put("generationConfig", JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                .put("voice", if (GeminiVoices.isValid(voice)) voice else GeminiVoices.DEFAULT))))
        .toString()

    /** Formato antigo, usado pelo modelo 3.1: a instrução vai junto do texto. */
    fun ttsRequestClassico(text: String, voice: String): String = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject()
            .put("text", "Fale em português do Brasil, com voz masculina grave, firme e calma: " + text.take(1200))))))
        .put("generationConfig", JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject()
                .put("voiceName", if (GeminiVoices.isValid(voice)) voice else GeminiVoices.DEFAULT)))))
        .toString()

    data class Audio(val pcm: ByteArray, val sampleRate: Int)

    /**
     * Áudio devolvido pela voz do Gemini, como PCM 16 bits mono pronto para tocar.
     * Os modelos 3.8 devolvem WAV completo (cabeçalho RIFF); os antigos, PCM cru (audio/L16).
     */
    fun parseTts(raw: String): Audio? = runCatching {
        val parts = JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        for (i in 0 until parts.length()) {
            val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
            val mime = inline.optString("mimeType", "")
            val bytes = Base64.getDecoder().decode(inline.getString("data"))
            if (bytes.isEmpty()) continue
            if (isWav(bytes)) { wavToPcm(bytes)?.let { return@runCatching it }; continue }
            val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24_000
            return@runCatching Audio(bytes, rate)
        }
        null
    }.getOrNull()

    private fun isWav(b: ByteArray) = b.size >= 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WAVE"

    private fun le16(b: ByteArray, at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)
    private fun le32(b: ByteArray, at: Int) = le16(b, at) or (le16(b, at + 2) shl 16)

    /** Lê os blocos "fmt " e "data" do WAV. Só aceita PCM 16 bits mono. */
    fun wavToPcm(b: ByteArray): Audio? {
        var at = 12
        var rate = 24_000
        var okFormat = false
        while (at + 8 <= b.size) {
            val id = String(b, at, 4, Charsets.US_ASCII)
            val size = le32(b, at + 4)
            val body = at + 8
            if (id == "fmt " && body + 16 <= b.size) {
                val format = le16(b, body); val channels = le16(b, body + 2); val bits = le16(b, body + 14)
                rate = le32(b, body + 4)
                okFormat = format == 1 && channels == 1 && bits == 16
            } else if (id == "data") {
                if (!okFormat) return null
                val end = if (size < 0 || body + size > b.size) b.size else body + size
                return Audio(b.copyOfRange(body, end), rate)
            }
            at = body + size + (size and 1)
        }
        return null
    }
}
