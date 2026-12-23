package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CasaGeoTest {
    // Aracaju: ~0,0001° de latitude ≈ 11 m.
    private val lat = -10.9472; private val lon = -37.0731

    @Test fun distanciaEmMetros() {
        assertEquals(0.0, CasaGeo.distancia(lat, lon, lat, lon), 0.01)
        assertEquals(111.2, CasaGeo.distancia(lat, lon, lat + 0.001, lon), 1.0)
    }

    @Test fun entraPertoESaiLongeSemPiscar() {
        assertTrue(CasaGeo.emCasa(false, 15.0, 8f, null))
        assertTrue(CasaGeo.emCasa(false, 35.0, 20f, null))
        assertTrue(CasaGeo.emCasa(false, 70.0, 40f, null))      // dentro de casa, GPS com margem de 40 m
        assertFalse(CasaGeo.emCasa(false, 60.0, 10f, null))
        assertTrue(CasaGeo.emCasa(true, 100.0, 10f, null))      // estava em casa: ainda não saiu
        assertFalse(CasaGeo.emCasa(true, 150.0, 10f, null))
    }

    @Test fun wifiDeCasaAjudaSemGps() {
        assertTrue(CasaGeo.emCasa(false, null, null, true))
        assertFalse(CasaGeo.emCasa(true, null, null, false))
        assertTrue(CasaGeo.emCasa(true, null, null, null))
    }

    @Test fun gpsLongeVenceOWifiVelho() {
        // Defeito relatado: fora de casa e o painel ainda em Modo Casa porque o Wi-Fi tinha dito "em casa".
        assertFalse(CasaGeo.emCasa(true, 500.0, 10f, true))
        assertFalse(CasaGeo.emCasa(true, 2_000.0, 30f, true, idadeMs = 5_000))
        assertFalse(CasaGeo.emCasa(true, 500.0, 10f, true, naWifi = false))
        assertTrue(CasaGeo.emCasa(false, 120.0, 30f, true, naWifi = true))   // Wi-Fi de casa pegando na calçada
    }

    @Test fun posicaoVelhaOuFracaNaoPrendeEmCasa() {
        assertFalse(CasaGeo.emCasa(true, 3_000.0, 20f, null, idadeMs = 10 * 60_000))   // velha, mas bem longe
        assertTrue(CasaGeo.emCasa(true, 60.0, 20f, null, idadeMs = 10 * 60_000))       // velha e perto: mantém
        assertFalse(CasaGeo.emCasa(true, 1_500.0, 400f, null))                         // fraca, mas bem longe
    }

    @Test fun chegaLogoComGps() {
        assertTrue(CasaGeo.emCasa(false, 40.0, 25f, false, naWifi = false))   // sem Wi-Fi, GPS em casa: em casa
        assertTrue(CasaGeo.emCasa(false, 18.0, 60f, null))
    }
}
