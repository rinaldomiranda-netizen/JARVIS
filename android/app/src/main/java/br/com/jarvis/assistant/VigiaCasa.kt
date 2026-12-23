package br.com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Vigia da casa: fica ligado em segundo plano (com uma notificação fixa discreta) para
 * 1) receber na hora os avisos do computador (saiu com luz acesa, luz acendeu sem ninguém em casa);
 * 2) contar ao computador, sempre que a rede do celular muda, se ele está em casa ou fora.
 */
object VigiaCasa {
    private const val PREF = "jarvis_vigia"
    val ligado = mutableStateOf(true)

    fun carregar(context: Context) {
        ligado.value = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("ligado", true)
    }

    fun ligar(context: Context, on: Boolean) {
        ligado.value = on
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("ligado", on).apply()
        if (on) iniciar(context) else context.stopService(Intent(context, VigiaCasaService::class.java))
    }

    /** Só no celular (o tablet fica em casa) e só com o computador conectado. */
    fun deveRodar(context: Context): Boolean {
        carregar(context)
        return ligado.value && PcBridge.conectado(context) && context.resources.configuration.smallestScreenWidthDp < 600
    }

    fun iniciar(context: Context) {
        if (!deveRodar(context)) return
        runCatching { ContextCompat.startForegroundService(context, Intent(context, VigiaCasaService::class.java)) }
    }
}

class VigiaCasaService : Service() {
    @Volatile private var parar = false
    private val main = Handler(Looper.getMainLooper())
    private var rede: ConnectivityManager.NetworkCallback? = null
    private val informar = Runnable { PcBridge.informarPresencaAgora(this); ModoCasa.verificar(this, forcar = true) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val n = notificacao()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, n)
        // Troca de rede (saiu do Wi-Fi de casa, voltou): conta ao computador uns segundos depois.
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = mudou()
            override fun onLost(network: Network) = mudou()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = Unit
        }
        runCatching {
            cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
            rede = cb
        }
        Thread({ laco() }, "vigia-casa").start()
    }

    private fun mudou() {
        main.removeCallbacks(informar)
        main.post { ModoCasa.verificar(this, forcar = true) }   // trocou de rede: confere já pelo GPS
        main.postDelayed(informar, 8_000)
    }

    private fun laco() {
        var espera = 5_000L
        var ultimaPresenca = 0L
        while (!parar) {
            if (!PcBridge.conectado(this)) { stopSelf(); return }
            if (System.currentTimeMillis() - ultimaPresenca > 10 * 60_000) {
                runCatching { PcBridge.informarPresenca(this) }
                ultimaPresenca = System.currentTimeMillis()
            }
            val ok = runCatching { PcBridge.escutarCanal(this) { parar } }.isSuccess
            if (parar) return
            espera = if (ok) 2_000L else minOf(espera * 2, 120_000L)
            try { Thread.sleep(espera) } catch (_: InterruptedException) { return }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        parar = true
        main.removeCallbacks(informar)
        rede?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        super.onDestroy()
    }

    private fun notificacao(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CANAL) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL, "Vigia da casa (ligado)", NotificationManager.IMPORTANCE_MIN))
        }
        val abrir = PendingIntent.getActivity(this, 11, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("JARVIS · vigia da casa ligado")
            .setContentText("Aviso na hora se ficar luz acesa ou acender com você fora.")
            .setOngoing(true).setSilent(true).setContentIntent(abrir)
            .setPriority(NotificationCompat.PRIORITY_MIN).build()
    }

    companion object {
        private const val ID = 4711
        private const val CANAL = "jarvis_vigia_casa"
    }
}

/** Botão APAGAR AS LUZES da notificação: manda o computador apagar todas e confirma. */
class CasaAcaoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getStringExtra("acao") != "apagar_luzes") return
        val app = context.applicationContext
        val notif = intent.getIntExtra("notif", 0)
        val r = goAsync()
        Thread {
            val texto = try {
                val o: JSONObject = PcBridge.apagarTodasAgora(app)
                "Pronto: luzes apagadas." + (o.optString("resposta").takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
            } catch (e: Exception) {
                "Não consegui apagar: ${e.message ?: "sem resposta do computador"}"
            }
            runCatching {
                NotificationManagerCompat.from(app).notify(notif, NotificationCompat.Builder(app, "jarvis_avisos_pc")
                    .setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle("JARVIS · casa").setContentText(texto)
                    .setAutoCancel(true).build())
            }
            r.finish()
        }.start()
    }
}
