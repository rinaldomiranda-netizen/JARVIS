package br.com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tela principal do JARVIS no tablet: o mesmo painel holográfico do JARVIS do computador.
 * O desenho vem de assets/hud (arquivos do computador copiados na compilação); os dados e
 * as ações passam pela ponte JavaScript "JarvisTablet" abaixo. Só carrega arquivos do próprio app.
 */
object TabletHud {
    /** Desligado só nos testes que conferem a tela clássica de conversa. */
    private val enabledState = androidx.compose.runtime.mutableStateOf(true)
    var enabled: Boolean
        get() = enabledState.value
        set(value) { enabledState.value = value }

    /** Tablet = menor lado da tela com pelo menos 600 dp. */
    fun isTablet(smallestWidthDp: Int) = enabled && !failed.value && smallestWidthDp >= 600

    /** Celular = holograma de pontos (assets/hud/celular.html), com menu no canto e falas sumindo atrás dele. */
    fun isPhoneHud(smallestWidthDp: Int) = enabled && !failed.value && smallestWidthDp < 600

    /** Módulos em órbita: os menus visíveis (Conversa é a própria tela; Desenvolvedor fica no botão do topo). */
    fun modules(): List<Pair<String, String>> {
        val visible = JarvisSettings.menus.value
        val names = mapOf(
            JarvisMenu.VISAO to "VISÃO", JarvisMenu.CONTROLE to "CONTROLE", JarvisMenu.COMPUTADOR to "COMPUTADOR",
            JarvisMenu.APPS to "APLICATIVOS", JarvisMenu.LOCAL to "LOCAL", JarvisMenu.ATUALIZACOES to "ATUALIZAR",
            JarvisMenu.VOZES to "VOZES", JarvisMenu.AJUSTES to "AJUSTES", JarvisMenu.DIAGNOSTICO to "DIAGNÓSTICO"
        )
        val list = mutableListOf<Pair<String, String>>()
        for ((menu, label) in names) {
            if (menu !in visible && menu !in JarvisMenu.ALWAYS) continue
            list += menu.id to label
            if (menu == JarvisMenu.COMPUTADOR && menu in visible) list += "casa" to "CASA"
        }
        return list
    }

    fun screenFor(id: String): Screen? = when (id) {
        "casa" -> Screen.COMPUTADOR
        else -> Screen.entries.firstOrNull { it.menu?.id == id }
    }

    /**
     * Modo técnico do painel (só para diagnóstico pelo cabo USB): letras separadas por vírgula,
     * como "lite", "sw" (desenho por software), "hw", "nopad", "noatmos". Vazio = padrão.
     */
    val mode = androidx.compose.runtime.mutableStateOf("")
    fun applyMode(value: String?) {
        if (value == null) return
        mode.value = value.lowercase().filter { it.isLetterOrDigit() || it == ',' }.take(60)
        failed.value = false; loaded.value = false
    }

    /** O painel já desenhou nesta execução. */
    val loaded = androidx.compose.runtime.mutableStateOf(false)
    /** O painel não carregou: usa a tela clássica até o app ser reaberto. */
    val failed = androidx.compose.runtime.mutableStateOf(false)

    fun state(): String {
        val listen = JarvisListener.state.value
        return when {
            JarvisAssistant.pending.value != null -> "alert"
            JarvisSpeaker.speaking.value -> "speaking"
            JarvisAssistant.thinking.value -> "thinking"
            listen == JarvisListener.State.LISTENING -> "listening"
            else -> "standby"
        }
    }
}

private val horaFmt = SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-BR"))

class TabletBridge(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var cachedTel: JSONObject? = null
    private var telAt = 0L

    private fun onMain(block: () -> Unit) = main.post(block)

    private fun telemetry(): JSONObject {
        val now = SystemClock.elapsedRealtime()
        cachedTel?.let { if (now - telAt < 1500) return it }
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 0
        val mem = ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        val memPct = if (mem.totalMem > 0) ((mem.totalMem - mem.availMem) * 100 / mem.totalMem).toInt() else 0
        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val diskPct = stat?.let { if (it.totalBytes > 0) ((it.totalBytes - it.availableBytes) * 100 / it.totalBytes).toInt() else 0 } ?: 0
        val rx = TrafficStats.getTotalRxBytes().coerceAtLeast(0)
        val tx = TrafficStats.getTotalTxBytes().coerceAtLeast(0)
        return JSONObject()
            .put("bateria", pct).put("memoria", memPct).put("armazenamento", diskPct)
            .put("rx", rx).put("tx", tx).put("uptime", now / 1000).put("time", now / 1000.0)
            .also { cachedTel = it; telAt = now }
    }

    private fun sub(nome: String, val_: String, s: String, v: Int) = JSONObject().put("nome", nome).put("val", val_).put("s", s).put("v", v)

    @JavascriptInterface
    fun estado(): String {
        val listen = JarvisListener.state.value
        val micOk = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val gemini = JarvisSettings.geminiConfigured.value
        val pc = PcBridge.estado.value
        val access = JarvisAccessibilityService.connected.value
        val luzes = PcBridge.casa.toList()
        val acesas = luzes.count { it.ligado }
        val update = JarvisUpdater.available.value

        val subs = JSONArray()
            .put(when {
                !micOk -> sub("Voz", "microfone sem permissão", "warn", 10)
                listen == JarvisListener.State.LISTENING -> sub("Voz", "microfone ligado", "live", 100)
                listen == JarvisListener.State.UNAVAILABLE -> sub("Voz", "indisponível", "warn", 20)
                else -> sub("Voz", listen.label.lowercase(), "ok", 60)
            })
            .put(if (gemini) sub("Inteligência", "Gemini ativo", "ok", 100) else sub("Inteligência", "falta a chave", "warn", 15))
            .put(if (access) sub("Controle do aparelho", "acessibilidade", "ok", 100) else sub("Controle do aparelho", "desligado", "off", 0))
            .put(when (pc) {
                PcBridge.Estado.ONLINE -> sub("Computador", "conectado", "ok", 100)
                PcBridge.Estado.PROCURANDO -> sub("Computador", "procurando", "live", 50)
                PcBridge.Estado.OFFLINE -> sub("Computador", "sem resposta", "warn", 20)
                PcBridge.Estado.SEM_PAR -> sub("Computador", "não conectado", "off", 0)
            })
            .put(when {
                luzes.isNotEmpty() -> sub("Casa", if (acesas == 0) "tudo apagado" else "$acesas acesa${if (acesas > 1) "s" else ""}", "ok", acesas * 100 / luzes.size)
                pc == PcBridge.Estado.ONLINE -> sub("Casa", "pelo computador", "ok", 40)
                else -> sub("Casa", "precisa do computador", "off", 0)
            })
            .put(if (update != null) sub("Atualizações", "nova v${update.versionName}", "warn", 50) else sub("Atualizações", "v${BuildConfig.VERSION_NAME} em dia", "ok", 100))

        val linhas = JSONArray()
        JarvisAssistant.lines.toList().takeLast(6).forEach { l ->
            val k = when (l.kind) {
                JarvisAssistant.Kind.USER -> "user"; JarvisAssistant.Kind.JARVIS -> "jarvis"
                JarvisAssistant.Kind.ACTION_OK -> "ok"; JarvisAssistant.Kind.ACTION_FAIL -> "bad"; JarvisAssistant.Kind.WARNING -> "warn"
            }
            linhas.put(JSONObject().put("k", k).put("t", l.text))
        }
        JarvisAssistant.pending.value?.let { linhas.put(JSONObject().put("k", "warn").put("t", it.question)) }

        val atividade = JSONArray()
        JarvisSession.actions.toList().take(12).forEach { a ->
            atividade.put(JSONObject().put("h", horaFmt.format(Date(a.timestampMillis))).put("t", a.description).put("ok", a.success))
        }

        val alertas = JSONArray()
        if (!micOk) alertas.put(JSONObject().put("sev", "warn").put("t", "Microfone sem permissão: toque no microfone para autorizar."))
        if (!gemini) alertas.put(JSONObject().put("sev", "warn").put("t", "Inteligência desligada: coloque a chave do Gemini em Desenvolvedor RMD."))
        JarvisSpeaker.mainVoiceProblem.value?.let { alertas.put(JSONObject().put("sev", "bad").put("t", it)) }
        update?.let { alertas.put(JSONObject().put("sev", "info").put("t", "Nova versão ${it.versionName}: toque em ATUALIZAR.")) }
        PcBridge.autoPar.value.takeIf { it.isNotBlank() }?.let { alertas.put(JSONObject().put("sev", "warn").put("t", it).put("abrir", "computador")) }
        if (!access) alertas.put(JSONObject().put("sev", "warn").put("t", "Controle do celular desligado: toque aqui para ligar.").put("abrir", "controle"))
        if (pc == PcBridge.Estado.OFFLINE) alertas.put(JSONObject().put("sev", "warn").put("t", "Computador sem resposta."))
        if (alertas.length() == 0) alertas.put(JSONObject().put("sev", "ok").put("t", "Todos os sistemas operacionais."))
        alertas.put(JSONObject().put("sev", "info").put("t", if (JarvisSettings.wakeWord.value) "Diga \"Jarvis\" e o pedido." else "Fale naturalmente; estou ouvindo."))

        val modulos = JSONArray()
        TabletHud.modules().forEach { (id, label) ->
            val o = JSONObject().put("id", id).put("label", label)
            if (id == "atualizacoes" && update != null) o.put("badge", "1")
            modulos.put(o)
        }

        // Modo Casa: botões das luzes no painel (celular em casa; tablet sempre).
        val casaJs = JSONObject().put("ativo", ModoCasa.ativo.value && pc != PcBridge.Estado.SEM_PAR)
            .put("situacao", ModoCasa.situacao.value).put("estado", PcBridge.casaEstado.value)
        val luzesJs = JSONArray()
        luzes.forEach { l -> luzesJs.put(JSONObject().put("id", l.id).put("nome", l.nome).put("comodo", l.comodo).put("ligado", l.ligado).put("ok", l.disponivel)) }
        casaJs.put("luzes", luzesJs)

        val heard = JarvisListener.heard.value
        return JSONObject()
            .put("casa", casaJs)
            .put("tema", JarvisSettings.theme.value.id)
            .put("empresa", JarvisSettings.company.value.ifBlank { "RMD" })
            .put("versao", BuildConfig.VERSION_NAME)
            .put("estado", TabletHud.state())
            .put("emocao", JarvisAssistant.emocaoRecente())
            .put("sub", if (TabletHud.state() == "listening" && heard.isNotBlank()) heard.take(40) else null)
            .put("modulos", modulos).put("subsistemas", subs).put("linhas", linhas)
            .put("pendente", JarvisAssistant.pending.value != null)
            .put("microfone", if (!micOk) "MICROFONE SEM PERMISSÃO" else if (listen == JarvisListener.State.LISTENING) "MICROFONE LIGADO" else "MICROFONE " + listen.label)
            .put("cerebro", if (gemini) "INTELIGÊNCIA GEMINI ATIVA" else "INTELIGÊNCIA DESLIGADA")
            .put("pc", when (pc) { PcBridge.Estado.ONLINE -> "PC ONLINE"; PcBridge.Estado.SEM_PAR -> "PC NÃO CONECTADO"; else -> "PC " + pc.label.uppercase().take(18) })
            .put("nivel", JarvisListener.level.value.toDouble())
            .put("telemetria", telemetry())
            .put("atividade", atividade).put("alertas", alertas)
            .toString()
    }

    @JavascriptInterface
    fun enviar(texto: String) {
        val t = texto.trim().take(2000)
        if (t.isNotEmpty()) onMain { JarvisAssistant.handle(context, t, spoken = false) }
    }

    @JavascriptInterface
    fun falar() = onMain {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            TabletHudActions.requestMic?.invoke()
        } else JarvisListener.listenNow(context)
    }

    @JavascriptInterface
    fun abrir(id: String) = onMain {
        if (id == "desenvolvedor") JarvisNav.go(Screen.DESENVOLVEDOR)
        else TabletHud.screenFor(id)?.let { JarvisNav.go(it) }
    }

    /** Botão de luz do Modo Casa: alterna a luz (liga/desliga). */
    /** Botão de luz do Modo Casa: manda o estado que o botão mostra ("ligar"/"desligar"), não "alternar". */
    @JavascriptInterface
    fun luz(id: String, acao: String) = onMain {
        val a = if (acao == "ligar" || acao == "desligar") acao else "alternar"
        if (id.isNotBlank()) PcBridge.comandarCasa(context, id.take(120), a)
    }

    @JavascriptInterface
    fun luzes(acao: String) = onMain { if (acao == "ligar" || acao == "desligar") PcBridge.comandarCasa(context, "todas", acao) }

    @JavascriptInterface
    fun confirmar(sim: Boolean) = onMain { JarvisAssistant.confirmPending(context, sim) }

    /** O painel avisa que desenhou tudo; sem esse aviso o app volta para a tela clássica. */
    @JavascriptInterface
    fun pronto() = onMain { TabletHud.loaded.value = true }

    @JavascriptInterface
    fun erro(texto: String) { android.util.Log.e("JarvisHud", texto.take(500)) }
}

/** Ações que dependem da tela atual (pedido de permissão). */
object TabletHudActions { var requestMic: (() -> Unit)? = null }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TabletHudScreen(env: JarvisEnv, pagina: String = "tablet.html") {
    val context = env.context
    TabletHudActions.requestMic = { env.request(Manifest.permission.RECORD_AUDIO) }
    val loader = remember {
        val assets = WebViewAssetLoader.AssetsPathHandler(context)
        // Tipo de cada arquivo declarado à mão: alguns Androids entregam .js como texto e o painel não roda.
        val handler = WebViewAssetLoader.PathHandler { path ->
            assets.handle(path)?.let { r ->
                val mime = when (path.substringAfterLast('.', "").lowercase()) {
                    "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"
                    "woff2" -> "font/woff2"; "ttf" -> "font/ttf"; "svg" -> "image/svg+xml"; "png" -> "image/png"
                    else -> r.mimeType
                }
                WebResourceResponse(mime, if (mime.startsWith("text/")) "utf-8" else null, r.data)
            }
        }
        WebViewAssetLoader.Builder().addPathHandler("/assets/", handler).build()
    }
    val modo = TabletHud.mode.value
    val webView = remember(modo, pagina) {
        WebView(context).apply {
            if ("sw" in modo.split(',')) setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            if ("hw" in modo.split(',')) setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
            setBackgroundColor(android.graphics.Color.rgb(1, 4, 9))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            // O painel já tem as próprias cores (claro, médio e escuro): o Android não deve escurecer por cima.
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING)) {
                androidx.webkit.WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
            }
            // Androids 10 a 12 (e o "forçar modo escuro" das opções do desenvolvedor) apagam as cores do painel.
            if (android.os.Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT in 29..32) settings.forceDark = android.webkit.WebSettings.FORCE_DARK_OFF
            @Suppress("DEPRECATION")
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.FORCE_DARK)) {
                androidx.webkit.WebSettingsCompat.setForceDark(settings, androidx.webkit.WebSettingsCompat.FORCE_DARK_OFF)
            }
            isVerticalScrollBarEnabled = false
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
                // Nunca sai do próprio app: nenhum link externo abre dentro do painel.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.host != WebViewAssetLoader.DEFAULT_DOMAIN
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                    android.util.Log.i("JarvisHud", "${m.messageLevel()} ${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()} ${m.message()}")
                    return true
                }
            }
            addJavascriptInterface(TabletBridge(context), "JarvisTablet")
            loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/hud/$pagina" + if (modo.isNotEmpty()) "?modo=$modo" else "")
        }
    }
    androidx.compose.runtime.LaunchedEffect(modo, pagina) {
        kotlinx.coroutines.delay(10_000)
        if (!TabletHud.loaded.value) {
            android.util.Log.e("JarvisHud", "painel não carregou em 10 s; voltando para a tela clássica")
            JarvisSession.record("Painel holográfico não carregou; usando a tela clássica", false)
            TabletHud.failed.value = true
        }
    }
    // Modo Casa: confere se está em casa a cada ~16 segundos e, em casa, atualiza as luzes a cada 8 segundos.
    androidx.compose.runtime.LaunchedEffect(pagina) {
        var n = 0
        while (true) {
            if (n % 2 == 0) ModoCasa.verificar(context)   // a cada ~16 s com o painel na tela
            if (n % 5 == 0) PcBridge.enviarDiagnostico(context)
            if (ModoCasa.ativo.value && PcBridge.conectado(context)) PcBridge.atualizarCasa(context)
            n++
            kotlinx.coroutines.delay(8_000)
        }
    }
    DisposableEffect(webView) {
        webView.onResume()
        onDispose { webView.onPause() }
    }
    val mod = if ("nopad" in modo.split(',')) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()
    androidx.compose.runtime.key(webView) {
        AndroidView(factory = { webView }, modifier = mod.testTag("tablet_hud"), onRelease = { it.destroy() })
    }
}
