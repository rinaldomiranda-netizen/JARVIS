package br.com.jarvis.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandParserTest {
    @Test fun parsesBackCommand() {
        assertEquals(VoiceCommand.BACK, VoiceCommandParser.parse("Voltar"))
    }

    @Test fun parsesHomeWithAccents() {
        assertEquals(VoiceCommand.HOME, VoiceCommandParser.parse("Ir para a tela inicial"))
    }

    @Test fun parsesRecentApps() {
        assertEquals(VoiceCommand.RECENTS, VoiceCommandParser.parse("Mostrar aplicativos recentes"))
    }

    @Test fun parsesScrollDirections() {
        assertEquals(VoiceCommand.SCROLL_UP, VoiceCommandParser.parse("Rolar para cima"))
        assertEquals(VoiceCommand.SCROLL_DOWN, VoiceCommandParser.parse("Rolar para baixo"))
    }

    @Test fun rejectsUnknownCommand() {
        assertEquals(VoiceCommand.UNKNOWN, VoiceCommandParser.parse("Abrir meu banco"))
    }
}
