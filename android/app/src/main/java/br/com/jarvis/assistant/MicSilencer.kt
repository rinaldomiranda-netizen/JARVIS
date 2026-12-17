package br.com.jarvis.assistant

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.com.jarvis.assistant.core.QuietWindow

/**
 * Silencia o bipe que o Android toca ao abrir e fechar o microfone na escuta contínua do "Jarvis".
 * Só abafa os sons do sistema, de notificação e de mídia nos instantes do bipe e devolve
 * tudo como estava logo depois. Não mexe na mídia se houver música ou vídeo tocando,
 * nem em som que já estava sem volume. Se o app fechar no meio, devolve o som na próxima abertura.
 */
object MicSilencer {
    private const val PREFS = "jarvis_som"
    private const val KEY = "mudos_pelo_jarvis"
    private val streams = intArrayOf(AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_MUSIC)
    private val mutedByUs = mutableSetOf<Int>()
    private val main = Handler(Looper.getMainLooper())
    private val restoreTask = Runnable { appContext?.let { restore(it) } }
    private val remuteTask = Runnable { appContext?.let { mute(it) } }
    private var appContext: Context? = null
    val window = QuietWindow()

    private fun audio(context: Context) = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** Abafa os sons do sistema agora (antes de abrir ou fechar o microfone). */
    fun mute(context: Context) {
        val app = context.applicationContext
        appContext = app
        main.removeCallbacks(restoreTask)
        main.removeCallbacks(remuteTask)
        val am = audio(app) ?: return
        for (s in streams) {
            if (s in mutedByUs) continue
            if (s == AudioManager.STREAM_MUSIC && am.isMusicActive) continue
            if (runCatching { am.isStreamMute(s) }.getOrDefault(true)) continue
            runCatching { am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, 0); mutedByUs += s }
                .onFailure { Log.w("JARVIS", "Não consegui abafar o som $s: ${it.javaClass.simpleName}") }
        }
        save(app)
    }

    /** Devolve agora o som que o JARVIS abafou. */
    fun restore(context: Context) {
        val app = context.applicationContext
        main.removeCallbacks(restoreTask)
        main.removeCallbacks(remuteTask)
        val am = audio(app)
        if (am != null) for (s in mutedByUs.toList()) runCatching { am.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0) }
        mutedByUs.clear()
        save(app)
    }

    fun restoreLater(context: Context, delayMs: Long) {
        appContext = context.applicationContext
        main.removeCallbacks(restoreTask)
        main.postDelayed(restoreTask, delayMs)
    }

    fun muteLater(context: Context, delayMs: Long) {
        appContext = context.applicationContext
        main.removeCallbacks(remuteTask)
        main.postDelayed(remuteTask, delayMs)
    }

    /** Microfone pronto: libera o som depois do bipe de abertura e volta a abafar antes do fechamento. */
    fun onReady(context: Context) {
        restoreLater(context, window.releaseAfterReadyMs)
        muteLater(context, window.remuteAfterReadyMs())
    }

    /** Se o app fechou com som abafado, devolve o som (chamado ao abrir a escuta). */
    fun recover(context: Context) {
        val app = context.applicationContext
        val saved = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty()
        if (saved.isEmpty() || mutedByUs.isNotEmpty()) return
        val am = audio(app) ?: return
        for (s in saved.mapNotNull { it.toIntOrNull() }) runCatching { am.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0) }
        save(app)
    }

    private fun save(app: Context) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, mutedByUs.map { it.toString() }.toSet()).apply()
    }
}
