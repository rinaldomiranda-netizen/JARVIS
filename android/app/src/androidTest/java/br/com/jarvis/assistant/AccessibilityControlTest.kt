package br.com.jarvis.assistant

import android.os.Build
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.TestSupport.onMain
import br.com.jarvis.assistant.TestSupport.screenshot
import br.com.jarvis.assistant.TestSupport.waitUntil
import br.com.jarvis.assistant.core.SessionState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Controle real do Android pelo serviço de acessibilidade do JARVIS. */
@RunWith(AndroidJUnit4::class)
class AccessibilityControlTest {
    private lateinit var service: JarvisAccessibilityService
    private val device: UiDevice = TestSupport.device()

    @Before
    fun setUp() {
        service = TestSupport.enableAccessibility()
        TestSupport.startSession()
    }

    @After
    fun tearDown() {
        TestSupport.endSession()
    }

    @Test
    fun controleFlutuanteMostraPausaRetomaEncerra() {
        assertTrue("controle flutuante não apareceu", waitUntil { JarvisAccessibilityService.overlayVisible.value })
        assertTrue(waitUntil { onMain { service.overlayHeaderText() }.contains("CONTROLE ATIVO") })
        screenshot("01_controle_flutuante_ativo")

        onMain { service.clickOverlayButtonForTest("pause") }
        assertTrue(waitUntil { JarvisSession.state.value == SessionState.PAUSED })
        assertTrue(waitUntil { onMain { service.overlayHeaderText() }.contains("PAUSADA") })
        // Com a sessão pausada nenhuma ação é executada.
        assertFalse(onMain { service.goHome() })
        assertFalse(TestSupport.execute(VoiceCommand.BACK).success)
        screenshot("02_controle_flutuante_pausado")

        onMain { service.clickOverlayButtonForTest("pause") }
        assertTrue(waitUntil { JarvisSession.state.value == SessionState.ACTIVE })

        onMain { service.clickOverlayButtonForTest("end") }
        assertTrue(waitUntil { JarvisSession.state.value == SessionState.INACTIVE })
        assertTrue("controle flutuante não sumiu", waitUntil { !JarvisAccessibilityService.overlayVisible.value })
        assertTrue(JarvisSession.actions.isEmpty())
    }

    @Test
    fun navegacaoGlobalAbreAlternaEIdentificaApps() {
        val home = TestSupport.homePackage()
        assertNotNull(home)

        TestSupport.dismissSystemErrorDialogs()
        assertTrue(onMain { service.goHome() })
        TestSupport.dismissSystemErrorDialogs()
        assertTrue("não foi para a tela inicial", TestSupport.waitForHome(home!!))

        val settings = TestSupport.execute(VoiceCommand.OPEN_SETTINGS)
        assertTrue(settings.message, settings.success)
        assertTrue("Configurações não abriram", device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10_000))
        assertTrue("app em primeiro plano não identificado",
            waitUntil { JarvisSession.activeAppPackage.value == "com.android.settings" })
        screenshot("03_configuracoes_abertas_por_comando")

        val reading = onMain { service.readScreen() }
        assertFalse("leitura vazia nas Configurações", reading.isEmpty)
        assertTrue(reading.summary().startsWith("Identifiquei"))
        Log.i(TestSupport.TAG, "Leitura das Configurações: ${reading.summary()}")

        assertTrue("rolagem recusada nas Configurações", onMain { service.scrollScreen(false) })
        device.waitForIdle()
        screenshot("04_configuracoes_rolada")

        val which = TestSupport.execute(VoiceCommand.WHICH_APP)
        assertTrue(which.message, which.success)

        assertTrue(onMain { service.openRecents() })
        device.waitForIdle()
        SystemClockSleep.sleep(1500)
        screenshot("05_recentes")
        assertTrue(onMain { service.goHome() })
        assertTrue("não voltou para a tela inicial", TestSupport.waitForHome(home))

        // Abre o JARVIS e alterna de volta para as Configurações.
        TestSupport.launchJarvis()
        assertTrue(device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 10_000))
        assertTrue(waitUntil { JarvisSession.activeAppPackage.value == context.packageName })
        val switched = TestSupport.execute(VoiceCommand.SWITCH_APP)
        assertTrue(switched.message, switched.success)
        assertTrue("não alternou para as Configurações", device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10_000))

        assertTrue(onMain { service.goBack() })
        device.waitForIdle()

        // Abrir app pelo nome mostrado no aparelho.
        val label = AppCatalog.label(context, "com.android.settings")
        val opened = TestSupport.execute(VoiceCommand.OPEN_APP, label)
        assertTrue(opened.message, opened.success)
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10_000))

        val missing = TestSupport.execute(VoiceCommand.OPEN_APP, "aplicativo que nao existe xyz")
        assertFalse(missing.success)
        assertTrue(missing.message.contains("Não encontrei"))
        onMain { service.goHome() }
    }

    @Test
    fun tocaDigitaLeRolaEProtegeSenha() {
        ActivityScenario.launch(FixtureActivity::class.java).use { scenario ->
            TestSupport.dismissSystemErrorDialogs()
            if (!device.wait(Until.hasObject(By.text("Incrementar")), 20_000)) TestSupport.dumpHierarchy("fixture")
            assertTrue("a tela de teste não apareceu", device.hasObject(By.text("Incrementar")))
            device.waitForIdle()
            TestSupport.dismissSystemErrorDialogs()

            // Leitura da tela: botões e campos aparecem; o conteúdo da senha nunca.
            val reading = onMain { service.readScreen() }
            val text = reading.asText(10_000)
            Log.i(TestSupport.TAG, "Leitura da tela de teste: ${reading.summary()}")
            assertTrue(text.contains("Incrementar"))
            assertTrue(text.contains("JARVIS OCR TESTE"))
            assertFalse("a senha apareceu na leitura", text.contains("segredo123"))
            assertTrue(reading.protectedFields >= 1)
            assertFalse(JarvisSession.screenReadResult.value.contains("segredo123"))
            screenshot("06_tela_de_teste_lida")

            // Toque pelo texto do botão.
            assertTrue(onMain { service.clickByLabel("Incrementar") })
            assertTrue(waitUntil { counter(scenario) == 1 })

            // Toque por coordenadas reais da tela.
            val center = IntArray(2)
            scenario.onActivity {
                val loc = IntArray(2)
                it.incrementButton.getLocationOnScreen(loc)
                center[0] = loc[0] + it.incrementButton.width / 2
                center[1] = loc[1] + it.incrementButton.height / 2
            }
            val done = CountDownLatch(1)
            val ok = AtomicBoolean(false)
            onMain { service.tap(center[0].toFloat(), center[1].toFloat()) { r -> ok.set(r); done.countDown() } }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertTrue("gesto de toque cancelado", ok.get())
            assertTrue(waitUntil { counter(scenario) == 2 })
            // Coordenada fora da tela é recusada.
            assertFalse(onMain { service.tap(-5f, 99_999f) })

            // Digitação em campo comum.
            scenario.onActivity { it.nameField.requestFocus() }
            SystemClockSleep.sleep(500)
            assertTrue(onMain { service.typeIntoFocusedField("Olá JARVIS") })
            assertTrue(waitUntil { field(scenario, password = false) == "Olá JARVIS" })

            // Campo de senha: o JARVIS se recusa a digitar.
            scenario.onActivity { it.passwordField.requestFocus() }
            SystemClockSleep.sleep(500)
            assertFalse(onMain { service.typeIntoFocusedField("invasao") })
            assertEquals("segredo123", field(scenario, password = true))
            scenario.onActivity { it.passwordField.clearFocus(); it.scroll.requestFocus() }
            screenshot("07_digitacao_e_senha_protegida")

            // OCR pela captura da acessibilidade (Android 11+), sem MediaProjection.
            if (Build.VERSION.SDK_INT >= 30) {
                scenario.onActivity { it.scroll.scrollTo(0, 0) }
                SystemClockSleep.sleep(500)
                val ocrDone = CountDownLatch(1)
                val ocrText = AtomicReference("")
                val ocrOk = AtomicBoolean(false)
                onMain { service.ocrScreen { s, t -> ocrOk.set(s); ocrText.set(t); ocrDone.countDown() } }
                assertTrue("OCR não respondeu", ocrDone.await(60, TimeUnit.SECONDS))
                Log.i(TestSupport.TAG, "OCR acessibilidade: ${ocrText.get().take(300)}")
                assertTrue(ocrText.get(), ocrOk.get())
                assertTrue("OCR não leu o título", ocrText.get().contains("JARVIS", ignoreCase = true))
            }

            // Rolagem para baixo e para cima.
            scenario.onActivity { it.scroll.scrollTo(0, 0) }
            SystemClockSleep.sleep(300)
            assertTrue(onMain { service.scrollScreen(false) })
            assertTrue("não rolou para baixo", waitUntil { scrollY(scenario) > 0 })
            val after = scrollY(scenario)
            assertTrue(onMain { service.scrollScreen(true) })
            assertTrue("não rolou para cima", waitUntil { scrollY(scenario) < after })

            // Rolagem por gesto em coordenadas: o conteúdo desce na tela.
            val before = scrollY(scenario)
            val gestureDone = CountDownLatch(1)
            onMain { service.scroll(center[0].toFloat(), center[1].toFloat(), directionUp = false) { gestureDone.countDown() } }
            assertTrue(gestureDone.await(10, TimeUnit.SECONDS))
            assertTrue("gesto de rolagem não moveu a lista", waitUntil { scrollY(scenario) > before })
            screenshot("08_rolagem")

            // Voltar fecha a tela de teste.
            assertTrue(onMain { service.goBack() })
            assertTrue(waitUntil { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED || !device.hasObject(By.text("Incrementar")) })
        }
    }

    @Test
    fun semSessaoNadaEExecutado() {
        TestSupport.endSession()
        assertFalse(onMain { service.goHome() })
        assertFalse(onMain { service.tap(100f, 100f) })
        assertFalse(onMain { service.typeIntoFocusedField("teste") })
        assertTrue(onMain { service.readScreen() }.isEmpty)
        // Pedido do dono abre a sessão sozinho; com a sessão PAUSADA, nada é executado.
        onMain { JarvisSession.start(); JarvisSession.pause() }
        val back = TestSupport.execute(VoiceCommand.BACK)
        assertFalse(back.success)
        assertTrue(back.message.contains("pausada"))
        TestSupport.endSession()
        // Ajuda continua disponível.
        assertTrue(TestSupport.execute(VoiceCommand.HELP).success)
        assertFalse(JarvisAccessibilityService.overlayVisible.value)
    }

    private fun counter(s: ActivityScenario<FixtureActivity>): Int { var c = -1; s.onActivity { c = it.counter }; return c }
    private fun scrollY(s: ActivityScenario<FixtureActivity>): Int { var y = -1; s.onActivity { y = it.scroll.scrollY }; return y }
    private fun field(s: ActivityScenario<FixtureActivity>, password: Boolean): String {
        var t = ""; s.onActivity { t = (if (password) it.passwordField else it.nameField).text.toString() }; return t
    }
}

object SystemClockSleep {
    fun sleep(ms: Long) = android.os.SystemClock.sleep(ms)
}
