package br.com.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.jarvis.assistant.TestSupport.screenshot
import br.com.jarvis.assistant.core.Lugar
import br.com.jarvis.assistant.core.Navegacao
import br.com.jarvis.assistant.core.Ponto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** GPS: abre a navegação com uma rota de Aracaju, simula o carro andando, mapa e câmera. */
@RunWith(AndroidJUnit4::class)
class GpsTest {
    @get:Rule val permissoes = ShellGrantRule(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION)

    private val rotaJson = """{"features":[{"geometry":{"coordinates":[[-37.0500,-10.9500],[-37.0500,-10.9475],[-37.0500,-10.9450],[-37.0475,-10.9450],[-37.0470,-10.9450]]},
     "properties":{"summary":{"distance":880.0,"duration":120.0},"segments":[{"steps":[
        {"type":11,"instruction":"","name":"Rua A","distance":550.0,"duration":70.0,"way_points":[0,2]},
        {"type":1,"instruction":"","name":"Av. Santos Dumont","distance":330.0,"duration":50.0,"way_points":[2,4]},
        {"type":10,"instruction":"","name":"-","distance":0.0,"duration":0.0,"way_points":[4,4]}]}]}}]}"""

    @Test
    fun navegacaoComMapaECameraNaoTrava() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("o modelo de reconhecimento da câmera não carregou", VisaoEstrada.prepararDetector(ctx))
        val bmp = android.graphics.Bitmap.createBitmap(320, 240, android.graphics.Bitmap.Config.ARGB_8888)
        Log.i(TestSupport.TAG, "Reconhecidos numa imagem vazia: ${VisaoEstrada.reconhecer(ctx, bmp)}")

        val rota = Navegacao.lerRota(rotaJson)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            NavegacaoGps.modoCamera.value = false
            NavegacaoGps.navegarParaTeste(rota, Lugar("Mosqueiro", "Aracaju", rota.pontos.last(), null))
        }
        val cena = ActivityScenario.launch<NavegacaoActivity>(Intent(ctx, NavegacaoActivity::class.java))
        // carro andando para o norte a 36 km/h
        for (i in 0 until 8) {
            val p = Ponto(-10.9500 + i * 0.00009, -37.0500)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { NavegacaoGps.atualizar(ctx, p, 10f, 0f) }
            Thread.sleep(1000)
        }
        assertEquals(NavegacaoGps.Fase.NAVEGANDO, NavegacaoGps.fase.value)
        assertTrue((NavegacaoGps.percorridoAgora() ?: 0.0) > 50)
        Thread.sleep(4000) // mapa carregando da internet
        screenshot("40_gps_mapa")

        InstrumentationRegistry.getInstrumentation().runOnMainSync { NavegacaoGps.modoCamera.value = true }
        for (i in 8 until 14) {
            val p = Ponto(-10.9500 + i * 0.00009, -37.0500)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { NavegacaoGps.atualizar(ctx, p, 10f, 0f) }
            Thread.sleep(1000)
        }
        screenshot("41_gps_camera")
        Log.i(TestSupport.TAG, "GPS câmera: estado='${VisaoEstrada.estado.value}' vistos=${VisaoEstrada.vistos.value.size} calibrado=${SensorRumo.calibrado}")
        assertTrue("erro no reconhecimento: ${VisaoEstrada.estado.value}", !VisaoEstrada.estado.value.contains("indisponível"))

        InstrumentationRegistry.getInstrumentation().runOnMainSync { NavegacaoGps.encerrar(ctx) }
        Thread.sleep(1500)
        cena.close()
        assertEquals(NavegacaoGps.Fase.PARADO, NavegacaoGps.fase.value)
    }
}
