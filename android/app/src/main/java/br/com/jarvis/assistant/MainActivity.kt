package br.com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.CompositionLocalProvider

val APP_VERSION: String = BuildConfig.VERSION_NAME

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        JarvisSettings.load(this)
        JarvisSpeaker.init(this)
        JarvisUpdater.checkOnOpen(this)
        TabletHud.applyMode(intent?.getStringExtra("hud_modo"))
        setContent { JarvisApp() }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        TabletHud.applyMode(intent.getStringExtra("hud_modo"))
    }

    override fun onResume() {
        super.onResume()
        // A escuta contínua só funciona com a tela do JARVIS aberta.
        if (JarvisSettings.continuousListening.value) JarvisListener.start(this)
        PcBridge.buscarAvisosAgora(this)
        JarvisUpdater.checkOnResume(this)
        VigiaCasa.iniciar(this)
        PcBridge.informarPresencaAgora(this)
        PcBridge.autoParearSeNecessario(this)
    }

    override fun onPause() {
        super.onPause()
        JarvisListener.stop()
    }

    override fun onStop() {
        super.onStop()
        JarvisSettings.lock()
        // A prévia da câmera só existe com o JARVIS visível: ao sair da tela, a câmera é desligada.
        if (JarvisSession.cameraOn.value) {
            JarvisSession.cameraOn.value = false
            JarvisSession.record("Câmera desligada ao sair da tela do JARVIS", true)
        }
    }
}

/** Telas do aplicativo. O menu é vertical, com botões grandes. */
enum class Screen(val title: String, val menu: JarvisMenu?, val icon: ImageVector) {
    INICIO("Conversa", JarvisMenu.CONVERSA, Icons.AutoMirrored.Filled.Chat),
    MENU("Menu", null, Icons.Filled.Menu),
    CONTROLE("Controle do celular", JarvisMenu.CONTROLE, Icons.Filled.PhoneAndroid),
    COMPUTADOR("Computador", JarvisMenu.COMPUTADOR, Icons.Filled.Computer),
    APPS("Abrir aplicativos", JarvisMenu.APPS, Icons.Filled.Apps),
    VISAO("Visão", JarvisMenu.VISAO, Icons.Filled.Visibility),
    LOCAL("Localização e rotas", JarvisMenu.LOCAL, Icons.Filled.Place),
    ATUALIZACOES("Atualizações", JarvisMenu.ATUALIZACOES, Icons.Filled.SystemUpdate),
    VOZES("Vozes da casa", JarvisMenu.VOZES, Icons.Filled.RecordVoiceOver),
    AJUSTES("Ajustes", JarvisMenu.AJUSTES, Icons.Filled.Settings),
    DESENVOLVEDOR("Desenvolvedor RMD", JarvisMenu.DESENVOLVEDOR, Icons.Filled.DeveloperMode),
    DIAGNOSTICO("Diagnóstico", JarvisMenu.DIAGNOSTICO, Icons.Filled.MonitorHeart),
    FOTO("Câmera do JARVIS", null, Icons.Filled.PhotoCamera)
}

object JarvisNav {
    val screen = mutableStateOf(Screen.INICIO)

    fun go(target: Screen) {
        if (screen.value == Screen.DESENVOLVEDOR && target != Screen.DESENVOLVEDOR) JarvisSettings.lock()
        screen.value = target
    }

    /** No tablet o painel principal tem todos os módulos, então "voltar" leva direto a ele. */
    var tablet = false

    fun back() = go(if (screen.value == Screen.MENU || tablet) Screen.INICIO else Screen.MENU)
}

/** Situação de cada permissão de tempo de execução. */
enum class PermissionStatus(val label: String) {
    GRANTED("AUTORIZADA"), NOT_REQUESTED("NÃO SOLICITADA"), DENIED("NEGADA"), PERMANENTLY_DENIED("NEGADA • ABRIR CONFIGURAÇÕES")
}

data class JarvisPermission(val permission: String, val title: String, val purpose: String)

fun jarvisPermissions(): List<JarvisPermission> = buildList {
    add(JarvisPermission(Manifest.permission.RECORD_AUDIO, "Microfone", "Ouvir “Jarvis” e os comandos, só com a tela do JARVIS aberta."))
    add(JarvisPermission(Manifest.permission.CAMERA, "Câmera", "Prévia e OCR local, só enquanto a câmera estiver ligada."))
    add(JarvisPermission(Manifest.permission.ACCESS_FINE_LOCATION, "Localização precisa", "GPS real para posição e rotas."))
    add(JarvisPermission(Manifest.permission.ACCESS_COARSE_LOCATION, "Localização aproximada", "Posição aproximada quando o GPS preciso não for autorizado."))
    if (Build.VERSION.SDK_INT >= 33) add(JarvisPermission(Manifest.permission.POST_NOTIFICATIONS, "Notificações", "Aviso visível enquanto a captura de tela estiver ativa."))
}

fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val expected = ComponentName(context, JarvisAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabled)
    for (item in splitter) {
        val cn = ComponentName.unflattenFromString(item)
        if (cn != null && cn == expected) return true
    }
    return false
}

fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** O que as telas precisam do Android: permissões, captura de tela e atualização de estado. */
class JarvisEnv(
    val context: Context,
    val tick: Int,
    val asked: Set<String>,
    private val activity: Activity?,
    private val launchPermissions: (Array<String>) -> Unit,
    val launchCapture: () -> Unit
) {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun statusOf(p: String): PermissionStatus = when {
        tick < 0 -> PermissionStatus.NOT_REQUESTED
        granted(p) -> PermissionStatus.GRANTED
        p !in asked -> PermissionStatus.NOT_REQUESTED
        activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, p) -> PermissionStatus.DENIED
        else -> PermissionStatus.PERMANENTLY_DENIED
    }
    fun request(vararg perms: String) {
        if (perms.any { statusOf(it) == PermissionStatus.PERMANENTLY_DENIED }) openAppSettings(context) else launchPermissions(arrayOf(*perms))
    }
    val micGranted get() = granted(Manifest.permission.RECORD_AUDIO)
}

fun resultText(r: CommandResult) = (if (r.success) "✓ " else "✕ ") + r.message

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun JarvisApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    var tick by remember { mutableIntStateOf(0) }
    val asked = remember { mutableStateOf(setOf<String>()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        asked.value = asked.value + result.keys
        result.forEach { (perm, ok) ->
            val name = jarvisPermissions().firstOrNull { it.permission == perm }?.title ?: perm
            JarvisSession.record(if (ok) "Permissão autorizada: $name" else "Permissão negada: $name", ok)
            if (ok && perm == Manifest.permission.RECORD_AUDIO && JarvisSettings.continuousListening.value) JarvisListener.start(context)
        }
        tick++
    }
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenCaptureService.start(context, result.resultCode, data)
            JarvisSession.record("Captura de tela autorizada pelo proprietário", true)
        } else {
            ScreenCaptureService.status.value = "Captura de tela recusada no aviso do Android."
            JarvisSession.record("Captura de tela recusada", false)
        }
    }
    val env = JarvisEnv(context, tick, asked.value, activity, { permissionLauncher.launch(it) }) {
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
        captureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    val palette = Palette.of(JarvisSettings.theme.value)
    val screen = JarvisNav.screen.value
    val largura = LocalConfiguration.current.smallestScreenWidthDp
    val tablet = TabletHud.isTablet(largura)
    val celularHud = TabletHud.isPhoneHud(largura)
    // Com o painel holográfico (tablet ou celular) o menu fica no próprio painel: "voltar" leva direto a ele.
    JarvisNav.tablet = tablet || celularHud
    BackHandler(enabled = screen != Screen.INICIO) { JarvisNav.back() }

    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = palette.scheme()) {
            Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = palette.background) {
                if (tablet && screen == Screen.INICIO) {
                    // Tablet: o mesmo painel holográfico do JARVIS do computador, em tela cheia.
                    TabletHudScreen(env)
                } else if (celularHud && screen == Screen.INICIO) {
                    // Celular: holograma de pontos, menu no canto e as falas sumindo por trás dele.
                    TabletHudScreen(env, "celular.html")
                } else Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.backgroundTop, palette.background))),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().safeDrawingPadding()) {
                        Header(screen)
                        ResultStrip()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (screen) {
                                Screen.INICIO -> HomeScreen(env)
                                Screen.MENU -> MenuScreen()
                                Screen.FOTO -> FotoScreen(env)
                                else -> ScrollScreen(screen) {
                                    // Tablet com voz não autorizada: só a conversa e as luzes (o menu CASA cuida disso por dentro).
                                    if (screen != Screen.COMPUTADOR && screen != Screen.VOZES && VozesDaCasa.liberadoAte.value >= 0 && VozesDaCasa.travado(context)) TravadoPelaVoz()
                                    else when (screen) {
                                        Screen.VOZES -> VozesScreen(env)
                                        Screen.CONTROLE -> ControlScreen(env)
                                        Screen.COMPUTADOR -> ComputerScreen(env)
                                        Screen.APPS -> AppsScreen(env)
                                        Screen.VISAO -> VisionScreen(env)
                                        Screen.LOCAL -> LocationScreen(env)
                                        Screen.ATUALIZACOES -> UpdatesScreen(env)
                                        Screen.AJUSTES -> SettingsScreen(env)
                                        Screen.DESENVOLVEDOR -> DeveloperScreen(env)
                                        Screen.DIAGNOSTICO -> DiagnosticScreen(env)
                                        else -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(screen: Screen) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (screen != Screen.INICIO) {
            IconButton(onClick = { JarvisNav.back() }, modifier = Modifier.testTag("btn_nav_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = p.primary)
            }
        } else {
            EnergyCore(36.dp, listening = false, speaking = false)
        }
        Column(Modifier.weight(1f)) {
            Text("JARVIS", Modifier.testTag("txt_brand"), color = p.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "${JarvisSettings.company.value.ifBlank { "RMD" }.uppercase()} · ${if (screen == Screen.INICIO) "ASSISTENTE PESSOAL" else screen.title.uppercase()}",
                Modifier.testTag("txt_screen_title"), color = p.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (screen != Screen.MENU) {
            IconButton(onClick = { JarvisNav.go(Screen.MENU) }, modifier = Modifier.testTag("btn_menu")) {
                Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = p.primary)
            }
        }
    }
}

@Composable
private fun ResultStrip() {
    val p = LocalPalette.current
    val text = JarvisAssistant.result.value
    Text(
        text, Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("txt_command_result"),
        color = when { text.startsWith("✓") -> p.ok; text.startsWith("✕") -> p.bad; else -> p.faint },
        style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun ScrollScreen(screen: Screen, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        content()
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun MenuScreen() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val visible = JarvisSettings.menus.value
        Screen.entries.filter { it.menu != null && it.menu in visible }.forEach { s ->
            val m = s.menu!!
            MenuRow(s.icon, s.title, m.hint, "menu_${m.id}") { JarvisNav.go(s) }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun HomeScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    var text by remember { mutableStateOf("") }
    val listenState = JarvisListener.state.value
    val speaking = JarvisSpeaker.speaking.value
    val thinking = JarvisAssistant.thinking.value
    val scroll = rememberScrollState()
    val lines = JarvisAssistant.lines
    LaunchedEffect(lines.size) { scroll.animateScrollTo(scroll.maxValue) }
    fun send() { val t = text.trim(); if (t.isEmpty()) return; text = ""; JarvisAssistant.handle(context, t, spoken = false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val status = when { speaking -> "FALANDO"; thinking -> "PENSANDO"; listenState == JarvisListener.State.LISTENING -> "OUVINDO"; else -> listenState.label.takeIf { listenState != JarvisListener.State.OFF } ?: "PRONTO" }
            Text(status, Modifier.testTag("txt_listen_state"), color = p.primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(if (JarvisSettings.wakeWord.value) "Diga “Jarvis” e fale o que precisa" else "Fale naturalmente; estou ouvindo", color = p.soft, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            if (!env.micGranted) BigButton("Autorizar microfone", "btn_mic_permission", outlined = true) { env.request(Manifest.permission.RECORD_AUDIO) }
            if (!JarvisSettings.geminiConfigured.value) Text("Inteligência artificial desligada: configure a chave do Gemini em Desenvolvedor.", Modifier.testTag("txt_brain_off"), color = p.warn, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            JarvisSpeaker.mainVoiceProblem.value?.let { Text(it, Modifier.testTag("txt_voice_problem"), color = p.bad, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center) }
            JarvisUpdater.available.value?.let { m -> JCard { Text("Nova versão ${m.versionName} disponível", color = p.text, fontWeight = FontWeight.Bold); BodyText(JarvisUpdater.status.value); BigButton("Atualizar agora", "btn_home_update", enabled = !JarvisUpdater.busy.value) { JarvisUpdater.downloadAndInstall(context) } } }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.align(Alignment.Center).graphicsLayer(alpha = 0.16f)) { EnergyCore(230.dp, listening = listenState == JarvisListener.State.LISTENING, speaking = speaking) }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val heard = JarvisListener.heard.value
                if (heard.isNotBlank()) Text("Ouvi: $heard", Modifier.testTag("txt_heard"), color = p.faint, style = MaterialTheme.typography.labelMedium)
                lines.forEach { line -> ChatBubble(line) }
                JarvisAssistant.pending.value?.let { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.weight(1f)) { BigButton("Sim, pode", "btn_confirm_yes") { JarvisAssistant.confirmPending(context, true) } }; Box(Modifier.weight(1f)) { BigButton("Não", "btn_confirm_no", outlined = true) { JarvisAssistant.confirmPending(context, false) } } } }
                Spacer(Modifier.height(6.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f).testTag("input_command"), placeholder = { Text("Escrever para o JARVIS") }, singleLine = true, shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
            IconButton(onClick = { send() }, enabled = text.isNotBlank(), modifier = Modifier.testTag("btn_command_run")) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar", tint = p.primary) }
            IconButton(onClick = { if (!env.micGranted) env.request(Manifest.permission.RECORD_AUDIO) else JarvisListener.listenNow(context) }, modifier = Modifier.size(52.dp).border(1.dp, p.primary, RoundedCornerShape(26.dp)).testTag("btn_mic")) { Icon(Icons.Filled.Mic, contentDescription = "Falar agora", tint = p.primary) }
        }
    }
}

@Composable
private fun ChatBubble(line: JarvisAssistant.Line) {
    val p = LocalPalette.current
    val mine = line.kind == JarvisAssistant.Kind.USER
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        val color = when (line.kind) {
            JarvisAssistant.Kind.ACTION_OK -> p.ok
            JarvisAssistant.Kind.ACTION_FAIL -> p.bad
            JarvisAssistant.Kind.WARNING -> p.warn
            else -> p.text
        }
        Column(
            Modifier.widthIn(max = 300.dp)
                .background(if (mine) p.bubbleUser else p.bubbleJarvis, RoundedCornerShape(16.dp))
                .border(1.dp, p.cardBorder.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (line.kind == JarvisAssistant.Kind.JARVIS) Text("JARVIS", color = p.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            Text(
                (if (line.kind == JarvisAssistant.Kind.ACTION_OK) "✓ " else if (line.kind == JarvisAssistant.Kind.ACTION_FAIL) "✕ " else "") + line.text,
                color = color, style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
