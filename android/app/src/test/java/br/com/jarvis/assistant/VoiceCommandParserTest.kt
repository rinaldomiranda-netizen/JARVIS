package br.com.jarvis.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandParserTest {
    private fun cmd(text: String) = VoiceCommandParser.parse(text).command
    private fun arg(text: String) = VoiceCommandParser.parse(text).argument

    @Test fun parsesBackCommand() {
        assertEquals(VoiceCommand.BACK, cmd("Voltar"))
    }

    @Test fun parsesHomeWithAccents() {
        assertEquals(VoiceCommand.HOME, cmd("Ir para a tela inicial"))
        assertEquals(VoiceCommand.HOME, cmd("Início"))
    }

    @Test fun parsesRecentApps() {
        assertEquals(VoiceCommand.RECENTS, cmd("Mostrar aplicativos recentes"))
    }

    @Test fun parsesScrollDirections() {
        assertEquals(VoiceCommand.SCROLL_UP, cmd("Rolar para cima"))
        assertEquals(VoiceCommand.SCROLL_DOWN, cmd("Rolar para baixo"))
        assertEquals(VoiceCommand.SCROLL_DOWN, cmd("descer a tela"))
    }

    @Test fun parsesSettingsCommandWithAccents() {
        assertEquals(VoiceCommand.OPEN_SETTINGS, cmd("Abrir configurações"))
    }

    @Test fun parsesMapsCommand() {
        assertEquals(VoiceCommand.OPEN_MAPS, cmd("Abrir mapas"))
    }

    @Test fun parsesNavigationWithCedilla() {
        assertEquals(VoiceCommand.OPEN_MAPS, cmd("Abrir navegação"))
    }

    @Test fun parsesBrowserCommand() {
        assertEquals(VoiceCommand.OPEN_BROWSER, cmd("Abrir navegador"))
    }

    @Test fun parsesCalculatorCommand() {
        assertEquals(VoiceCommand.OPEN_CALCULATOR, cmd("Abrir calculadora"))
    }

    @Test fun parsesOpenAnyAppWithName() {
        assertEquals(ParsedCommand(VoiceCommand.OPEN_APP, "whatsapp"), VoiceCommandParser.parse("Jarvis, abrir o WhatsApp"))
        assertEquals(ParsedCommand(VoiceCommand.OPEN_APP, "meu banco"), VoiceCommandParser.parse("Abrir meu banco"))
    }

    @Test fun parsesSwitchAndWhichApp() {
        assertEquals(VoiceCommand.SWITCH_APP, cmd("Voltar ao aplicativo anterior"))
        assertEquals(VoiceCommand.SWITCH_APP, cmd("alternar aplicativo"))
        assertEquals(VoiceCommand.WHICH_APP, cmd("Qual aplicativo está aberto?"))
    }

    @Test fun parsesScreenReading() {
        assertEquals(VoiceCommand.READ_SCREEN, cmd("Ler a tela"))
        assertEquals(VoiceCommand.READ_SCREEN_OCR, cmd("ler tela com OCR"))
    }

    @Test fun parsesTapWithTarget() {
        assertEquals(ParsedCommand(VoiceCommand.TAP_TEXT, "enviar"), VoiceCommandParser.parse("Tocar no botão Enviar"))
        assertEquals(ParsedCommand(VoiceCommand.TAP_TEXT, "configuracoes de rede"), VoiceCommandParser.parse("clique em Configurações de rede"))
    }

    @Test fun typingKeepsOriginalCaseAndAccents() {
        assertEquals(VoiceCommand.TYPE_TEXT, cmd("Digitar Olá, Marlene"))
        assertEquals("Olá, Marlene", arg("Digitar Olá, Marlene"))
    }

    @Test fun parsesLocationAndRoute() {
        assertEquals(VoiceCommand.MY_LOCATION, cmd("Onde estou?"))
        assertEquals(ParsedCommand(VoiceCommand.ROUTE_TO, "Shopping Jardins Aracaju"), VoiceCommandParser.parse("Rota para Shopping Jardins Aracaju"))
        assertEquals(VoiceCommand.ROUTE_TO, cmd("me leve até a praia de Atalaia"))
    }

    @Test fun parsesCameraAndSessionCommands() {
        assertEquals(VoiceCommand.CAMERA_ON, cmd("ligar câmera"))
        assertEquals(VoiceCommand.CAMERA_OFF, cmd("desligar a câmera"))
        assertEquals(VoiceCommand.PAUSE_SESSION, cmd("pausar"))
        assertEquals(VoiceCommand.RESUME_SESSION, cmd("retomar sessão"))
        assertEquals(VoiceCommand.END_SESSION, cmd("encerrar sessão"))
        assertEquals(VoiceCommand.HELP, cmd("ajuda"))
    }

    @Test fun parsesPhotoAndCamera() {
        // O pedido que falhou em 19/12: tem que virar foto mesmo com a frase longa.
        val p = VoiceCommandParser.parse("Jarvis, abre a câmera do celular para tirar foto")
        assertEquals(VoiceCommand.TAKE_PHOTO, p.command)
        assertEquals(true, p.strict)
        assertEquals(VoiceCommand.TAKE_PHOTO, cmd("tira uma foto"))
        assertEquals("frente", arg("tira uma selfie"))
        assertEquals(VoiceCommand.OPEN_CAMERA, cmd("abrir a câmera"))
        assertEquals(VoiceCommand.OPEN_CAMERA, cmd("abre a câmera do celular"))
        assertEquals(VoiceCommand.RECORD_VIDEO, cmd("gravar um vídeo"))
        assertEquals(VoiceCommand.CAMERA_ON, cmd("ligar câmera"))
        assertEquals(VoiceCommand.RESUME_SESSION, cmd("iniciar sessão"))
        assertEquals(VoiceCommand.RESUME_SESSION, cmd("ligar o controle"))
    }

    @Test fun parsesPhoneFunctions() {
        assertEquals(VoiceCommand.FLASH_ON, cmd("liga a lanterna"))
        assertEquals(VoiceCommand.FLASH_ON, cmd("Jarvis, acende a lanterna do celular"))
        assertEquals(VoiceCommand.FLASH_OFF, cmd("desliga a lanterna"))
        assertEquals(VoiceCommand.FLASH_OFF, cmd("apaga a lanterna"))
        assertEquals(VoiceCommand.VOLUME_UP, cmd("aumenta o volume"))
        assertEquals(VoiceCommand.VOLUME_DOWN, cmd("abaixa o volume"))
        assertEquals(VoiceCommand.VOLUME_MUTE, cmd("silenciar"))
        assertEquals(VoiceCommand.OPEN_WIFI, cmd("liga o wi-fi"))
        assertEquals(VoiceCommand.OPEN_BLUETOOTH, cmd("liga o bluetooth"))
        assertEquals(true, VoiceCommandParser.parse("Jarvis, por favor liga a lanterna pra mim").strict)
    }

    @Test fun rejectsUnknownCommand() {
        assertEquals(VoiceCommand.UNKNOWN, cmd("bom dia, como vai o tempo"))
        assertEquals(VoiceCommand.UNKNOWN, cmd("jarvis"))
        assertEquals(VoiceCommand.UNKNOWN, cmd("   "))
    }
}
