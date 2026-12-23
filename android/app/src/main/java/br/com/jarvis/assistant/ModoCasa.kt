package br.com.jarvis.assistant

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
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
    /** O Modo Casa está ligado só por causa do Wi-Fi (sem o GPS confirmar). */
    private var motivoWifi = false

    // ---------- Wi-Fi de casa reconhecido pelo próprio celular (sem depender do computador) ----------

    /** Nome e endereço do roteador do Wi-Fi em que o celular está agora (null se não está em Wi-Fi ou o Android não informou). */
    @Suppress("DEPRECATION")
    fun wifiAtual(c: Context): Pair<String?, String?>? = runCatching {
        if (naWifi(c) != true) return null
        val info = (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo ?: return null
        val ssid = info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        val bssid = info.bssid?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" && it != "00:00:00:00:00:00" }
        if (ssid == null && bssid == null) null else ssid to bssid
    }.getOrNull()

    private fun wifisDeCasa(c: Context): Set<String> = prefs(c).getStringSet("wifis", emptySet()) ?: emptySet()

    /** Guarda o Wi-Fi atual como sendo o de casa. */
    fun lembrarWifiDeCasa(c: Context) {
        val (ssid, bssid) = wifiAtual(c) ?: return
        val novos = wifisDeCasa(c).toMutableSet()
        ssid?.let { novos += "s:$it" }; bssid?.let { novos += "b:${it.lowercase()}" }
        if (novos != wifisDeCasa(c)) {
            prefs(c).edit().putStringSet("wifis", novos).apply()
            JarvisDiagnostics.evento("Modo Casa: Wi-Fi de casa guardado (${ssid ?: "sem nome"})")
        }
    }

    /** true = conectado ao Wi-Fi de casa; false = em outro Wi-Fi ou sem Wi-Fi; null = Wi-Fi de casa ainda não conhecido. */
    fun noWifiDeCasa(c: Context): Boolean? {
        val conhecidos = wifisDeCasa(c)
        if (conhecidos.isEmpty()) return null
        if (naWifi(c) == false) return false
        val (ssid, bssid) = wifiAtual(c) ?: return null
        return (bssid != null && "b:${bssid.lowercase()}" in conhecidos) || (ssid != null && "s:$ssid" in conhecidos)
    }

    private var ultimoRegistro = 0L
    private var ultimoAtivoRegistrado: Boolean? = null

    /** Registro para achar defeitos (vai para diagnostico_aparelhos.txt no computador). */
    private fun registrar(texto: String) {
        val agora = System.currentTimeMillis()
        if (ultimoAtivoRegistrado != ativo.value || agora - ultimoRegistro > 5 * 60_000) {
            ultimoAtivoRegistrado = ativo.value; ultimoRegistro = agora
            JarvisDiagnostics.evento("Modo Casa ${if (ativo.value) "LIGADO" else "desligado"} · $texto")
        }
    }

    /** true = ligado num Wi-Fi agora; false = só dados móveis ou sem rede; null = não deu para saber. */
    fun naWifi(c: Context): Boolean? = runCatching {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrNull()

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
                lembrarWifiDeCasa(app)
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
        if (!forcar && agora - ultimaVerificacao < 15_000) return
        ultimaVerificacao = agora
        // A resposta do computador sobre o Wi-Fi vale só 4 minutos (antes ficava valendo para sempre).
        val naWifi = naWifi(app)
        val wifiPc = if (agora - PcBridge.emCasaWifiEm <= 4 * 60_000) PcBridge.emCasaWifi.value else null
        // O computador confirmou "mesma internet de casa" e o celular está num Wi-Fi: aprende qual é o Wi-Fi de casa.
        if (wifiPc == true && naWifi == true) lembrarWifiDeCasa(app)
        val wifiLocal = noWifiDeCasa(app)
        // O próprio celular reconhece o Wi-Fi de casa (vale mesmo com o computador desligado).
        val wifi = when { wifiLocal == true -> true; wifiPc != null -> wifiPc; wifiLocal == false -> false; else -> null }
        // Só com dados móveis: com certeza não está no Wi-Fi de casa. Decide já, sem esperar o GPS.
        if (naWifi == false && ativo.value && motivoWifi) { ativo.value = false; situacao.value = "Fora de casa (sem o Wi-Fi de casa). Conferindo pelo GPS…" }
        if (!LocationController.hasPermission(app) || !LocationController.isEnabled(app)) {
            ativo.value = CasaGeo.emCasa(ativo.value, null, null, wifi, naWifi = naWifi)
            motivoWifi = ativo.value
            situacao.value = (if (ativo.value) "Em casa (Wi-Fi de casa)." else "Fora de casa.") + " Ligue a localização para o Modo Casa pelo GPS."
            registrar("sem localização; wifi=$wifi")
            return
        }
        LocationController.request(app) { s ->
            val casa = casa(app)
            val temPos = s.kind == LocationController.Kind.FIXED && s.latitude != null && s.longitude != null
            // Posição antiga (última conhecida) também conta, mas só para dizer "longe": o CasaGeo confere a idade.
            val temAlguma = s.hasPosition
            val idade = s.timeMillis?.let { (System.currentTimeMillis() - it).coerceAtLeast(0) } ?: Long.MAX_VALUE
            if (casa == null) {
                // Sem casa gravada: grava sozinho na primeira vez que estiver no Wi-Fi de casa com uma posição boa.
                if (temPos && wifi == true && (s.accuracy ?: 99f) <= 50f) {
                    guardar(app, s.latitude!!, s.longitude!!)
                    situacao.value = "Em casa: gravei esta localização como a sua casa."
                } else situacao.value = if (wifi == true) "Em casa (Wi-Fi). Toque em GRAVAR ESTA LOCALIZAÇÃO COMO CASA." else "Casa ainda não gravada."
                ativo.value = CasaGeo.emCasa(ativo.value, null, null, wifi, naWifi = naWifi)
                motivoWifi = ativo.value
                registrar("casa NÃO gravada; wifi=$wifi")
                return@request
            }
            val dist = if (temAlguma) CasaGeo.distancia(s.latitude!!, s.longitude!!, casa.first, casa.second) else null
            val idadeUsada = if (temPos) minOf(idade, 60_000L) else idade
            ativo.value = CasaGeo.emCasa(ativo.value, dist, s.accuracy, wifi, idadeUsada, naWifi)
            val gpsBom = dist != null && (s.accuracy ?: 0f) <= CasaGeo.PRECISAO_RUIM_M && idadeUsada <= CasaGeo.POSICAO_VELHA_MS
            motivoWifi = ativo.value && !(gpsBom && dist!! <= CasaGeo.SAI_M)
            situacao.value = when {
                ativo.value && gpsBom -> "Em casa (a ${dist!!.toInt()} m do ponto gravado)."
                ativo.value -> "Em casa (Wi-Fi de casa)."
                dist != null && !gpsBom && !ativo.value -> "Fora de casa (última posição a ${if (dist >= 1000) "%.1f km".format(dist / 1000) else "${dist.toInt()} m"})."
                dist != null -> "Fora de casa (a ${if (dist >= 1000) "%.1f km".format(dist / 1000) else "${dist.toInt()} m"})."
                else -> "Sem posição agora."
            }
            registrar("dist=${dist?.toInt()} m, margem=${s.accuracy?.toInt()} m, idade=${if (idade == Long.MAX_VALUE) "?" else "${idade / 1000}s"}, gps=${s.kind}, wifiCasa=$wifi, naWifi=$naWifi")
        }
    }
}
