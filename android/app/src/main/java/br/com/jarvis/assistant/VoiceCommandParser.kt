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
    PAUSE_SESSION, RESUME_SESSION, END_SESSION,
    HELP,
    UNKNOWN
}

/** Comando reconhecido, com o argumento falado quando houver (nome do app, texto, destino). */
data class ParsedCommand(val command: VoiceCommand, val argument: String? = null)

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
        "ligar câmera · desligar câmera",
        "pausar · retomar · encerrar sessão",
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
        if (tokens.isEmpty()) return ParsedCommand(VoiceCommand.UNKNOWN)
        val text = tokens.joinToString(" ") { it.norm }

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
        ), keepOriginal = false)?.let { return ParsedCommand(VoiceCommand.TAP_TEXT, it) }

        return when {
            hasAny(text, "encerrar sessao", "finalizar sessao", "parar controle", "encerrar controle", "desligar jarvis",
                "encerrar a sessao") -> ParsedCommand(VoiceCommand.END_SESSION)
            hasAny(text, "pausar", "pause", "pausar sessao", "pausar controle") -> ParsedCommand(VoiceCommand.PAUSE_SESSION)
            hasAny(text, "retomar", "retomar sessao", "continuar sessao", "despausar") -> ParsedCommand(VoiceCommand.RESUME_SESSION)
            hasAny(text, "ajuda", "quais comandos", "o que voce faz", "o que voce pode fazer") -> ParsedCommand(VoiceCommand.HELP)
            hasAny(text, "ligar camera", "ativar camera", "ligar a camera", "ativar a camera") -> ParsedCommand(VoiceCommand.CAMERA_ON)
            hasAny(text, "desligar camera", "desativar camera", "fechar camera", "desligar a camera") ->
                ParsedCommand(VoiceCommand.CAMERA_OFF)
            hasAny(text, "ocr", "reconhecer texto da tela", "capturar tela", "ler imagem da tela") ->
                ParsedCommand(VoiceCommand.READ_SCREEN_OCR)
            hasAny(text, "ler tela", "ler a tela", "leia a tela", "leia tela", "o que tem na tela", "o que esta na tela",
                "descrever tela", "descreva a tela") -> ParsedCommand(VoiceCommand.READ_SCREEN)
            hasAny(text, "qual aplicativo", "que aplicativo", "qual app", "que app", "aplicativo aberto", "app aberto") ->
                ParsedCommand(VoiceCommand.WHICH_APP)
            hasAny(text, "onde estou", "minha localizacao", "localizacao atual", "minha posicao", "onde eu estou") ->
                ParsedCommand(VoiceCommand.MY_LOCATION)
            hasAny(text, "rolar para cima", "rolar pra cima", "subir a tela", "subir tela", "rolar acima") ->
                ParsedCommand(VoiceCommand.SCROLL_UP)
            hasAny(text, "rolar para baixo", "rolar pra baixo", "descer a tela", "descer tela", "rolar abaixo", "rolar") ->
                ParsedCommand(VoiceCommand.SCROLL_DOWN)
            hasAny(text, "alternar", "alternar aplicativo", "app anterior", "aplicativo anterior", "trocar de aplicativo",
                "trocar de app") -> ParsedCommand(VoiceCommand.SWITCH_APP)
            hasAny(text, "recentes") -> ParsedCommand(VoiceCommand.RECENTS)
            hasAny(text, "voltar", "volte") -> ParsedCommand(VoiceCommand.BACK)
            hasAny(text, "tela inicial", "inicio", "pagina inicial") -> ParsedCommand(VoiceCommand.HOME)
            else -> parseOpen(tokens, text)
        }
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
            "abrir", "abra o", "abra a", "abra", "iniciar o", "iniciar a", "iniciar", "executar"
        ), keepOriginal = false) ?: return when {
            // Frases antigas suportadas sem o verbo "abrir".
            hasAny(text, "configuracoes", "configuracao", "ajustes") -> ParsedCommand(VoiceCommand.OPEN_SETTINGS)
            hasAny(text, "mapas", "mapa", "navegacao") -> ParsedCommand(VoiceCommand.OPEN_MAPS)
            hasAny(text, "navegador", "internet") -> ParsedCommand(VoiceCommand.OPEN_BROWSER)
            hasAny(text, "calculadora", "fazer calculo") -> ParsedCommand(VoiceCommand.OPEN_CALCULATOR)
            else -> ParsedCommand(VoiceCommand.UNKNOWN)
        }
        return when (target) {
            "configuracoes", "configuracao", "ajustes" -> ParsedCommand(VoiceCommand.OPEN_SETTINGS)
            "mapas", "mapa", "navegacao" -> ParsedCommand(VoiceCommand.OPEN_MAPS)
            "navegador", "internet", "google" -> ParsedCommand(VoiceCommand.OPEN_BROWSER)
            "calculadora" -> ParsedCommand(VoiceCommand.OPEN_CALCULATOR)
            else -> ParsedCommand(VoiceCommand.OPEN_APP, target)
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
