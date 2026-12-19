package br.com.jarvis.assistant

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.UpdateManifest
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Atualização automática do celular: lê o arquivo de versão publicado, baixa o APK novo,
 * confere o SHA-256 e chama o instalador do Android (o Android pede um toque de confirmação).
 * O APK é assinado sempre com a mesma chave de release, senão o Android recusa a atualização.
 */
object JarvisUpdater {
    private const val MAX_BYTES = 200L * 1024 * 1024
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    val status = mutableStateOf("Ainda não verifiquei atualizações.")
    val available = mutableStateOf<UpdateManifest?>(null)
    val busy = mutableStateOf(false)
    private var checkedThisRun = false
    private var lastCheckAt = 0L

    val manifestUrl: String get() = BuildConfig.UPDATE_MANIFEST_URL
    val configured: Boolean get() = UpdateManifest.isSafeUrl(manifestUrl)

    private fun get(url: String, timeoutMs: Int): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = timeoutMs
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Cache-Control", "no-cache")
        if (conn.responseCode !in 200..299) { conn.disconnect(); throw IOException("HTTP ${conn.responseCode}") }
        if (conn.url.protocol != "https") { conn.disconnect(); throw IOException("endereço sem https") }
        return conn
    }

    /** Ao abrir o app: verifica uma vez e, se houver versão nova, já baixa e chama o instalador. */
    fun checkOnOpen(context: Context) {
        if (checkedThisRun || !configured) {
            if (!configured) status.value = "Atualização automática ainda não configurada nesta versão."
            return
        }
        checkedThisRun = true
        lastCheckAt = android.os.SystemClock.elapsedRealtime()
        check(context, installIfNewer = true)
    }

    /** Ao voltar para o JARVIS: se a última verificação tem mais de 3 horas, verifica e instala sozinho. */
    fun checkOnResume(context: Context) {
        if (!configured || !checkedThisRun) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastCheckAt < 3 * 60 * 60 * 1000L) return
        lastCheckAt = now
        check(context, installIfNewer = true)
    }

    fun check(context: Context, installIfNewer: Boolean = false) {
        if (!configured) { status.value = "Atualização automática ainda não configurada nesta versão."; return }
        if (busy.value) return
        val app = context.applicationContext
        busy.value = true
        status.value = "Verificando atualizações…"
        worker.execute {
            val outcome = runCatching {
                val conn = get(manifestUrl, 15_000)
                val text = try { conn.inputStream.bufferedReader().use { it.readText().take(20_000) } } finally { conn.disconnect() }
                UpdateManifest.parseAndroid(text) ?: throw IOException("arquivo de versão inválido")
            }
            main.post {
                busy.value = false
                outcome.onSuccess { m ->
                    if (m.isNewerThan(BuildConfig.VERSION_CODE)) {
                        available.value = m
                        status.value = "Nova versão ${m.versionName} disponível."
                        if (installIfNewer) downloadAndInstall(app)
                    } else {
                        available.value = null
                        status.value = "O JARVIS está atualizado (versão $APP_VERSION)."
                    }
                }.onFailure { status.value = "Não consegui verificar atualizações agora (sem internet ou arquivo indisponível)." }
            }
        }
    }

    fun downloadAndInstall(context: Context) {
        val m = available.value ?: return
        val app = context.applicationContext
        if (busy.value) return
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            status.value = "Falta autorizar: em “Instalar apps desconhecidos”, ligue a opção para o JARVIS e toque em Atualizar de novo."
            runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        busy.value = true
        status.value = "Atualizando… baixando a versão ${m.versionName}."
        worker.execute {
            val dir = File(app.cacheDir, "atualizacao").apply { mkdirs() }
            val apk = File(dir, "JARVIS.apk")
            val outcome = runCatching {
                val conn = get(m.url, 60_000)
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    DigestInputStream(conn.inputStream, digest).use { input ->
                        apk.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_BYTES) throw IOException("arquivo grande demais")
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    val sha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (sha != m.sha256) throw SecurityException("o SHA-256 do arquivo baixado não confere")
                } finally {
                    conn.disconnect()
                }
                install(app, apk)
            }
            main.post {
                busy.value = false
                outcome.onSuccess { status.value = "Arquivo conferido. Toque em “Atualizar” na janela do Android para concluir." }
                    .onFailure { e ->
                        apk.delete()
                        status.value = if (e is SecurityException) "Atualização cancelada: ${e.message}. Nada foi instalado."
                        else "Não consegui baixar a atualização agora. Tente de novo mais tarde."
                    }
            }
        }
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        // Android 12+: depois que o próprio JARVIS instalou uma versão, as seguintes entram sem pedir confirmação.
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("JARVIS.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName)
            session.commit(PendingIntent.getBroadcast(context, sessionId, intent, flags).intentSender)
        }
    }
}

/** Recebe o andamento da instalação e abre a confirmação do Android quando ela é pedida. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_SUCCESS -> JarvisUpdater.status.value = "Atualização instalada."
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                JarvisUpdater.status.value = if (msg.contains("signature", true) || msg.contains("INCOMPATIBLE", true))
                    "O Android recusou: a assinatura do app instalado é diferente. Desinstale esta versão uma única vez e instale a nova."
                else "A instalação não foi concluída."
            }
        }
    }
}
