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
        assertTrue(CasaGeo.emCasa(false, 35.0, 20f, null))      // GPS com margem de 20 m
        assertFalse(CasaGeo.emCasa(false, 50.0, 10f, null))
        assertTrue(CasaGeo.emCasa(true, 50.0, 10f, null))       // estava em casa: ainda não saiu
        assertFalse(CasaGeo.emCasa(true, 150.0, 10f, null))
    }

    @Test fun wifiDeCasaVale() {
        assertTrue(CasaGeo.emCasa(false, null, null, true))
        assertTrue(CasaGeo.emCasa(false, 500.0, 10f, true))
        assertFalse(CasaGeo.emCasa(true, null, null, false))
        assertTrue(CasaGeo.emCasa(true, null, null, null))
    }
}
