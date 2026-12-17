package br.com.jarvis.assistant

import android.Manifest
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.jarvis.assistant.TestSupport.screenshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** Câmera real do emulador (cena virtual): liga, recebe quadros, desliga e para de receber. */
@RunWith(AndroidJUnit4::class)
class CameraTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(ShellGrantRule(Manifest.permission.CAMERA)).around(compose)

    private fun frames(): Int = Regex("(\\d+)").find(compose.tagText("txt_camera_frames"))?.value?.toInt() ?: -1

    @Test
    fun cameraLigaAnalisaQuadrosEDesliga() {
        compose.runOnUiThread { JarvisNav.go(Screen.VISAO) }
        compose.waitForIdle()
        compose.onNodeWithTag("btn_camera_toggle").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.tagText("txt_camera_state").contains("LIGADA") && !compose.tagText("txt_camera_state").contains("DESLIGADA") }
        val ok = runCatching { compose.waitUntil(60_000) { frames() > 5 } }.isSuccess
        if (!ok) {
            val cm = TestSupport.context.getSystemService(android.hardware.camera2.CameraManager::class.java)
            Log.i(TestSupport.TAG, "Câmeras do Android: ${cm.cameraIdList.joinToString()} | estado=${compose.tagText("txt_camera_state")} | quadros=${frames()} | erros=${compose.onAllNodesWithTagCount("txt_camera_error")}")
            if (compose.onAllNodesWithTagCount("txt_camera_error") > 0) Log.i(TestSupport.TAG, compose.tagText("txt_camera_error"))
            Log.i(TestSupport.TAG, TestSupport.shell("dumpsys media.camera").take(2500))
            screenshot("20_camera_sem_quadros")
        }
        assertTrue("a câmera não entregou quadros", ok)
        compose.onNodeWithTag("camera_preview").performScrollTo()
        compose.waitForIdle()
        screenshot("20_camera_ligada")
        Log.i(TestSupport.TAG, "Quadros analisados: ${frames()} | ${compose.tagText("txt_camera_text")}")

        compose.onNodeWithTag("btn_camera_toggle").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.tagText("txt_camera_state").contains("DESLIGADA") }
        compose.waitForIdle()
        Thread.sleep(1500)
        val stopped = frames()
        Thread.sleep(2500)
        compose.waitForIdle()
        assertEquals("a câmera continuou enviando quadros depois de desligada", stopped, frames())
        assertTrue(compose.onAllNodesWithTagCount("txt_camera_error") == 0)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagCount(tag: String): Int =
    onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size
