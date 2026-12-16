package br.com.jarvis.assistant

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.TestSupport.screenshot
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Abertura e navegação pela tela principal, sessão e comandos digitados. */
@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun reset() {
        rule.runOnUiThread { JarvisSession.end(rule.activity) }
        rule.waitForIdle()
    }

    @Test
    fun telaAbreComIdentidadeVersaoESecoes() {
        rule.onNodeWithText("J.A.R.V.I.S.").assertExists()
        rule.onNodeWithText("v$APP_VERSION").assertExists()
        screenshot("10_tela_principal_topo")
        val sections = listOf(
            "SESSÃO", "COMANDOS", "CONTROLE DO CELULAR", "APLICATIVOS", "LEITURA DA TELA",
            "CÂMERA", "GPS E ROTAS", "PERMISSÕES", "REGISTRO DE AÇÕES", "MÓDULOS"
        )
        sections.forEachIndexed { i, title ->
            rule.onNodeWithText(title).performScrollTo().assertExists()
            rule.waitForIdle()
            if (i == 2 || i == 4 || i == 6 || i == 9) screenshot("11_secao_${i + 1}")
        }
    }

    @Test
    fun sessaoIniciaPausaRetomaEEncerra() {
        rule.onNodeWithTag("txt_session_state").performScrollTo()
        assertTrue(rule.tagText("txt_session_state").contains("SESSÃO ENCERRADA"))
        rule.onNodeWithTag("btn_session_pause").assertIsNotEnabled()
        rule.onNodeWithTag("btn_session_start").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { rule.tagText("txt_session_state").contains("SESSÃO ATIVA") }
        screenshot("12_sessao_ativa")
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
        fun run(text: String, expected: String) {
            rule.onNodeWithTag("input_command").performScrollTo().performTextClearance()
            rule.onNodeWithTag("input_command").performTextInput(text)
            rule.onNodeWithTag("btn_command_run").performScrollTo().performClick()
            // A resposta chega pelo mesmo caminho da voz; esperamos o texto real aparecer.
            val ok = runCatching { rule.waitUntil(8_000) { rule.tagText("txt_command_result").contains(expected) } }.isSuccess
            assertTrue("\"$text\" respondeu: ${rule.tagText("txt_command_result")}", ok)
        }
        rule.runOnUiThread { JarvisSession.end(context) }
        rule.waitForIdle()
        // Sem sessão, ações de controle ficam bloqueadas.
        run("voltar", "Inicie uma sessão")
        // Ajuda e comando desconhecido sempre respondem.
        run("ajuda", "Comandos disponíveis")
        run("fazer café", "Não reconheci")
        screenshot("13_comando_digitado")
    }

    @Test
    fun botoesDeControleExigemSessao() {
        rule.onNodeWithTag("btn_home").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_command_result").contains("Inicie uma sessão"))
        rule.onNodeWithTag("btn_tap_xy").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_command_result").contains("Inicie uma sessão"))
    }
}
