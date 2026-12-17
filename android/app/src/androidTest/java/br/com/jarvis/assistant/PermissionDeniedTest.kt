package br.com.jarvis.assistant

import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.TestSupport.screenshot
import br.com.jarvis.assistant.TestSupport.waitUntil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * Roda antes dos demais testes, com as permissões revogadas pelo pipeline:
 * confere que o JARVIS pede a permissão ao Android e trata a recusa sem inventar resultados.
 */
@RunWith(AndroidJUnit4::class)
class PermissionDeniedTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()
    private val device = TestSupport.device()

    @Test
    fun recursosSemPermissaoFicamBloqueadosEPedemAutorizacao() {
        // GPS sem permissão: não há posição.
        TestSupport.onMain { LocationController.request(context) { } }
        assertEquals(LocationController.Kind.NO_PERMISSION, LocationController.status.value.kind)
        assertFalse(LocationController.status.value.hasPosition)

        // Microfone sem permissão: a voz não abre.
        rule.runOnUiThread { JarvisSession.start() }
        waitUntil { JarvisSession.isActive }
        TestSupport.onMain { JarvisVoice.listen(context) { } }
        assertEquals(JarvisVoice.State.ERROR, JarvisVoice.state.value)
        assertTrue(JarvisVoice.message.value.contains("microfone", ignoreCase = true))
        rule.runOnUiThread { JarvisSession.end(context) }

        // Câmera: o botão abre o pedido do Android; recusamos e a câmera continua desligada.
        TestSupport.dismissSystemErrorDialogs()
        rule.runOnUiThread { JarvisNav.go(Screen.VISAO) }
        rule.waitForIdle()
        rule.onNodeWithTag("btn_camera_toggle").performScrollTo().performClick()
        TestSupport.dismissSystemErrorDialogs()
        val deny = device.wait(Until.findObject(By.text(Pattern.compile("(?i)^(don.t allow|deny|não permitir|negar)$"))), 10_000)
        screenshot("50_pedido_permissao_camera")
        if (deny == null) TestSupport.dumpHierarchy("permissao")
        assertTrue("o pedido de permissão do Android não apareceu", deny != null)
        deny!!.click()
        rule.waitForIdle()
        assertTrue(rule.tagText("txt_camera_state").contains("DESLIGADA"))
        Log.i(TestSupport.TAG, "Câmera recusada tratada: ${rule.tagText("txt_camera_state")}")
        screenshot("51_camera_recusada")
    }
}
