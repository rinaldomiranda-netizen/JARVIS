package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteBuilderTest {
    @Test fun encodesDestinationForNavigation() {
        assertEquals("google.navigation:q=Pra%C3%A7a%20Fausto%20Cardoso&mode=d", RouteBuilder.googleNavigation("Praça Fausto Cardoso"))
        assertEquals("geo:0,0?q=Orla%20de%20Atalaia", RouteBuilder.genericGeo("Orla de Atalaia"))
    }

    @Test fun webDirectionsUsesRealOriginOnlyWhenKnown() {
        val withOrigin = RouteBuilder.webDirections("Centro", -10.9, -37.05)
        assertTrue(withOrigin.contains("origin=-10.900000,-37.050000"))
        val withoutOrigin = RouteBuilder.webDirections("Centro", null, null)
        assertTrue(!withoutOrigin.contains("origin="))
    }

    @Test fun describesCoordinatesWithAccuracy() {
        assertEquals("Latitude -10.911100 • Longitude -37.071700 • precisão aproximada de 12 m", RouteBuilder.describe(-10.9111, -37.0717, 12.4f))
    }
}
