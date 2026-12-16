package br.com.jarvis.assistant

enum class VoiceCommand {
    BACK, HOME, RECENTS, SCROLL_UP, SCROLL_DOWN,
    OPEN_SETTINGS, OPEN_MAPS, OPEN_BROWSER, OPEN_CALCULATOR,
    UNKNOWN
}

object VoiceCommandParser {
    fun parse(raw: String): VoiceCommand {
        val normalized = raw.trim().lowercase()
            .replace("á", "a").replace("à", "a").replace("ã", "a")
            .replace("é", "e").replace("ê", "e")
            .replace("í", "i").replace("ó", "o").replace("ô", "o")
            .replace("õ", "o").replace("ú", "u").replace("ç", "c")

        return when {
            normalized.contains("rolar para cima") -> VoiceCommand.SCROLL_UP
            normalized.contains("rolar para baixo") -> VoiceCommand.SCROLL_DOWN
            normalized.contains("recentes") -> VoiceCommand.RECENTS
            normalized.contains("voltar") -> VoiceCommand.BACK
            normalized.contains("inicio") || normalized.contains("tela inicial") -> VoiceCommand.HOME
            normalized.contains("configuracoes") || normalized.contains("configuracao") ||
                normalized.contains("abrir ajustes") -> VoiceCommand.OPEN_SETTINGS
            normalized.contains("mapas") || normalized.contains("abrir mapa") ||
                normalized.contains("navegacao") -> VoiceCommand.OPEN_MAPS
            normalized.contains("navegador") || normalized.contains("internet") ||
                normalized.contains("abrir google") -> VoiceCommand.OPEN_BROWSER
            normalized.contains("calculadora") || normalized.contains("fazer calculo") ->
                VoiceCommand.OPEN_CALCULATOR
            else -> VoiceCommand.UNKNOWN
        }
    }
}
