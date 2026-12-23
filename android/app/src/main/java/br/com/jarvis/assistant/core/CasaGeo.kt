package br.com.jarvis.assistant.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Regras do Modo Casa: distância até a casa gravada e quando entrar/sair (com folga para o GPS não piscar). */
object CasaGeo {
    const val ENTRA_M = 40.0      // chegou: até ~40 m da casa (dentro de casa o GPS erra 20–50 m)
    const val SAI_M = 120.0       // saiu: mais de 120 m (evita ficar entrando e saindo por erro do GPS)

    fun distancia(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    const val POSICAO_VELHA_MS = 120_000L   // posição com mais de 2 min não decide sozinha
    const val PRECISAO_RUIM_M = 150f        // margem maior que isso: GPS fraco, não decide sozinho
    const val WIFI_ALCANCE_M = 200.0        // o Wi-Fi de casa pode pegar na calçada, não na outra rua

    /**
     * Decide se está em casa. O GPS manda: o Wi-Fi de casa só ajuda quando o GPS está perto de casa ou sem sinal.
     * [dist] = metros até a casa (null = sem posição); [precisao] = margem do GPS; [idadeMs] = idade da posição;
     * [wifiCasa] = o computador viu o celular na internet de casa há pouco (null = sem notícia recente);
     * [naWifi] = o celular está ligado em algum Wi-Fi agora (false = só dados móveis, então não está no Wi-Fi de casa).
     */
    fun emCasa(anterior: Boolean, dist: Double?, precisao: Float?, wifiCasa: Boolean?, idadeMs: Long? = 0L, naWifi: Boolean? = null): Boolean {
        val wifiSim = wifiCasa == true && naWifi != false
        val wifiNao = wifiCasa == false || naWifi == false
        val posicaoBoa = dist != null && (precisao ?: 0f) <= PRECISAO_RUIM_M && (idadeMs ?: 0L) <= POSICAO_VELHA_MS
        if (posicaoBoa) {
            val d = dist!!
            val margem = (precisao ?: 0f).toDouble().coerceAtMost(50.0)
            if (d <= ENTRA_M || d - margem <= 35.0) return true
            if (d > SAI_M) return wifiSim && d <= WIFI_ALCANCE_M
            return if (wifiSim) true else anterior
        }
        // Sem posição boa agora: usa o Wi-Fi; uma posição velha ou fraca só serve para dizer "longe".
        if (wifiSim) return true
        if (dist != null && dist - (precisao ?: 0f).toDouble().coerceAtMost(PRECISAO_RUIM_M.toDouble()) > SAI_M) return false
        if (wifiNao && wifiCasa == false) return false
        return anterior
    }
}
