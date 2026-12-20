package br.com.jarvis.assistant

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.CasaGeo

/**
 * Modo Casa: quando o celular chega em casa (até ~20 m do ponto gravado, ou no Wi-Fi de casa), o painel mostra os
 * botões das luzes. O tablet fica em casa: nele o Modo Casa está sempre ligado.
 *
 * A casa é gravada no botão "GRAVAR ESTA LOCALIZAÇÃO COMO CASA" (menu Computador › Modo Casa) ou sozinha, na primeira vez
 * que o celular estiver no Wi-Fi de casa com o GPS ligado.
 */
object ModoCasa {
    private const val PREFS = "jarvis_modo_casa"

    val ativo = mutableStateOf(false)
    val ligado = mutableStateOf(true)
    val casaGravada = mutableStateOf(false)
    val situacao = mutableStateOf("")
    private var carregado = false
    private var ultimaVerificacao = 0L

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun ehTablet(c: Context) = c.resources.configuration.smallestScreenWidthDp >= 600

    fun carregar(c: Context) {
        if (carregado) return
        val p = prefs(c)
        ligado.value = p.getBoolean("ligado", true)
        casaGravada.value = p.contains("lat")
        carregado = true
    }

    fun ligar(c: Context, on: Boolean) {
        carregar(c); ligado.value = on; prefs(c).edit().putBoolean("ligado", on).apply()
        verificar(c, forcar = true)
    }

    private fun casa(c: Context): Pair<Double, Double>? {
        val p = prefs(c)
        if (!p.contains("lat")) return null
        return java.lang.Double.longBitsToDouble(p.getLong("lat", 0)) to java.lang.Double.longBitsToDouble(p.getLong("lon", 0))
    }

    private fun guardar(c: Context, lat: Double, lon: Double) {
        prefs(c).edit().putLong("lat", java.lang.Double.doubleToRawLongBits(lat)).putLong("lon", java.lang.Double.doubleToRawLongBits(lon)).apply()
        casaGravada.value = true
    }

    fun esquecerCasa(c: Context) {
        prefs(c).edit().remove("lat").remove("lon").apply()
        casaGravada.value = false
        verificar(c, forcar = true)
    }

    /** Grava a posição atual como a casa. */
    fun gravarAqui(c: Context, fim: (String) -> Unit) {
        val app = c.applicationContext
        LocationController.request(app) { s ->
            if (s.kind == LocationController.Kind.FIXED && s.latitude != null && s.longitude != null) {
                guardar(app, s.latitude, s.longitude)
                ativo.value = ligado.value
                situacao.value = "Em casa (localização gravada agora)."
                fim("Localização da casa gravada" + (s.accuracy?.let { " (margem de ${it.toInt()} m)." } ?: "."))
            } else fim("Não consegui a posição agora: ${s.message}")
        }
    }

    /** Confere se está em casa. Chamado ao abrir o JARVIS e a cada minuto com o painel na tela. */
    fun verificar(c: Context, forcar: Boolean = false) {
        val app = c.applicationContext
        carregar(app)
        if (!ligado.value) { ativo.value = false; situacao.value = "Modo Casa desligado."; return }
        if (ehTablet(app)) { ativo.value = true; situacao.value = "Tablet: fica em casa, Modo Casa sempre ligado."; return }
        val agora = System.currentTimeMillis()
        if (!forcar && agora - ultimaVerificacao < 45_000) return
        ultimaVerificacao = agora
        val wifi = PcBridge.emCasaWifi.value
        if (!LocationController.hasPermission(app) || !LocationController.isEnabled(app)) {
            ativo.value = CasaGeo.emCasa(ativo.value, null, null, wifi)
            situacao.value = (if (ativo.value) "Em casa (Wi-Fi de casa)." else "Fora de casa.") + " Ligue a localização para o Modo Casa pelo GPS."
            return
        }
        LocationController.request(app) { s ->
            val casa = casa(app)
            val temPos = s.kind == LocationController.Kind.FIXED && s.latitude != null && s.longitude != null
            if (casa == null) {
                // Sem casa gravada: grava sozinho na primeira vez que estiver no Wi-Fi de casa com uma posição boa.
                if (temPos && wifi == true && (s.accuracy ?: 99f) <= 40f) {
                    guardar(app, s.latitude!!, s.longitude!!)
                    situacao.value = "Em casa: gravei esta localização como a sua casa."
                } else situacao.value = if (wifi == true) "Em casa (Wi-Fi). Toque em GRAVAR ESTA LOCALIZAÇÃO COMO CASA." else "Casa ainda não gravada."
                ativo.value = CasaGeo.emCasa(ativo.value, null, null, wifi)
                return@request
            }
            val dist = if (temPos) CasaGeo.distancia(s.latitude!!, s.longitude!!, casa.first, casa.second) else null
            ativo.value = CasaGeo.emCasa(ativo.value, dist, s.accuracy, wifi)
            situacao.value = when {
                ativo.value && dist != null -> "Em casa (a ${dist.toInt()} m do ponto gravado)."
                ativo.value -> "Em casa (Wi-Fi de casa)."
                dist != null -> "Fora de casa (a ${if (dist >= 1000) "%.1f km".format(dist / 1000) else "${dist.toInt()} m"})."
                else -> "Sem posição agora."
            }
        }
    }
}
