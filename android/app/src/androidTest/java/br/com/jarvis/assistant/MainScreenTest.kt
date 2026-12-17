package br.com.jarvis.assistant

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.TestSupport.screenshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Abertura, menu vertical, sessão e comandos digitados. */
@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun reset() {
        rule.runOnUiThread {
            JarvisSession.end(rule.activity)
            JarvisNav.go(Screen.INICIO)
        }
        rule.waitForIdle()
    }

    private fun open(screen: Screen) {
        // O botão de menu fica no cabeçalho de todas as telas, menos na própria tela do menu.
        if (JarvisNav.screen.value != Screen.MENU) rule.onNodeWithTag("btn_menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("menu_${screen.menu!!.id}").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_screen_title").contains(screen.title.uppercase()) || rule.tagText("txt_screen_title").contains(screen.title))
    }

    @Test
    fun telaAbreComIdentidadeEMenuVertical() {
        assertTrue(rule.tagText("txt_brand").contains("JARVIS"))
        rule.onNodeWithTag("input_command").assertExists()
        screenshot("10_inicio")
        rule.onNodeWithTag("btn_menu").performClick()
        rule.waitForIdle()
        screenshot("11_menu_vertical")
        listOf(Screen.CONTROLE, Screen.APPS, Screen.VISAO, Screen.LOCAL, Screen.ATUALIZACOES, Screen.AJUSTES, Screen.DESENVOLVEDOR).forEach {
            rule.onNodeWithTag("menu_${it.menu!!.id}").performScrollTo().assertExists()
        }
        open(Screen.AJUSTES)
        screenshot("12_ajustes")
        open(Screen.DESENVOLVEDOR)
        rule.onNodeWithTag("input_dev_password").assertExists()
        // A senha inicial nunca aparece na tela como dica.
        assertFalse(rule.tagText("input_dev_password").contains("1234"))
        screenshot("13_desenvolvedor_bloqueado")
    }

    @Test
    fun desenvolvedorPedeSenhaEAceitaAInicial() {
        rule.runOnUiThread { JarvisNav.go(Screen.DESENVOLVEDOR) }
        rule.waitForIdle()
        rule.onNodeWithTag("input_dev_password").performTextInput("0000")
        rule.onNodeWithTag("btn_dev_login").performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_dev_message").contains("Senha incorreta"))
        rule.onNodeWithTag("input_dev_password").performTextInput("1234")
        rule.onNodeWithTag("btn_dev_login").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("txt_gemini_state").assertExists()
        rule.onNodeWithTag("input_gemini_key").assertExists()
        screenshot("14_desenvolvedor_aberto")
        rule.onNodeWithTag("btn_dev_logout").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("input_dev_password").assertExists()
    }

    @Test
    fun sessaoIniciaPausaRetomaEEncerra() {
        rule.runOnUiThread { JarvisNav.go(Screen.CONTROLE) }
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_session_state").contains("SESSÃO ENCERRADA"))
        rule.onNodeWithTag("btn_session_pause").assertIsNotEnabled()
        rule.onNodeWithTag("btn_session_start").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { rule.tagText("txt_session_state").contains("SESSÃO ATIVA") }
        screenshot("15_sessao_ativa")
        rule.onNodeWithTag("btn_session_pause").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.tagText("txt_session_state").contains("SESSÃO PAUSADA") }
        rule.onNodeWithTag("btn_session_resume").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.tagText("txt_session_state").contains("SESSÃO ATIVA") }
        rule.onNodeWithTag("btn_session_end").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.tagText("txt_session_state").contains("SESSÃO ENCERRADA") }
        assertTrue(rule.tagText("txt_feedback").contains("apagados"))
    }

    @Test
    fun comandosDigitadosRespondemDeVerdade() {
        fun send(text: String, expected: String) {
            rule.onNodeWithTag("input_command").performTextClearance()
            rule.onNodeWithTag("input_command").performTextInput(text)
            rule.onNodeWithTag("btn_command_run").performClick()
            val ok = runCatching { rule.waitUntil(8_000) { rule.tagText("txt_command_result").contains(expected) } }.isSuccess
            assertTrue("\"$text\" respondeu: ${rule.tagText("txt_command_result")}", ok)
        }
        rule.runOnUiThread { JarvisSession.end(context) }
        rule.waitForIdle()
        send("voltar", "Inicie uma sessão")
        send("ajuda", "Comandos disponíveis")
        send("fazer café", "Não reconheci")
        screenshot("16_comando_digitado")
    }

    @Test
    fun botoesDeControleExigemSessao() {
        rule.runOnUiThread { JarvisNav.go(Screen.CONTROLE) }
        rule.waitForIdle()
        rule.onNodeWithTag("btn_home").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_command_result").contains("Inicie uma sessão"))
        rule.onNodeWithTag("btn_tap_xy").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_command_result").contains("Inicie uma sessão"))
    }
}
