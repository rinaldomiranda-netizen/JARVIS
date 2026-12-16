package br.com.jarvis.assistant

enum class VoiceCommand { BACK, HOME, RECENTS, SCROLL_UP, SCROLL_DOWN, UNKNOWN }

object VoiceCommandParser {
    fun parse(raw: String): VoiceCommand {
        val normalized = raw.trim().lowercase()
            .replace("á", "a").replace("à", "a").replace("ã", "a")
            .replace("é", "e").replace("ê", "e")
            .replace("í", "i").replace("ó", "o").replace("ô", "o")
            .replace("õ", "o").replace("ú", "u")
        return when {
            normalized.contains("voltar") -> VoiceCommand.BACK
            normalized.contains("inicio") || normalized.contains("tela inicial") -> VoiceCommand.HOME
            normalized.contains("recentes") -> VoiceCommand.RECENTS
            normalized.contains("rolar para cima") -> VoiceCommand.SCROLL_UP
            normalized.contains("rolar para baixo") -> VoiceCommand.SCROLL_DOWN
            else -> VoiceCommand.UNKNOWN
        }
    }
}
