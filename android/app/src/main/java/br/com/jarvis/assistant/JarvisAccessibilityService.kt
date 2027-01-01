package br.com.jarvis.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import br.com.jarvis.assistant.core.ScreenNode
import br.com.jarvis.assistant.core.ScreenReading
import br.com.jarvis.assistant.core.ScreenTreeReader
import br.com.jarvis.assistant.core.SessionState

/**
 * JARVIS Mobile Control. Fica inativo até o proprietário habilitá-lo manualmente nas
 * configurações de acessibilidade do Android, e só executa ações durante uma sessão ativa.
 */
class JarvisAccessibilityService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlay: LinearLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var statusLine: TextView? = null
    private var feedbackLine: TextView? = null
    private var readButton: TextView? = null
    private var ocrButton: TextView? = null
    private var voiceButton: TextView? = null
    private var pauseButton: TextView? = null
    private var endButton: TextView? = null
    private val launchableCache = HashMap<String, Boolean>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        android.util.Log.i("JarvisA11y", "serviço de acessibilidade conectado")
        instance = this
        connected.value = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        refreshOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Observa somente o pacote do aplicativo em primeiro plano durante uma sessão.
        // Nenhum texto da janela é lido aqui; a leitura só acontece por pedido explícito.
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (JarvisSession.state.value == SessionState.INACTIVE) return
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        // Só conta a janela que o usuário está usando de fato. Painéis que outros apps desenham por
        // cima da tela inicial (ex.: o feed do Google) não viram o "app em primeiro plano".
        // A janela ativa pode demorar alguns milissegundos para trocar, então conferimos de novo.
        if (activeWindowPackage() == pkg) acceptForeground(pkg)
        else mainHandler.postDelayed({ if (activeWindowPackage() == pkg) acceptForeground(pkg) }, 400)
    }

    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun activeWindowPackage(): String? = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()

    private fun acceptForeground(pkg: String) {
        if (JarvisSession.state.value == SessionState.INACTIVE) return
        val launchable = launchableCache.getOrPut(pkg) { AppCatalog.isLaunchable(this, pkg) }
        if (launchable) JarvisSession.onForegroundApp(pkg)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        android.util.Log.i("JarvisA11y", "serviço de acessibilidade encerrado")
        removeOverlay()
        if (instance === this) {
            instance = null
            connected.value = false
        }
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        removeOverlay()
        if (instance === this) {
            instance = null
            connected.value = false
        }
        return super.onUnbind(intent)
    }

    // ---------------------------------------------------------------- Navegação global

    private fun guard(description: String): Boolean {
        if (!JarvisSession.isActive) {
            JarvisSession.record("$description bloqueado: ${JarvisSession.blockedReason()}", false)
            return false
        }
        return true
    }

    fun goBack(): Boolean = global(GLOBAL_ACTION_BACK, "Voltar")
    fun goHome(): Boolean = global(GLOBAL_ACTION_HOME, "Tela inicial")
    fun openRecents(): Boolean = global(GLOBAL_ACTION_RECENTS, "Aplicativos recentes")

    private fun global(action: Int, description: String): Boolean {
        if (!guard(description)) return false
        val ok = performGlobalAction(action)
        JarvisSession.record(if (ok) "$description executado" else "Falha em $description", ok)
        return ok
    }

    // ---------------------------------------------------------------- Gestos

    /** Toque real por gesto de acessibilidade. [onDone] informa se o Android concluiu o gesto. */
    fun tap(x: Float, y: Float, onDone: ((Boolean) -> Unit)? = null): Boolean {
        if (!guard("Toque")) { onDone?.invoke(false); return false }
        val size = screenSize()
        if (x < 0 || y < 0 || x > size.first || y > size.second) {
            JarvisSession.record("Toque recusado: coordenada (${x.toInt()}, ${y.toInt()}) fora da tela ${size.first}x${size.second}", false)
            onDone?.invoke(false)
            return false
        }
        showTouchIndicator(x, y)
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatch(gesture, "Toque em (${x.toInt()}, ${y.toInt()})", onDone)
    }

    /**
     * Rolagem por gesto. [directionUp] = "rolar para cima": revela o conteúdo acima,
     * portanto o dedo desliza de cima para baixo.
     */
    fun scroll(x: Float, y: Float, directionUp: Boolean, onDone: ((Boolean) -> Unit)? = null): Boolean {
        if (!guard("Rolagem")) { onDone?.invoke(false); return false }
        val size = screenSize()
        val distance = size.second * 0.35f
        val startY = y.coerceIn(1f, size.second - 1f)
        val endY = (if (directionUp) startY + distance else startY - distance).coerceIn(1f, size.second - 1f)
        val cx = x.coerceIn(1f, size.first - 1f)
        val path = Path().apply { moveTo(cx, startY); lineTo(cx, endY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 400))
            .build()
        showTouchIndicator(cx, startY)
        return dispatch(gesture, if (directionUp) "Rolagem para cima" else "Rolagem para baixo", onDone)
    }

    /** Rola a lista principal da tela; usa a ação de acessibilidade e, se não houver, um gesto. */
    fun scrollScreen(directionUp: Boolean, onDone: ((Boolean) -> Unit)? = null): Boolean {
        if (!guard("Rolagem")) { onDone?.invoke(false); return false }
        val root = appRoot()
        val target = root?.let { findLargestScrollable(it) }
        if (target != null) {
            val action = if (directionUp) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            if (target.performAction(action)) {
                val r = Rect().also { target.getBoundsInScreen(it) }
                showTouchIndicator(r.exactCenterX(), r.exactCenterY())
                JarvisSession.record(if (directionUp) "Lista rolada para cima" else "Lista rolada para baixo", true)
                onDone?.invoke(true)
                return true
            }
        }
        val size = screenSize()
        return scroll(size.first / 2f, if (directionUp) size.second * 0.3f else size.second * 0.7f, directionUp, onDone)
    }

    private fun dispatch(gesture: GestureDescription, description: String, onDone: ((Boolean) -> Unit)?): Boolean {
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                JarvisSession.record("$description concluído", true)
                onDone?.invoke(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                JarvisSession.record("$description cancelado pelo Android", false)
                onDone?.invoke(false)
            }
        }, main)
        if (!accepted) {
            JarvisSession.record("$description não foi aceito pelo Android", false)
            onDone?.invoke(false)
        }
        return accepted
    }

    // ---------------------------------------------------------------- Toque por rótulo e digitação

    /** Toca no botão, menu ou texto visível cujo rótulo corresponde ao pedido. */
    fun clickByLabel(label: String): Boolean {
        if (!guard("Toque em \"$label\"")) return false
        val reading = readScreen(updateSession = false)
        val element = ScreenTreeReader.findByLabel(reading, label)
        if (element == null) {
            JarvisSession.record("Não encontrei \"$label\" na tela atual", false)
            return false
        }
        val node = (element.node as? NodeAdapter)?.info
        var clickable = node
        var depth = 0
        while (clickable != null && !clickable.isClickable && depth < 6) {
            clickable = clickable.parent
            depth++
        }
        showTouchIndicator(element.centerX.toFloat(), element.centerY.toFloat())
        if (clickable != null && clickable.isClickable && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            JarvisSession.record("Toque em \"${element.label}\" executado", true)
            return true
        }
        return tap(element.centerX.toFloat(), element.centerY.toFloat())
    }

    /** Digita somente em campo editável focado que não seja de senha. */
    fun typeIntoFocusedField(value: String): Boolean {
        if (!guard("Digitação")) return false
        if (value.isBlank() || value.length > 2000) {
            JarvisSession.record("Digitação recusada: texto vazio ou maior que 2.000 caracteres", false)
            return false
        }
        val target = appRoot()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (target == null || !target.isEditable) {
            JarvisSession.record("Digitação recusada: toque primeiro em um campo de texto", false)
            return false
        }
        if (target.isPassword) {
            JarvisSession.record("Digitação recusada: o JARVIS não digita em campos de senha", false)
            return false
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        // O conteúdo digitado não é registrado; apenas o tamanho.
        JarvisSession.record(if (ok) "Texto digitado (${value.length} caracteres)" else "O campo recusou a digitação", ok)
        return ok
    }

    // ---------------------------------------------------------------- Leitura da tela

    private fun appRoot(): AccessibilityNodeInfo? {
        val list = try { windows } catch (_: Exception) { emptyList<AccessibilityWindowInfo>() }
        val appWindow = list.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
            ?: list.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
            ?: list.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        return appWindow?.root ?: rootInActiveWindow
    }

    /** Lê textos, botões, campos, menus e títulos do aplicativo em primeiro plano. */
    fun readScreen(updateSession: Boolean = true): ScreenReading {
        if (!JarvisSession.isActive) {
            val empty = ScreenReading(emptyList(), 0, 0, false)
            if (updateSession) JarvisSession.record("Leitura bloqueada: ${JarvisSession.blockedReason()}", false)
            return empty
        }
        val root = appRoot()
        val reading = ScreenTreeReader.read(root?.let { NodeAdapter(it) })
        if (updateSession) {
            val appName = AppCatalog.label(this, root?.packageName?.toString())
            JarvisSession.lastReading.value = reading
            JarvisSession.screenReadResult.value = "[$appName] " + reading.summary()
            JarvisSession.record("Tela lida: ${reading.elements.size} elementos identificados em $appName", !reading.isEmpty)
        }
        return reading
    }

    /** Compatibilidade com a versão anterior: retorna somente o texto lido. */
    fun readCurrentScreenText(maxChars: Int = 3000): String? =
        readScreen(updateSession = false).asText(maxChars).ifBlank { null }

    /**
     * Captura a tela pela API de acessibilidade (Android 11+) e reconhece o texto com OCR local.
     * A imagem fica só na memória e é descartada logo após o OCR.
     */
    fun ocrScreen(onResult: (Boolean, String) -> Unit) {
        if (!JarvisSession.isActive) {
            onResult(false, JarvisSession.blockedReason())
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(false, "Captura pela acessibilidade exige Android 11 ou superior. Use a captura autorizada (MediaProjection).")
            return
        }
        overlay?.visibility = View.INVISIBLE
        main.postDelayed({ takeScreenshotForOcr(onResult) }, 250)
    }

    @SuppressLint("NewApi")
    private fun takeScreenshotForOcr(onResult: (Boolean, String) -> Unit) {
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    overlay?.visibility = View.VISIBLE
                    val buffer = screenshot.hardwareBuffer
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                    val bitmap = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                    hardware?.recycle()
                    buffer.close()
                    if (bitmap == null) {
                        onResult(false, "Não foi possível converter a captura de tela.")
                        return
                    }
                    OcrEngine.recognize(bitmap, onResult)
                }

                override fun onFailure(errorCode: Int) {
                    overlay?.visibility = View.VISIBLE
                    val reason = when (errorCode) {
                        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "aguarde um segundo entre capturas"
                        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "o serviço não tem acesso de captura"
                        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "o aplicativo protege a tela contra captura"
                        else -> "código $errorCode"
                    }
                    onResult(false, "O Android recusou a captura: $reason.")
                }
            })
        } catch (e: Exception) {
            overlay?.visibility = View.VISIBLE
            onResult(false, "Falha na captura: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun findLargestScrollable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val rect = Rect()
        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser) continue
            if (node.isScrollable) {
                node.getBoundsInScreen(rect)
                val area = rect.width() * rect.height()
                if (area > bestArea) { bestArea = area; best = node }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return best
    }

    private fun screenSize(): Pair<Int, Int> {
        val wm = windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    // ---------------------------------------------------------------- Etiqueta flutuante

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun chip(label: String, bg: Int, fg: Int, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(fg)
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(7), dp(9), dp(7))
            contentDescription = description
            background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(12).toFloat() }
            setOnClickListener { onClick() }
        }

    fun isOverlayShown(): Boolean = overlay != null

    /** Esconde a etiqueta flutuante por instantes para que ela não apareça em capturas de tela. */
    fun setOverlayHidden(hidden: Boolean) {
        main.post { overlay?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE }
    }

    /** Mostra ou esconde a etiqueta flutuante conforme o estado da sessão. */
    fun refreshOverlay() {
        main.post {
            if (JarvisSession.state.value == SessionState.INACTIVE) {
                removeOverlay()
                return@post
            }
            if (overlay == null) createOverlay()
            updateOverlayState()
        }
    }

    private fun createOverlay() {
        val wm = windowManager ?: return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(AndroidColor.argb(235, 6, 22, 38))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), AndroidColor.rgb(48, 196, 225))
            }
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        val header = TextView(this).apply {
            textSize = 11f
            setTextColor(AndroidColor.rgb(98, 242, 208))
            setPadding(dp(4), dp(2), dp(4), dp(4))
            contentDescription = "JARVIS: indicador de controle ativo. Arraste para mover."
        }
        val feedback = TextView(this).apply {
            textSize = 10f
            maxLines = 2
            setTextColor(AndroidColor.rgb(200, 230, 242))
            setPadding(dp(4), 0, dp(4), dp(6))
            maxWidth = dp(240)
        }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cyan = AndroidColor.rgb(18, 58, 84)
        val white = AndroidColor.rgb(224, 249, 255)
        val read = chip("LER TELA", cyan, white, "JARVIS: ler texto visível do aplicativo atual") { overlayRead() }
        val ocr = chip("OCR", cyan, white, "JARVIS: capturar a tela e reconhecer texto por OCR") { overlayOcr() }
        val voice = chip("VOZ", cyan, white, "JARVIS: ouvir um comando de voz") { overlayVoice() }
        val pause = chip("PAUSAR", AndroidColor.rgb(92, 72, 24), AndroidColor.rgb(255, 236, 190), "JARVIS: pausar ou retomar a sessão") {
            if (JarvisSession.state.value == SessionState.PAUSED) JarvisSession.resume() else JarvisSession.pause()
        }
        val end = chip("ENCERRAR", AndroidColor.rgb(92, 34, 48), AndroidColor.rgb(255, 224, 224), "JARVIS: encerrar sessão e ocultar o controle flutuante") {
            JarvisSession.end(this)
        }
        val lp = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(5); topMargin = dp(4) } }
        row1.addView(read, lp()); row1.addView(ocr, lp()); row1.addView(voice, lp())
        row2.addView(pause, lp()); row2.addView(end, lp())
        panel.addView(header); panel.addView(feedback); panel.addView(row1); panel.addView(row2)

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
            x = dp(10)
            y = dp(96)
        }
        attachDrag(header, panel, params)
        try {
            wm.addView(panel, params)
            overlay = panel
            overlayParams = params
            statusLine = header; feedbackLine = feedback
            readButton = read; ocrButton = ocr; voiceButton = voice; pauseButton = pause; endButton = end
            overlayVisible.value = true
        } catch (_: Exception) {
            overlay = null
            overlayVisible.value = false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(handle: View, panel: View, params: WindowManager.LayoutParams) {
        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { startX = params.x; startY = params.y; touchX = event.rawX; touchY = event.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    // Gravidade END: mover o dedo para a direita diminui o deslocamento x.
                    params.x = (startX - (event.rawX - touchX)).toInt().coerceAtLeast(0)
                    params.y = (startY + (event.rawY - touchY)).toInt().coerceAtLeast(0)
                    try { windowManager?.updateViewLayout(panel, params) } catch (_: Exception) {}
                    true
                }
                else -> false
            }
        }
    }

    private fun updateOverlayState() {
        val paused = JarvisSession.state.value == SessionState.PAUSED
        val listening = JarvisVoice.state.value == JarvisVoice.State.LISTENING
        val capture = ScreenCaptureService.active.value
        statusLine?.text = buildString {
            append(if (paused) "● JARVIS • SESSÃO PAUSADA" else "● JARVIS • CONTROLE ATIVO")
            if (listening) append(" • MICROFONE")
            if (capture) append(" • TELA COMPARTILHADA")
        }
        statusLine?.setTextColor(if (paused) AndroidColor.rgb(255, 195, 107) else AndroidColor.rgb(98, 242, 208))
        pauseButton?.text = if (paused) "RETOMAR" else "PAUSAR"
        voiceButton?.text = if (listening) "OUVINDO…" else "VOZ"
        val alpha = if (paused) 0.45f else 1f
        readButton?.alpha = alpha; ocrButton?.alpha = alpha; voiceButton?.alpha = alpha
        feedbackLine?.text = JarvisSession.lastFeedback.value
    }

    /** Atualiza a linha de retorno visual da etiqueta flutuante após cada ação. */
    fun showFeedback(message: String, success: Boolean) {
        main.post {
            feedbackLine?.text = message
            feedbackLine?.setTextColor(if (success) AndroidColor.rgb(200, 230, 242) else AndroidColor.rgb(255, 170, 170))
            updateOverlayState()
        }
    }

    private fun overlayRead() {
        if (!JarvisSession.isActive) { JarvisSession.record(JarvisSession.blockedReason(), false); return }
        readButton?.text = "LENDO…"
        val reading = readScreen(updateSession = true)
        readButton?.text = if (reading.isEmpty) "SEM TEXTO" else "LIDO ✓"
        main.postDelayed({ readButton?.text = "LER TELA" }, 2500)
        JarvisSpeaker.speak(this, reading.summary(), fixa = false)
    }

    private fun overlayOcr() {
        if (!JarvisSession.isActive) { JarvisSession.record(JarvisSession.blockedReason(), false); return }
        ocrButton?.text = "OCR…"
        CommandExecutor(this).execute(ParsedCommand(VoiceCommand.READ_SCREEN_OCR), speak = true) {
            ocrButton?.text = "OCR"
        }
    }

    private fun overlayVoice() {
        if (!JarvisSession.isActive) { JarvisSession.record(JarvisSession.blockedReason(), false); return }
        JarvisVoice.listen(this, onState = { updateOverlayState() }) { result ->
            CommandExecutor(this).executeSpoken(result, speak = true) { }
        }
    }

    private fun removeOverlay() {
        val view = overlay ?: return
        try { windowManager?.removeView(view) } catch (_: Exception) {}
        overlay = null
        overlayParams = null
        statusLine = null; feedbackLine = null
        readButton = null; ocrButton = null; voiceButton = null; pauseButton = null; endButton = null
        overlayVisible.value = false
    }

    /** Indicador visual breve no ponto onde o JARVIS tocou ou iniciou uma rolagem. */
    private fun showTouchIndicator(x: Float, y: Float) {
        val wm = windowManager ?: return
        main.post {
            val sizePx = dp(44)
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(AndroidColor.argb(90, 66, 217, 245))
                    setStroke(dp(3), AndroidColor.rgb(66, 217, 245))
                }
            }
            val params = WindowManager.LayoutParams(
                sizePx, sizePx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = (x - sizePx / 2).toInt()
                this.y = (y - sizePx / 2).toInt()
            }
            try {
                wm.addView(dot, params)
                main.postDelayed({ try { wm.removeView(dot) } catch (_: Exception) {} }, 700)
            } catch (_: Exception) {
                // Sem indicador visual se o Android recusar a janela; a ação segue registrada.
            }
        }
    }

    /** Testes instrumentados: aciona os mesmos listeners dos botões da etiqueta flutuante. */
    internal fun clickOverlayButtonForTest(name: String): Boolean {
        val target = when (name) {
            "read" -> readButton
            "ocr" -> ocrButton
            "voice" -> voiceButton
            "pause" -> pauseButton
            "end" -> endButton
            else -> null
        } ?: return false
        return target.performClick()
    }

    internal fun overlayHeaderText(): String = statusLine?.text?.toString().orEmpty()

    companion object {
        @Volatile var instance: JarvisAccessibilityService? = null
            private set

        val connected = androidx.compose.runtime.mutableStateOf(false)
        val overlayVisible = androidx.compose.runtime.mutableStateOf(false)
    }

    /** Adaptador entre o nó de acessibilidade do Android e o leitor testável da tela. */
    private class NodeAdapter(val info: AccessibilityNodeInfo) : ScreenNode {
        private val bounds = Rect().also { info.getBoundsInScreen(it) }
        override val text: String? get() = info.text?.toString()
        override val contentDescription: String? get() = info.contentDescription?.toString()
        override val hintText: String? get() = info.hintText?.toString()
        override val className: String? get() = info.className?.toString()
        override val isVisible: Boolean get() = info.isVisibleToUser
        override val isPassword: Boolean get() = info.isPassword
        override val isEditable: Boolean get() = info.isEditable
        override val isClickable: Boolean get() = info.isClickable
        override val isCheckable: Boolean get() = info.isCheckable
        override val isChecked: Boolean get() = info.isChecked
        override val isHeading: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.isHeading
        override val isScrollable: Boolean get() = info.isScrollable
        override val centerX: Int get() = bounds.centerX()
        override val centerY: Int get() = bounds.centerY()
        override val childCount: Int get() = info.childCount
        override fun child(index: Int): ScreenNode? = info.getChild(index)?.let { NodeAdapter(it) }
    }
}
