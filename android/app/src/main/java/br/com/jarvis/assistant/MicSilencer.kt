package br.com.jarvis.assistant

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Abafa somente o bipe do canal de sistema enquanto o reconhecimento está aberto.
 * Não altera volume de notificações, chamadas, música ou vídeos.
 */
object MicSilencer {
    private const val PREFS = "jarvis_som"
    private const val KEY = "mudos_pelo_jarvis"
    private val mutedByUs = mutableSetOf<Int>()
    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private val restoreTask = Runnable { appContext?.let { restore(it) } }

    private fun audio(context: Context) =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun mute(context: Context) {
        val app = context.applicationContext
        appContext = app
        main.removeCallbacks(restoreTask)
        val am = audio(app) ?: return
        val stream = AudioManager.STREAM_SYSTEM
        if (stream !in mutedByUs && !runCatching { am.isStreamMute(stream) }.getOrDefault(true)) {
            runCatching {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                mutedByUs += stream
            }
        }
        save(app)
    }

    fun restore(context: Context) {
        val app = context.applicationContext
        main.removeCallbacks(restoreTask)
        val am = audio(app)
        if (am != null) mutedByUs.toList().forEach { stream ->
            runCatching { am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
        }
        mutedByUs.clear()
        save(app)
    }

    fun restoreLater(context: Context, delayMs: Long) {
        appContext = context.applicationContext
        main.removeCallbacks(restoreTask)
        main.postDelayed(restoreTask, delayMs)
    }

    fun recover(context: Context) {
        val app = context.applicationContext
        val saved = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet()).orEmpty()
        if (saved.isEmpty()) return
        val am = audio(app) ?: return
        saved.mapNotNull { it.toIntOrNull() }.forEach { stream ->
            runCatching { am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
        }
        mutedByUs.clear()
        save(app)
    }

    private fun save(app: Context) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, mutedByUs.map { it.toString() }.toSet()).apply()
    }
}
