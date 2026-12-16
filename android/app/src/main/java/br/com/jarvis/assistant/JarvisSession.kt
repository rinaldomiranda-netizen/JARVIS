package br.com.jarvis.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.ActionLog
import br.com.jarvis.assistant.core.ActionRecord
import br.com.jarvis.assistant.core.ScreenReading
import br.com.jarvis.assistant.core.SessionState

/**
 * Estado da sessão de controle em memória. Nada aqui é gravado em disco ou enviado para fora
 * do aparelho; ao encerrar a sessão, leituras de tela, OCR e histórico são apagados.
 */
object JarvisSession {
    const val DEFAULT_READ_MESSAGE = "A leitura da tela ainda não foi solicitada."

    val state = mutableStateOf(SessionState.INACTIVE)
    val activeAppPackage = mutableStateOf<String?>(null)
    val recentPackages = mutableStateListOf<String>()
    val screenReadResult = mutableStateOf(DEFAULT_READ_MESSAGE)
    val lastReading = mutableStateOf<ScreenReading?>(null)
    val ocrResult = mutableStateOf("Nenhuma captura de tela com OCR foi feita nesta sessão.")
    val lastFeedback = mutableStateOf("Sessão encerrada. Toque em Iniciar sessão para liberar o controle.")
    val actions = mutableStateListOf<ActionRecord>()
    val cameraOn = mutableStateOf(false)

    private val log = ActionLog(capacity = 40)
    private val main = Handler(Looper.getMainLooper())

    val isActive: Boolean get() = state.value.allowsActions

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    /** Registra uma ação executada e atualiza o retorno visual exibido no app e na etiqueta flutuante. */
    fun record(description: String, success: Boolean) {
        onMain {
            val item = log.add(description, success)
            actions.add(0, item)
            while (actions.size > 40) actions.removeAt(actions.size - 1)
            lastFeedback.value = (if (success) "✓ " else "✕ ") + description
            JarvisAccessibilityService.instance?.showFeedback(lastFeedback.value, success)
        }
    }

    fun blockedReason(): String = when (state.value) {
        SessionState.INACTIVE -> "Inicie uma sessão do JARVIS antes de executar comandos."
        SessionState.PAUSED -> "A sessão está pausada. Toque em Retomar para continuar."
        SessionState.ACTIVE -> ""
    }

    fun start() {
        onMain {
            state.value = SessionState.ACTIVE
            clearContent()
            record("Sessão iniciada pelo proprietário do aparelho", true)
            JarvisAccessibilityService.instance?.refreshOverlay()
        }
    }

    fun pause() {
        onMain {
            if (state.value == SessionState.INACTIVE) return@onMain
            state.value = SessionState.PAUSED
            cameraOn.value = false
            JarvisVoice.cancelListening()
            record("Sessão pausada: nenhuma ação será executada até retomar", true)
            JarvisAccessibilityService.instance?.refreshOverlay()
        }
    }

    fun resume() {
        onMain {
            if (state.value != SessionState.PAUSED) return@onMain
            state.value = SessionState.ACTIVE
            record("Sessão retomada", true)
            JarvisAccessibilityService.instance?.refreshOverlay()
        }
    }

    /** Encerra a sessão, desliga câmera, microfone e captura de tela e limpa a memória. */
    fun end(context: Context?) {
        onMain {
            state.value = SessionState.INACTIVE
            cameraOn.value = false
            JarvisVoice.cancelListening()
            context?.let { ScreenCaptureService.stop(it) }
            clearContent()
            log.clear()
            actions.clear()
            lastFeedback.value = "Sessão encerrada. Leituras de tela e histórico foram apagados da memória."
            JarvisAccessibilityService.instance?.refreshOverlay()
        }
    }

    private fun clearContent() {
        activeAppPackage.value = null
        recentPackages.clear()
        screenReadResult.value = DEFAULT_READ_MESSAGE
        lastReading.value = null
        ocrResult.value = "Nenhuma captura de tela com OCR foi feita nesta sessão."
    }

    /** Atualiza o aplicativo em primeiro plano e o histórico usado para alternar entre apps. */
    fun onForegroundApp(packageName: String) {
        onMain {
            if (!isActive && state.value != SessionState.PAUSED) return@onMain
            activeAppPackage.value = packageName
            recentPackages.remove(packageName)
            recentPackages.add(0, packageName)
            while (recentPackages.size > 8) recentPackages.removeAt(recentPackages.size - 1)
        }
    }
}
