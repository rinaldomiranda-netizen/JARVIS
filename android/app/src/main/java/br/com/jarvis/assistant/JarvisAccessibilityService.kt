package br.com.jarvis.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.LinearLayout
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.mutableStateOf

/**
 * JARVIS Mobile Control. It is inactive until the owner explicitly enables
 * this accessibility service in Android Settings.
 */
class JarvisAccessibilityService : AccessibilityService() {
    private var readOverlay: View? = null
    private var windowManager: WindowManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (monitoringEnabled) showReadOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Observe only the foreground package while the owner has an active JARVIS session.
        // No window text, screenshots, or interaction content is retained or transmitted.
        if (!monitoringEnabled || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        event.packageName?.toString()?.takeIf { it.isNotBlank() }?.let {
            activeAppPackage.value = it
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideReadOverlay()
        if (instance === this) {
            instance = null
            monitoringEnabled = false
            sessionActive.value = false
            activeAppPackage.value = null
            screenReadResult.value = "Sessão de leitura encerrada."
        }
        super.onDestroy()
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun scroll(x: Float, y: Float, directionUp: Boolean): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x, if (directionUp) y - 420f else y + 420f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun showReadOverlay() {
        if (readOverlay != null) return

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(AndroidColor.rgb(7, 30, 48))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), AndroidColor.rgb(48, 196, 225))
            }
            setPadding(dp(5), dp(4), dp(5), dp(4))
        }

        val readButton = TextView(this).apply {
            text = "LER TELA"
            textSize = 12f
            setTextColor(AndroidColor.rgb(224, 249, 255))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "JARVIS: ler texto visível do aplicativo atual"
            setOnClickListener {
                val result = readCurrentScreenText()
                screenReadResult.value = result ?: "Nenhum texto acessível foi encontrado. O aplicativo pode bloquear a leitura."
                text = if (result.isNullOrBlank()) "SEM TEXTO" else "CAPTURADO"
            }
        }
        val pauseButton = TextView(this).apply {
            text = "PAUSAR"
            textSize = 12f
            setTextColor(AndroidColor.rgb(255, 224, 224))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "JARVIS: encerrar sessão e ocultar o controle flutuante"
            background = GradientDrawable().apply {
                setColor(AndroidColor.rgb(92, 34, 48))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener {
                Companion.setSessionMonitoring(false)
                screenReadResult.value = "Sessão encerrada pelo controle flutuante."
            }
        }
        panel.addView(readButton)
        panel.addView(pauseButton)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(112)
        }
        try {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            windowManager?.addView(panel, params)
            readOverlay = panel
        } catch (_: Exception) {
            readOverlay = null
        }
    }

    private fun hideReadOverlay() {
        val view = readOverlay ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Exception) {
            // The Android window may already have been detached during service shutdown.
        }
        readOverlay = null
        windowManager = null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /**
     * Reads a bounded text summary from the currently visible accessibility tree.
     * This runs only after an explicit user action during an active JARVIS session.
     * Password and editable input nodes are deliberately excluded.
     */
    fun readCurrentScreenText(maxChars: Int = 3000): String? {
        if (!monitoringEnabled || maxChars <= 0) return null
        // Prefer the focused application window so the non-focusable JARVIS
        // accessibility overlay does not become the source of the reading.
        val appWindow = windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused
        } ?: windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        }
        val root = appWindow?.root ?: rootInActiveWindow ?: return null
        val output = StringBuilder()
        val seen = HashSet<String>()
        var visitedNodes = 0

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 12 || visitedNodes >= 160 || output.length >= maxChars || !node.isVisibleToUser) return
            visitedNodes++

            // Skip sensitive/editable nodes and their descendants, not just their labels.
            if (node.isPassword || node.isEditable) return

            val candidates = listOf(
                node.text?.toString()?.trim().orEmpty(),
                node.contentDescription?.toString()?.trim().orEmpty()
            )
            candidates.forEach { value ->
                if (value.isNotBlank() && seen.add(value)) {
                    if (output.isNotEmpty()) output.append('\n')
                    val remaining = maxChars - output.length
                    if (remaining > 0) output.append(value.take(remaining))
                }
            }

            for (index in 0 until node.childCount) {
                if (output.length >= maxChars || visitedNodes >= 160) break
                visit(node.getChild(index), depth + 1)
            }
        }

        visit(root, 0)
        return output.toString().take(maxChars).ifBlank { null }
    }

    fun typeIntoFocusedField(value: String): Boolean {
        if (value.length > 2000) return false
        val root: AccessibilityNodeInfo = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!target.isEditable) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    companion object {
        @Volatile var instance: JarvisAccessibilityService? = null
            private set

        @Volatile var monitoringEnabled: Boolean = false
        val sessionActive = mutableStateOf(false)
        val activeAppPackage = mutableStateOf<String?>(null)
        val screenReadResult = mutableStateOf("A leitura da tela ainda não foi solicitada.")

        fun setSessionMonitoring(enabled: Boolean) {
            sessionActive.value = enabled
            monitoringEnabled = enabled
            activeAppPackage.value = null
            screenReadResult.value = if (enabled) {
                "A leitura da tela ainda não foi solicitada."
            } else {
                "Sessão encerrada. A leitura da tela foi limpa da memória."
            }
            instance?.let { service ->
                if (enabled) service.showReadOverlay() else service.hideReadOverlay()
            }
        }
    }
}
