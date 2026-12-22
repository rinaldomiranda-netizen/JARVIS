package br.com.jarvis.assistant

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Abafa o "plim" do reconhecimento de voz enquanto a escuta contínua está aberta.
 *
 * Antes só o canal de sistema era abafado, mas no celular esse canal é o mesmo da campainha
 * (o Android não deixa mudar sem acesso ao "Não perturbe") e o bipe do Google toca pelo canal
 * de mídia — por isso o plim continuava. Agora abafa também a mídia (onde o bipe toca), mas só
 * se nenhuma música/vídeo estiver tocando, e devolve tudo antes de o JARVIS falar e ao sair da tela.
 * Não mexe no canal de notificações/campainha: no celular ele pode virar o modo silencioso.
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

    // Emulador de testes (sem placa de som): mexer no volume de mídia derruba o emulador do GitHub.
    // Num aparelho de verdade isso não acontece; no emulador não há plim para abafar.
    private val emulador: Boolean by lazy {
        Build.HARDWARE in setOf("goldfish", "ranchu") || Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("emulator") || Build.PRODUCT.contains("sdk")
    }

    fun mute(context: Context) {
        val app = context.applicationContext
        appContext = app
        main.removeCallbacks(restoreTask)
        if (emulador) return
        val am = audio(app) ?: return
        // Música ou vídeo de outro app tocando: não corta o som da pessoa (o bipe pode aparecer nesse caso).
        val midiaLivre = AudioManager.STREAM_MUSIC in mutedByUs || !runCatching { am.isMusicActive }.getOrDefault(true)
        val canais = buildList {
            if (midiaLivre) add(AudioManager.STREAM_MUSIC)
            add(AudioManager.STREAM_SYSTEM)
        }
        for (stream in canais) {
            if (stream in mutedByUs || runCatching { am.isStreamMute(stream) }.getOrDefault(true)) continue
            // Canal ligado à campainha pode recusar (exige "Não perturbe"): ignora e segue com os outros.
            runCatching {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                mutedByUs += stream   // anotado sempre que aceito: devolver um canal que não abafou não faz mal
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
