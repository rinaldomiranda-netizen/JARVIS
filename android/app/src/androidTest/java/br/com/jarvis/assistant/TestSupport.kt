package br.com.jarvis.assistant

import android.app.UiAutomation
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

    /**
     * Conexão de automação que NÃO desliga outros serviços de acessibilidade. Sem esta opção o
     * próprio Android suspende o serviço do JARVIS enquanto o teste roda.
     */
    val automation: UiAutomation
        get() = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

    fun device(): androidx.test.uiautomator.UiDevice {
        androidx.test.uiautomator.Configurator.getInstance().uiAutomationFlags = UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
        return androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
    }

    /**
     * O emulador do GitHub às vezes mostra "app não está respondendo" (por exemplo, o Pixel Launcher
     * logo após ligar). Esse aviso do Android não é do JARVIS; tocamos em "Aguardar" para seguir.
     */
    fun dismissSystemErrorDialogs() {
        repeat(3) {
            val wait = device().findObject(androidx.test.uiautomator.By.res("android", "aerr_wait")) ?: return
            Log.i(TAG, "Aviso de app sem resposta do Android fechado com Aguardar.")
            runCatching { wait.click() }
            SystemClock.sleep(800)
        }
    }

    fun grant(vararg permissions: String) {
        permissions.forEach { shell("pm grant ${context.packageName} $it") }
    }

    fun dumpHierarchy(label: String) {
        val out = java.io.ByteArrayOutputStream()
        runCatching { device().dumpWindowHierarchy(out) }
        out.toString().chunked(3000).forEachIndexed { i, part -> Log.i(TAG, "UI[$label#$i] $part") }
    }

    fun shell(command: String): String {
        val pfd = automation.executeShellCommand(command)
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
        automation // garante a conexão que mantém os serviços de acessibilidade ligados
        JarvisAccessibilityService.instance?.let { return it }
        val component = "${context.packageName}/${JarvisAccessibilityService::class.java.name}"
        // Desliga e liga de novo: o Android só reconecta o serviço quando a configuração muda.
        shell("settings delete secure enabled_accessibility_services")
        SystemClock.sleep(1000)
        shell("settings put secure enabled_accessibility_services $component")
        shell("settings put secure accessibility_enabled 1")
        if (!waitUntil(45_000) { JarvisAccessibilityService.instance != null }) {
            Log.i(TAG, "Acessibilidade: " + shell("dumpsys accessibility").take(3000))
            error("O serviço de acessibilidade não conectou em 45 s.")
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
        val lines = shell("dumpsys window").lines()
        val line = lines.firstOrNull { it.contains("mCurrentFocus=Window") && it.contains("/") }
            ?: lines.firstOrNull { it.contains("mFocusedApp=") && it.contains("/") } ?: return null
        return Regex("([a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+)/").find(line)?.groupValues?.get(1)
    }

    /** Tela inicial atual segundo o próprio Android (o shell enxerga todos os apps instalados). */
    fun homePackage(): String? {
        val out = shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
        val component = out.lines().map { it.trim() }.lastOrNull { it.contains("/") }
        Log.i(TAG, "Tela inicial do Android: $component")
        return component?.substringBefore("/")
    }

    /** Espera a tela inicial ficar em primeiro plano, conferindo a janela em foco pelo dumpsys. */
    fun waitForHome(home: String, timeoutMs: Long = 15_000): Boolean {
        val ok = waitUntil(timeoutMs, 500) {
            dismissSystemErrorDialogs()
            foregroundPackage() == home
        }
        if (!ok) Log.i(TAG, "Em primeiro plano: ${foregroundPackage()} (esperado $home)")
        return ok
    }

    fun launchJarvis() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

/** Concede permissões pelo shell antes da tela abrir, sem suspender o serviço de acessibilidade. */
class ShellGrantRule(private vararg val permissions: String) : org.junit.rules.TestRule {
    override fun apply(base: org.junit.runners.model.Statement, description: org.junit.runner.Description) =
        object : org.junit.runners.model.Statement() {
            override fun evaluate() {
                TestSupport.grant(*permissions)
                base.evaluate()
            }
        }
}
