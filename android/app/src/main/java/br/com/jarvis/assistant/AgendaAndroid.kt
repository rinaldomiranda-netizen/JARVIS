package br.com.jarvis.assistant

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import br.com.jarvis.assistant.core.Agenda
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Despertadores e lembretes de verdade no celular.
 * - Despertador nas próximas 24 h (ou que se repete): vai direto para o app Relógio do Android,
 *   sem abrir a tela (é um alarme normal do celular, toca mesmo com o JARVIS fechado).
 * - Lembrete (ou despertador mais longe): alarme do próprio JARVIS pelo AlarmManager; na hora mostra
 *   notificação com som, fala o lembrete e, se repetir, já marca a próxima vez.
 */
object AgendaAndroid {
    private const val PREFS = "jarvis_agenda"
    private const val CANAL_LEMBRETE = "jarvis_lembretes"
    private const val CANAL_DESPERTADOR = "jarvis_despertador"
    val versao = mutableIntStateOf(0)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun lista(c: Context): List<Agenda.Item> = Agenda.listaDe(prefs(c).getString("itens", null))
    private fun gravar(c: Context, itens: List<Agenda.Item>) {
        prefs(c).edit().putString("itens", Agenda.listaPara(itens.takeLast(200))).apply()
        versao.intValue++
    }

    /** Marca o pedido vindo do Gemini. Devolve a frase do que foi feito, ou do problema. */
    fun agendar(context: Context, pedido: JSONObject): Pair<Boolean, String> {
        val app = context.applicationContext
        val item = Agenda.interpretar(pedido) ?: return false to "Não consegui entender o dia e a hora para marcar."
        val ate24h = item.quando.isBefore(LocalDateTime.now().plusHours(24))
        if (item.despertador && (ate24h || item.repetir != "nunca")) {
            if (noRelogio(app, item)) {
                gravar(app, lista(app) + item.copy(noRelogio = true))
                JarvisSession.record("Despertador no Relógio: ${Agenda.descrever(item)}", true)
                return true to Agenda.descrever(item) + " (no app Relógio)"
            }
        }
        if (!programar(app, item)) return false to "O Android não deixou marcar o alarme."
        gravar(app, lista(app) + item)
        JarvisSession.record("Marcado: ${Agenda.descrever(item)}", true)
        return true to Agenda.descrever(item)
    }

    private fun noRelogio(c: Context, item: Agenda.Item): Boolean {
        val dias = Agenda.diasRelogio(item.repetir, item.quando)
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, item.quando.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, item.quando.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, item.texto.take(60))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putExtra(AlarmClock.EXTRA_VIBRATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (dias.isNotEmpty()) i.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(dias))
        return runCatching { c.startActivity(i); true }.getOrDefault(false)
    }

    private fun pendente(c: Context, item: Agenda.Item): PendingIntent =
        PendingIntent.getBroadcast(c, item.id.hashCode(), Intent(c, AgendaReceiver::class.java).setAction("br.com.jarvis.AGENDA").putExtra("id", item.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun podeExato(c: Context): Boolean {
        val am = c.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    fun pedirExato(c: Context) {
        if (Build.VERSION.SDK_INT >= 31) runCatching {
            c.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun programar(c: Context, item: Agenda.Item): Boolean = runCatching {
        val am = c.getSystemService(AlarmManager::class.java)
        val ms = item.quando.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = pendente(c, item)
        if (podeExato(c)) {
            val abrir = PendingIntent.getActivity(c, 3, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(ms, abrir), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)   // pode atrasar alguns minutos
        }
        true
    }.getOrDefault(false)

    fun cancelar(c: Context, id: String) {
        val itens = lista(c)
        itens.firstOrNull { it.id == id }?.let { c.getSystemService(AlarmManager::class.java).cancel(pendente(c, it)) }
        gravar(c, itens.map { if (it.id == id) it.copy(estado = "cancelado") else it })
    }

    /** Depois de reiniciar o celular, o Android apaga os alarmes do JARVIS: marca tudo de novo. */
    fun reprogramarTudo(c: Context) {
        val agora = LocalDateTime.now()
        val itens = lista(c).map { i ->
            if (i.estado != "ativo" || i.noRelogio) i
            else if (i.quando.isBefore(agora)) {
                if (i.repetir != "nunca") i.copy(quando = Agenda.proxima(i.quando, i.repetir, agora)) else i.copy(estado = "perdido")
            } else i
        }
        itens.filter { it.estado == "ativo" && !it.noRelogio }.forEach { programar(c, it) }
        gravar(c, itens)
    }

    /** Chamado pelo AgendaReceiver na hora marcada. */
    fun disparar(c: Context, id: String) {
        val itens = lista(c)
        val item = itens.firstOrNull { it.id == id && it.estado == "ativo" } ?: return
        notificar(c, item)
        runCatching {
            JarvisSettings.load(c)
            val t = JarvisSettings.brain.value.title.ifBlank { "senhor" }
            JarvisSpeaker.speak(c.applicationContext, (if (item.despertador) "$t, está na hora. " else "$t, lembrete: ") + item.texto, force = true, fixa = false)
        }
        val novo = if (item.repetir != "nunca") item.copy(quando = Agenda.proxima(item.quando, item.repetir, LocalDateTime.now())).also { programar(c, it) }
                   else item.copy(estado = "tocou")
        gravar(c, itens.map { if (it.id == id) novo else it })
    }

    private fun notificar(c: Context, item: Agenda.Item) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val canal = if (item.despertador) CANAL_DESPERTADOR else CANAL_LEMBRETE
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(canal) == null) {
            val ch = NotificationChannel(canal, if (item.despertador) "Despertador do JARVIS" else "Lembretes do JARVIS", NotificationManager.IMPORTANCE_HIGH)
            val som = RingtoneManager.getDefaultUri(if (item.despertador) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION)
            ch.setSound(som, AudioAttributes.Builder().setUsage(if (item.despertador) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION).build())
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }
        val abrir = PendingIntent.getActivity(c, 4, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, canal)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (item.despertador) "⏰ Despertador" else "🔔 Lembrete")
            .setContentText(item.texto).setStyle(NotificationCompat.BigTextStyle().bigText(item.texto))
            .setCategory(if (item.despertador) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_MAX).setAutoCancel(true).setContentIntent(abrir)
            .apply { if (item.despertador) setFullScreenIntent(abrir, true) }
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(item.id.hashCode(), n) }
    }
}

/** Recebe o alarme na hora marcada e quando o celular termina de ligar. */
class AgendaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val r = goAsync()
        try {
            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON", Intent.ACTION_MY_PACKAGE_REPLACED ->
                    run { AgendaAndroid.reprogramarTudo(context); VigiaCasa.iniciar(context) }
                else -> intent.getStringExtra("id")?.let { AgendaAndroid.disparar(context, it) }
            }
        } finally {
            r.finish()
        }
    }
}
