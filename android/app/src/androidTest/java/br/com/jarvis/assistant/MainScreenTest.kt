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
            // Estes testes conferem a tela clássica; o painel do tablet tem teste próprio abaixo.
            TabletHud.enabled = false
            JarvisSession.end(rule.activity)
            JarvisNav.go(Screen.INICIO)
        }
        rule.waitForIdle()
    }

    @Test
    fun painelDoTabletIgualAoComputador() {
        val tablet = rule.activity.resources.configuration.smallestScreenWidthDp >= 600
        rule.runOnUiThread { TabletHud.enabled = true; JarvisNav.go(Screen.INICIO) }
        rule.waitForIdle()
        // Tablet: o painel do computador. Celular: o holograma de pontos. Os dois são páginas do app com a mesma ponte.
        rule.onNodeWithTag("tablet_hud").assertExists()
        assertTrue("o painel holográfico não carregou", TestSupport.waitUntil(15_000) { TabletHud.loaded.value })
        Thread.sleep(2000)
        screenshot(if (tablet) "20_painel_tablet" else "20_holograma_celular")
        // O painel abre os módulos: Ajustes leva à tela de ajustes e "voltar" retorna ao painel.
        rule.runOnUiThread { JarvisNav.go(Screen.AJUSTES) }
        rule.waitForIdle()
        rule.runOnUiThread { JarvisNav.back() }
        rule.waitForIdle()
        assertTrue(JarvisNav.screen.value == Screen.INICIO)
        rule.onNodeWithTag("tablet_hud").assertExists()
        rule.runOnUiThread { TabletHud.enabled = false }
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
        listOf(Screen.CONTROLE, Screen.APPS, Screen.VISAO, Screen.LOCAL, Screen.ATUALIZACOES, Screen.AJUSTES, Screen.DESENVOLVEDOR, Screen.DIAGNOSTICO).forEach {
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
        // A sessão começa sozinha com o pedido; sem o serviço de acessibilidade, o JARVIS explica como ligar.
        // A sessão começa sozinha com o pedido. Sem o serviço de acessibilidade, o JARVIS explica como ligar
        // (e abre a tela Controle); com o serviço ligado (outros testes ligam), ele simplesmente volta.
        rule.onNodeWithTag("input_command").performTextClearance()
        rule.onNodeWithTag("input_command").performTextInput("voltar")
        rule.onNodeWithTag("btn_command_run").performClick()
        rule.waitUntil(8_000) { rule.tagText("txt_command_result").let { it.contains("controle do celular") || it.contains("Voltando") } }
        assertTrue(JarvisSession.isActive)
        assertFalse(rule.tagText("txt_command_result").contains("Inicie uma sessão"))
        rule.runOnUiThread { JarvisNav.go(Screen.INICIO) }
        rule.waitForIdle()
        send("ajuda", "Comandos disponíveis")
        // Sem a chave do Gemini, pergunta comum recebe aviso claro, e não "comando desconhecido".
        rule.runOnUiThread { JarvisSettings.deleteGeminiKey(context) }
        send("qual a capital da França", "Inteligência indisponível")
        assertFalse(rule.tagText("txt_command_result").contains("Não reconheci"))
        screenshot("16_comando_digitado")
    }

    @Test
    fun diagnosticoMostraOEstadoSemExporAChave() {
        rule.runOnUiThread { JarvisSettings.deleteGeminiKey(context); JarvisNav.go(Screen.MENU) }
        rule.waitForIdle()
        open(Screen.DIAGNOSTICO)
        assertTrue(rule.tagText("diag_ai").contains("falta a chave"))
        assertTrue(rule.tagText("diag_vault").contains("Nenhuma chave"))
        assertTrue(rule.tagText("diag_model").contains("gemini-3.8-flash"))
        rule.onNodeWithTag("diag_tts_model").performScrollTo()
        assertTrue(rule.tagText("diag_tts_model").contains("gemini-3.8-flash-tts"))
        assertTrue(rule.tagText("diag_voice").contains("Charon") || rule.tagText("diag_voice").contains("Android"))
        rule.onNodeWithTag("diag_stt").performScrollTo().assertExists()
        rule.onNodeWithTag("diag_error").performScrollTo().assertExists()
        rule.onNodeWithTag("btn_diag_test_chat").performScrollTo().assertIsNotEnabled()
        screenshot("17_diagnostico_sem_chave")
    }

    @Test
    fun vozPrincipalSemChaveAvisaENaoTrocaPelaDoAndroid() {
        rule.runOnUiThread {
            JarvisSettings.deleteGeminiKey(context)
            JarvisSettings.voice.value = "gemini:Charon"
            JarvisSettings.systemVoiceFallback.value = false
            JarvisNav.go(Screen.INICIO)
            JarvisSpeaker.speak(context, "Teste de voz.", force = true)
        }
        rule.waitForIdle()
        rule.waitUntil(5_000) { JarvisSpeaker.mainVoiceProblem.value != null }
        assertTrue(rule.tagText("txt_voice_problem").contains("indisponível"))
        assertTrue("não pode ter falado com a voz do Android", JarvisSpeaker.lastEngine.value.startsWith("nenhuma"))
        assertTrue(JarvisDiagnostics.voice.value.level == JarvisDiagnostics.Level.BAD)
        screenshot("18_voz_principal_indisponivel")
    }

    @Test
    fun botoesDeControleExigemSessao() {
        rule.runOnUiThread { JarvisSession.end(context); JarvisNav.go(Screen.CONTROLE) }
        rule.waitForIdle()
        // Pausada: os botões não agem.
        rule.runOnUiThread { JarvisSession.start(); JarvisSession.pause() }
        rule.waitForIdle()
        rule.onNodeWithTag("btn_home").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_command_result").contains("pausada"))
        // Encerrada: o toque do dono abre a sessão e, sem acessibilidade, diz como ligar o controle.
        rule.runOnUiThread { JarvisSession.end(context) }
        rule.waitForIdle()
        rule.onNodeWithTag("btn_tap_xy").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(JarvisSession.isActive)
        assertFalse(rule.tagText("txt_command_result").contains("Inicie uma sessão"))
        rule.runOnUiThread { JarvisSession.end(context) }
    }
}
