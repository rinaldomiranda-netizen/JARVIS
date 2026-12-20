package br.com.jarvis.assistant.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Regras do Modo Casa: distância até a casa gravada e quando entrar/sair (com folga para o GPS não piscar). */
object CasaGeo {
    const val ENTRA_M = 25.0      // chegou: até ~20 m da casa (com a margem do GPS)
    const val SAI_M = 80.0        // saiu: mais de 80 m (evita ficar entrando e saindo por erro do GPS)

    fun distancia(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    /**
     * [dist] = metros até a casa (null = sem posição); [precisao] = margem do GPS; [wifiCasa] = o celular está no
     * Wi-Fi de casa (mesma internet do computador), null = sem notícia.
     */
    fun emCasa(anterior: Boolean, dist: Double?, precisao: Float?, wifiCasa: Boolean?): Boolean {
        if (wifiCasa == true) return true
        if (dist == null) return if (wifiCasa == false) false else anterior
        val margem = (precisao ?: 0f).toDouble().coerceAtMost(40.0)
        if (dist <= ENTRA_M || dist - margem <= 20.0) return true
        if (dist > SAI_M) return false
        return anterior
    }
}
