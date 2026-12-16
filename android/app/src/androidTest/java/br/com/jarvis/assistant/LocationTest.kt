package br.com.jarvis.assistant

import android.Manifest
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.TestSupport.shell
import br.com.jarvis.assistant.TestSupport.waitUntil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * GPS do emulador. A posição de teste (centro de Salvador) é injetada no GPS do emulador pelo
 * pipeline com "adb emu geo fix"; o app apenas lê o que o Android informa.
 */
@RunWith(AndroidJUnit4::class)
class LocationTest {
    @get:Rule
    val perms = ShellGrantRule(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @After
    fun restore() { shell("cmd location set-location-enabled true") }

    /** Pedido feito com o JARVIS na tela, como o dono faz; o Android só entrega posição a apps em primeiro plano. */
    private fun request(): LocationController.Status {
        if (TestSupport.foregroundPackage() != context.packageName) {
            TestSupport.launchJarvis()
            waitUntil(10_000) { TestSupport.foregroundPackage() == context.packageName }
        }
        TestSupport.instrumentation.runOnMainSync { LocationController.request(context) { } }
        waitUntil(60_000, 500) { LocationController.status.value.kind != LocationController.Kind.SEARCHING }
        return LocationController.status.value
    }

    @Test
    fun obtemPosicaoRealInformadaPeloGps() {
        shell("cmd location set-location-enabled true")
        Thread.sleep(1500)
        var status = request()
        if (!status.hasPosition) { Thread.sleep(5000); status = request() }
        Log.i(TestSupport.TAG, "Localização: ${status.kind} ${status.message}")
        if (!status.hasPosition) Log.i(TestSupport.TAG, shell("dumpsys location").lines().filter { it.contains("ast location", true) || it.contains("gps", true) }.take(40).joinToString("\n"))
        assertTrue(status.message, status.hasPosition)
        assertEquals(-12.9714, status.latitude!!, 0.01)
        assertEquals(-38.5014, status.longitude!!, 0.01)
    }

    @Test
    fun gpsDesligadoEInformadoSemInventarPosicao() {
        shell("cmd location set-location-enabled false")
        assertTrue(waitUntil(5_000) { !LocationController.isEnabled(context) })
        val status = request()
        assertEquals(LocationController.Kind.DISABLED, status.kind)
        assertTrue(!status.hasPosition)
    }

    @Test
    fun rotaAbreAppDeMapasOuNavegadorSeExistir() {
        val pm = context.packageManager
        val canGeo = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=Salvador")).resolveActivity(pm) != null
        val canWeb = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/maps")).resolveActivity(pm) != null
        val result = TestSupport.onMain { CommandExecutor(context).openRoute("Farol da Barra, Salvador") }
        Log.i(TestSupport.TAG, "Rota: geo=$canGeo web=$canWeb -> $result")
        assertEquals(canGeo || canWeb, result.success)
        TestSupport.screenshot("30_rota")
        if (result.success) {
            Thread.sleep(3000)
            TestSupport.screenshot("31_rota_aberta")
            shell("input keyevent KEYCODE_HOME")
        }
    }
}
