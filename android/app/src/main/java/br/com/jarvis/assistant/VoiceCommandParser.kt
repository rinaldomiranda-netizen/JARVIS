package br.com.jarvis.assistant

import br.com.jarvis.assistant.core.TextNormalizer

enum class VoiceCommand {
    BACK, HOME, RECENTS, SCROLL_UP, SCROLL_DOWN,
    OPEN_SETTINGS, OPEN_MAPS, OPEN_BROWSER, OPEN_CALCULATOR,
    OPEN_APP, SWITCH_APP, WHICH_APP,
    READ_SCREEN, READ_SCREEN_OCR,
    TAP_TEXT, TYPE_TEXT,
    MY_LOCATION, ROUTE_TO,
    CAMERA_ON, CAMERA_OFF,
    TAKE_PHOTO, OPEN_CAMERA, RECORD_VIDEO,
    FLASH_ON, FLASH_OFF, VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE, OPEN_WIFI, OPEN_BLUETOOTH,
    PAUSE_SESSION, RESUME_SESSION, END_SESSION,
    HELP,
    UNKNOWN
}

/**
 * Comando reconhecido, com o argumento falado quando houver (nome do app, texto, destino).
 * [strict] diz se a frase tem cara de comando (curta e começando pelo comando). Frases longas
 * que só contêm uma palavra de comando no meio ("quando vou voltar a ver o mar?") ficam com
 * strict = false e, com a inteligência ligada, vão para a conversa em vez de virar ação.
 */
data class ParsedCommand(val command: VoiceCommand, val argument: String? = null, val strict: Boolean = true)

/**
 * Interpreta comandos em português do Brasil. Somente frases conhecidas viram ações;
 * qualquer outra frase resulta em [VoiceCommand.UNKNOWN].
 */
object VoiceCommandParser {
    private val leadingFillers = listOf(listOf("por", "favor"), listOf("jarvis"), listOf("ok"), listOf("ei"), listOf("hey"))

    val supportedPhrases: List<String> = listOf(
        "abrir <aplicativo> (ex.: abrir WhatsApp)",
        "voltar · tela inicial · aplicativos recentes",
        "alternar aplicativo (volta ao app anterior)",
        "qual aplicativo está aberto",
        "ler tela · ler tela com OCR",
        "tocar em <texto do botão>",
        "digitar <texto>",
        "rolar para cima · rolar para baixo",
        "onde estou · rota para <destino>",
        "tirar foto · tirar selfie · abrir câmera · gravar vídeo",
        "ligar câmera · desligar câmera (leitura de texto)",
        "ligar lanterna · desligar lanterna",
        "aumentar volume · diminuir volume · silenciar",
        "abrir wi-fi · abrir bluetooth",
        "iniciar sessão · pausar · retomar · encerrar sessão",
        "ajuda"
    )

    private data class Token(val raw: String, val norm: String)

    fun parse(raw: String): ParsedCommand {
        var tokens = raw.trim().split(Regex("\\s+"))
            .map { Token(it, TextNormalizer.normalize(it)) }
            .filter { it.norm.isNotEmpty() }
            .flatMap { token ->
                // Uma palavra com pontuação interna pode virar mais de uma palavra normalizada.
                val parts = token.norm.split(' ')
                if (parts.size == 1) listOf(token) else parts.map { Token(it, it) }
            }
        tokens = stripFillers(tokens)
        if (tokens.isEmpty()) return ParsedCommand(VoiceCommand.UNKNOWN, strict = false)
        val text = tokens.joinToString(" ") { it.norm }.replace("wi-fi", "wifi").replace("wi fi", "wifi")

        argumentAfter(tokens, listOf("digitar", "digite", "escrever", "escreva"), keepOriginal = true)?.let {
            return ParsedCommand(VoiceCommand.TYPE_TEXT, it)
        }
        argumentAfter(tokens, listOf(
            "tracar rota para", "trace rota para", "rota para", "rota ate", "me leve para", "me leva para",
            "me leve ate", "navegar para", "navegar ate", "como chegar a", "como chegar ao", "como chegar na",
            "como chegar em"
        ), keepOriginal = true)?.let { return ParsedCommand(VoiceCommand.ROUTE_TO, it) }
        argumentAfter(tokens, listOf(
            "tocar no botao", "tocar na opcao", "tocar em", "tocar no", "tocar na", "toque em", "toque no",
            "toque na", "clicar em", "clicar no", "clicar na", "clique em", "clique no", "clique na",
            "selecionar", "selecione"
        ), keepOriginal = false)?.let { return ParsedCommand(VoiceCommand.TAP_TEXT, it, strict = it.split(' ').size <= 5) }

        for ((command, phrases) in phraseTable) {
            if (phrases.none { hasAny(text, it) }) continue
            // Foto e vídeo são pedidos claros mesmo no meio da frase ("abre a câmera do celular pra tirar foto").
            if (command == VoiceCommand.TAKE_PHOTO) {
                val frente = listOf("selfie", "frontal", "da frente", "de frente").any { hasAny(text, it) }
                return ParsedCommand(command, if (frente) "frente" else null, strict = true)
            }
            if (command == VoiceCommand.RECORD_VIDEO) return ParsedCommand(command, strict = true)
            // Funções do celular (lanterna, volume, wi-fi): pedido claro mesmo no meio da frase.
            if (command in setOf(VoiceCommand.FLASH_ON, VoiceCommand.FLASH_OFF, VoiceCommand.VOLUME_UP, VoiceCommand.VOLUME_DOWN,
                    VoiceCommand.VOLUME_MUTE, VoiceCommand.OPEN_WIFI, VoiceCommand.OPEN_BLUETOOTH)) return ParsedCommand(command, strict = true)
            return ParsedCommand(command, strict = isStrict(text, phrases))
        }
        return parseOpen(tokens, text)
    }

    /** Frases fixas, na ordem de prioridade. */
    private val phraseTable: List<Pair<VoiceCommand, List<String>>> = listOf(
        VoiceCommand.END_SESSION to listOf("encerrar sessao", "finalizar sessao", "parar controle", "encerrar controle", "desligar jarvis",
            "encerrar a sessao"),
        VoiceCommand.PAUSE_SESSION to listOf("pausar", "pause", "pausar sessao", "pausar controle"),
        VoiceCommand.RESUME_SESSION to listOf("retomar", "retomar sessao", "continuar sessao", "despausar", "iniciar sessao",
            "iniciar a sessao", "comecar sessao", "ativar controle", "ligar controle", "ativar o controle", "ligar o controle"),
        VoiceCommand.HELP to listOf("ajuda", "quais comandos", "o que voce faz", "o que voce pode fazer"),
        VoiceCommand.FLASH_OFF to listOf("desligar lanterna", "desligar a lanterna", "desliga a lanterna", "desliga lanterna", "apagar lanterna",
            "apagar a lanterna", "apaga a lanterna", "apaga lanterna", "desligar o flash", "desliga o flash", "fechar lanterna"),
        VoiceCommand.FLASH_ON to listOf("ligar lanterna", "ligar a lanterna", "liga a lanterna", "liga lanterna", "acender lanterna",
            "acender a lanterna", "acende a lanterna", "acende lanterna", "ligar o flash", "liga o flash", "abrir lanterna", "abre a lanterna", "lanterna"),
        VoiceCommand.VOLUME_MUTE to listOf("silenciar", "silencia", "tirar o som", "tira o som", "sem som", "mudo", "modo mudo"),
        VoiceCommand.VOLUME_UP to listOf("aumentar volume", "aumentar o volume", "aumenta o volume", "aumenta volume", "subir volume",
            "sobe o volume", "mais volume", "volume mais alto", "volume no maximo"),
        VoiceCommand.VOLUME_DOWN to listOf("diminuir volume", "diminuir o volume", "diminui o volume", "diminui volume", "abaixar volume",
            "abaixa o volume", "baixar o volume", "baixa o volume", "menos volume", "volume mais baixo"),
        VoiceCommand.OPEN_WIFI to listOf("ligar wifi", "liga o wifi", "ligar o wifi", "desligar wifi", "desliga o wifi", "abrir wifi", "abre o wifi",
            "ligar wi fi", "liga o wi fi", "desligar wi fi", "desliga o wi fi", "abrir wi fi", "abre o wi fi"),
        VoiceCommand.OPEN_BLUETOOTH to listOf("ligar bluetooth", "liga o bluetooth", "ligar o bluetooth", "desligar bluetooth", "desliga o bluetooth",
            "abrir bluetooth", "abre o bluetooth"),
        VoiceCommand.RECORD_VIDEO to listOf("gravar video", "gravar um video", "grava um video", "grava video", "filmar", "fazer um video",
            "abrir a camera de video", "abrir camera de video"),
        VoiceCommand.TAKE_PHOTO to listOf("tirar foto", "tirar uma foto", "tira foto", "tira uma foto", "tire uma foto", "tire foto",
            "bater foto", "bater uma foto", "bate uma foto", "fotografar", "fotografe", "tirar selfie", "tirar uma selfie", "tira uma selfie",
            "tire uma selfie", "selfie", "fazer uma foto", "foto agora"),
        VoiceCommand.CAMERA_ON to listOf("ligar camera", "ativar camera", "ligar a camera", "ativar a camera"),
        VoiceCommand.CAMERA_OFF to listOf("desligar camera", "desativar camera", "fechar camera", "desligar a camera"),
        VoiceCommand.READ_SCREEN_OCR to listOf("ocr", "reconhecer texto da tela", "capturar tela", "ler imagem da tela"),
        VoiceCommand.READ_SCREEN to listOf("ler tela", "ler a tela", "leia a tela", "leia tela", "o que tem na tela", "o que esta na tela",
            "descrever tela", "descreva a tela"),
        VoiceCommand.WHICH_APP to listOf("qual aplicativo", "que aplicativo", "qual app", "que app", "aplicativo aberto", "app aberto"),
        VoiceCommand.MY_LOCATION to listOf("onde estou", "minha localizacao", "localizacao atual", "minha posicao", "onde eu estou"),
        VoiceCommand.SCROLL_UP to listOf("rolar para cima", "rolar pra cima", "subir a tela", "subir tela", "rolar acima"),
        VoiceCommand.SCROLL_DOWN to listOf("rolar para baixo", "rolar pra baixo", "descer a tela", "descer tela", "rolar abaixo", "rolar"),
        VoiceCommand.SWITCH_APP to listOf("alternar", "alternar aplicativo", "app anterior", "aplicativo anterior", "trocar de aplicativo",
            "trocar de app"),
        VoiceCommand.RECENTS to listOf("recentes"),
        VoiceCommand.BACK to listOf("voltar", "volte"),
        VoiceCommand.HOME to listOf("tela inicial", "inicio", "pagina inicial")
    )

    /**
     * Comando "claro": a frase começa por uma das frases do comando e tem no máximo 3 palavras
     * a mais (ex.: "ler a tela agora", "onde estou neste momento"). Uma palavra de comando no fim
     * ou no meio de uma frase longa não é comando claro.
     */
    private fun isStrict(text: String, phrases: List<String>): Boolean {
        val words = text.split(' ').size
        return phrases.any { phrase -> (text == phrase || text.startsWith("$phrase ")) && words <= phrase.split(' ').size + 3 }
    }

    private fun stripFillers(input: List<Token>): List<Token> {
        var tokens = input
        var changed = true
        while (changed && tokens.isNotEmpty()) {
            changed = false
            for (filler in leadingFillers) {
                if (tokens.size >= filler.size && tokens.take(filler.size).map { it.norm } == filler) {
                    tokens = tokens.drop(filler.size); changed = true
                }
                if (tokens.size >= filler.size && tokens.takeLast(filler.size).map { it.norm } == filler) {
                    tokens = tokens.dropLast(filler.size); changed = true
                }
            }
        }
        return tokens
    }

    private fun parseOpen(tokens: List<Token>, text: String): ParsedCommand {
        val target = argumentAfter(tokens, listOf(
            "abrir o aplicativo", "abrir aplicativo", "abrir o app", "abrir app", "abrir o", "abrir a", "abrir os", "abrir as",
            "abrir", "abra o", "abra a", "abra", "abre o", "abre a", "abre", "iniciar o", "iniciar a", "iniciar", "executar"
        ), keepOriginal = false) ?: run {
            // Frases antigas suportadas sem o verbo "abrir".
            val old = listOf(
                VoiceCommand.OPEN_SETTINGS to listOf("configuracoes", "configuracao", "ajustes"),
                VoiceCommand.OPEN_MAPS to listOf("mapas", "mapa", "navegacao"),
                VoiceCommand.OPEN_BROWSER to listOf("navegador", "internet"),
                VoiceCommand.OPEN_CALCULATOR to listOf("calculadora", "fazer calculo")
            )
            for ((command, phrases) in old) {
                if (phrases.any { hasAny(text, it) }) return ParsedCommand(command, strict = isStrict(text, phrases))
            }
            return ParsedCommand(VoiceCommand.UNKNOWN, strict = false)
        }
        // "abrir <nome>" com nome curto é comando claro; "abrir um negócio dá dinheiro" não é.
        val strict = target.split(' ').size <= 4
        return when (target) {
            "configuracoes", "configuracao", "ajustes" -> ParsedCommand(VoiceCommand.OPEN_SETTINGS)
            "mapas", "mapa", "navegacao" -> ParsedCommand(VoiceCommand.OPEN_MAPS)
            "navegador", "internet", "google" -> ParsedCommand(VoiceCommand.OPEN_BROWSER)
            "calculadora" -> ParsedCommand(VoiceCommand.OPEN_CALCULATOR)
            "camera", "a camera", "camera do celular", "a camera do celular", "camera fotografica", "camera do telefone" ->
                ParsedCommand(VoiceCommand.OPEN_CAMERA)
            else -> ParsedCommand(VoiceCommand.OPEN_APP, target, strict)
        }
    }

    private fun hasAny(text: String, vararg phrases: String): Boolean = phrases.any { phrase ->
        text == phrase || text.startsWith("$phrase ") || text.endsWith(" $phrase") || text.contains(" $phrase ")
    }

    /** Retorna as palavras depois do prefixo; com [keepOriginal] preserva maiúsculas e acentos ditados. */
    private fun argumentAfter(tokens: List<Token>, prefixes: List<String>, keepOriginal: Boolean): String? {
        for (prefix in prefixes) {
            val words = prefix.split(' ')
            if (tokens.size > words.size && tokens.take(words.size).map { it.norm } == words) {
                val rest = tokens.drop(words.size)
                return if (keepOriginal) rest.joinToString(" ") { it.raw } else rest.joinToString(" ") { it.norm }
            }
        }
        return null
    }
}
