package br.com.jarvis.assistant.core

import java.net.URLEncoder
import java.util.Locale

/** Monta endereços de rota para aplicativos de mapas a partir de dados reais informados pelo usuário. */
object RouteBuilder {
    private fun encode(value: String): String = URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    fun googleNavigation(destination: String): String = "google.navigation:q=${encode(destination)}&mode=d"

    fun genericGeo(destination: String): String = "geo:0,0?q=${encode(destination)}"

    fun webDirections(destination: String, originLat: Double?, originLon: Double?): String {
        val origin = if (originLat != null && originLon != null) "&origin=${formatCoordinate(originLat)},${formatCoordinate(originLon)}" else ""
        return "https://www.google.com/maps/dir/?api=1$origin&destination=${encode(destination)}&travelmode=driving"
    }

    fun positionGeo(lat: Double, lon: Double): String =
        "geo:${formatCoordinate(lat)},${formatCoordinate(lon)}?q=${formatCoordinate(lat)},${formatCoordinate(lon)}(Minha%20posi%C3%A7%C3%A3o)"

    fun formatCoordinate(value: Double): String = String.format(Locale.US, "%.6f", value)

    fun describe(lat: Double, lon: Double, accuracyMeters: Float?): String {
        val acc = accuracyMeters?.let { " • precisão aproximada de ${it.toInt()} m" } ?: ""
        return "Latitude ${formatCoordinate(lat)} • Longitude ${formatCoordinate(lon)}$acc"
    }
}
