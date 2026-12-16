package br.com.jarvis.assistant

import android.os.Build
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import br.com.jarvis.assistant.TestSupport.screenshot
import br.com.jarvis.assistant.TestSupport.waitUntil
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/** Captura de tela com MediaProjection: só começa depois do aviso do Android aceito e para quando pedido. */
@RunWith(AndroidJUnit4::class)
class ScreenCaptureTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()
    private val device = UiDevice.getInstance(TestSupport.instrumentation)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= 33) TestSupport.shell("pm grant ${TestSupport.context.packageName} android.permission.POST_NOTIFICATIONS")
        rule.runOnUiThread { JarvisSession.start() }
        waitUntil { JarvisSession.isActive }
    }

    @After
    fun tearDown() {
        ScreenCaptureService.stop(TestSupport.context)
        TestSupport.endSession()
    }

    @Test
    fun capturaAutorizadaFazOcrEPara() {
        rule.onNodeWithTag("btn_capture_auth").performScrollTo().performClick()
        // Aviso do sistema: em versões novas há a escolha "um app" ou "tela inteira".
        val single = device.wait(Until.findObject(By.text(Pattern.compile("(?i)(a single app|um único app|um app)"))), 4_000)
        if (single != null) {
            single.click()
            device.wait(Until.findObject(By.text(Pattern.compile("(?i)(entire screen|tela inteira)"))), 4_000)?.click()
        }
        val start = device.wait(Until.findObject(By.text(Pattern.compile("(?i)^(start now|start|iniciar agora|iniciar|começar agora|share screen|compartilhar tela)$"))), 10_000)
        screenshot("40_aviso_captura_android")
        assertTrue("botão de início da captura não encontrado no aviso do Android", start != null)
        start!!.click()
        // Em algumas versões há um segundo botão de confirmação.
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)^(start now|start|iniciar agora|iniciar)$"))), 2_000)?.click()

        assertTrue("captura não ficou ativa", waitUntil(20_000) { ScreenCaptureService.active.value })
        rule.waitForIdle()
        Thread.sleep(1500)
        screenshot("41_captura_ativa")

        val result = TestSupport.execute(VoiceCommand.READ_SCREEN_OCR, timeoutSec = 60)
        Log.i(TestSupport.TAG, "OCR por captura: ${result.message.take(300)}")
        assertTrue(result.message, result.success)
        val text = JarvisSession.ocrResult.value.uppercase()
        assertTrue("OCR não leu a tela do JARVIS: $text", listOf("MOBILE", "CONTROL", "SESS", "JARVIS", "J.A.R").any { text.contains(it) })

        ScreenCaptureService.stop(TestSupport.context)
        assertTrue("captura não parou", waitUntil(10_000) { !ScreenCaptureService.active.value })
    }
}
