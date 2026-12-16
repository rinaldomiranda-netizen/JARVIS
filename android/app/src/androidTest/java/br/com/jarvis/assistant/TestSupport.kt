package br.com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Utilidades dos testes instrumentados. Nenhum dado é inventado: tudo vem do Android em execução. */
object TestSupport {
    const val TAG = "JarvisTest"
    val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val context: Context get() = instrumentation.targetContext

    fun shell(command: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    /** Salva um print real da tela do emulador em /data/local/tmp/jarvis (copiado pelo pipeline). */
    fun screenshot(name: String) {
        shell("mkdir -p /data/local/tmp/jarvis")
        shell("screencap -p /data/local/tmp/jarvis/$name.png")
        Log.i(TAG, "Print salvo: $name.png")
    }

    fun waitUntil(timeoutMs: Long = 10_000, intervalMs: Long = 200, condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (runCatching(condition).getOrDefault(false)) return true
            SystemClock.sleep(intervalMs)
        }
        return runCatching(condition).getOrDefault(false)
    }

    fun <T> onMain(block: () -> T): T {
        val ref = AtomicReference<Any?>()
        instrumentation.runOnMainSync { ref.set(block()) }
        @Suppress("UNCHECKED_CAST")
        return ref.get() as T
    }

    /** Liga o serviço de acessibilidade como o proprietário faria nas configurações. */
    fun enableAccessibility(): JarvisAccessibilityService {
        JarvisAccessibilityService.instance?.let { return it }
        val component = "${context.packageName}/${JarvisAccessibilityService::class.java.name}"
        shell("settings put secure enabled_accessibility_services $component")
        shell("settings put secure accessibility_enabled 1")
        check(waitUntil(30_000) { JarvisAccessibilityService.instance != null }) {
            "O serviço de acessibilidade não conectou em 30 s."
        }
        return JarvisAccessibilityService.instance!!
    }

    fun startSession() {
        JarvisSession.start()
        check(waitUntil { JarvisSession.isActive }) { "A sessão não ficou ativa." }
    }

    fun endSession() {
        JarvisSession.end(context)
        waitUntil { JarvisSession.state.value == br.com.jarvis.assistant.core.SessionState.INACTIVE }
    }

    /** Executa um comando pelo mesmo caminho da voz/texto e espera o resultado real. */
    fun execute(command: VoiceCommand, argument: String? = null, timeoutSec: Long = 30): CommandResult {
        val latch = CountDownLatch(1)
        val ref = AtomicReference<CommandResult>()
        instrumentation.runOnMainSync {
            CommandExecutor(context).execute(ParsedCommand(command, argument)) { r -> ref.set(r); latch.countDown() }
        }
        check(latch.await(timeoutSec, TimeUnit.SECONDS)) { "O comando $command não respondeu em $timeoutSec s." }
        Log.i(TAG, "Comando $command -> ${ref.get()}")
        return ref.get()
    }

    fun foregroundPackage(): String? {
        // dumpsys é a fonte do próprio Android sobre a janela em foco.
        val out = shell("dumpsys window displays")
        val line = out.lines().firstOrNull { it.contains("mCurrentFocus") || it.contains("mFocusedApp") } ?: return null
        return Regex("([a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+)/").find(line)?.groupValues?.get(1)
    }

    fun homePackage(): String? = context.packageManager
        .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        ?.activityInfo?.packageName

    fun launchJarvis() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
