package br.com.jarvis.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.mutableStateOf

/**
 * JARVIS Mobile Control. It is inactive until the owner explicitly enables
 * this accessibility service in Android Settings.
 */
class JarvisAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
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
        if (instance === this) {
            instance = null
            monitoringEnabled = false
            activeAppPackage.value = null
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

    /**
     * Reads a bounded text summary from the currently visible accessibility tree.
     * This runs only after an explicit user action during an active JARVIS session.
     * Password and editable input nodes are deliberately excluded.
     */
    fun readCurrentScreenText(maxChars: Int = 3000): String? {
        if (!monitoringEnabled || maxChars <= 0) return null
        val root = rootInActiveWindow ?: return null
        val output = StringBuilder()
        val seen = HashSet<String>()
        var visitedNodes = 0

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 12 || visitedNodes >= 160 || output.length >= maxChars) return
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
        val activeAppPackage = mutableStateOf<String?>(null)
    }
}
