package br.com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.jarvis.assistant.core.ModuleState
import br.com.jarvis.assistant.core.RouteBuilder
import br.com.jarvis.assistant.core.SessionState
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

const val APP_VERSION = "0.2.0"

private val Cyan = Color(0xFF42D9F5)
private val CardColor = Color(0xFF0D1B2D)
private val TextMain = Color(0xFFEAF7FF)
private val TextSoft = Color(0xFF9CB8C9)
private val Ok = Color(0xFF54D6C8)
private val Warn = Color(0xFFFFC36B)
private val Bad = Color(0xFFFF7A7A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        JarvisSpeaker.init(this)
        setContent { JarvisApp() }
    }

    override fun onStop() {
        super.onStop()
        // A prévia da câmera só existe com o JARVIS visível: ao sair da tela, a câmera é desligada.
        if (JarvisSession.cameraOn.value) {
            JarvisSession.cameraOn.value = false
            JarvisSession.record("Câmera desligada ao sair da tela do JARVIS", true)
        }
    }
}

/** Situação de cada permissão de tempo de execução. */
enum class PermissionStatus(val label: String) {
    GRANTED("AUTORIZADA"), NOT_REQUESTED("NÃO SOLICITADA"), DENIED("NEGADA"), PERMANENTLY_DENIED("NEGADA • ABRIR CONFIGURAÇÕES")
}

data class JarvisPermission(val permission: String, val title: String, val purpose: String)

fun jarvisPermissions(): List<JarvisPermission> = buildList {
    add(JarvisPermission(Manifest.permission.RECORD_AUDIO, "Microfone", "Comandos de voz, só enquanto você toca em Falar."))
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

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun JarvisApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    val executor = remember { CommandExecutor(context) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val asked = remember { mutableStateOf(setOf<String>()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refreshTick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun statusOf(p: String): PermissionStatus {
        if (refreshTick < 0) return PermissionStatus.NOT_REQUESTED
        return when {
            granted(p) -> PermissionStatus.GRANTED
            p !in asked.value -> PermissionStatus.NOT_REQUESTED
            activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, p) -> PermissionStatus.DENIED
            else -> PermissionStatus.PERMANENTLY_DENIED
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        asked.value = asked.value + result.keys
        result.forEach { (perm, ok) ->
            val name = jarvisPermissions().firstOrNull { it.permission == perm }?.title ?: perm
            JarvisSession.record(if (ok) "Permissão autorizada: $name" else "Permissão negada: $name", ok)
        }
        refreshTick++
    }
    fun requestPermission(vararg perms: String) {
        val needPermanent = perms.any { statusOf(it) == PermissionStatus.PERMANENTLY_DENIED }
        if (needPermanent) openAppSettings(context) else permissionLauncher.launch(arrayOf(*perms))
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

    val session = JarvisSession.state.value
    val serviceConnected = JarvisAccessibilityService.connected.value
    val serviceEnabled = refreshTick >= 0 && (serviceConnected || isAccessibilityServiceEnabled(context))
    val micGranted = granted(Manifest.permission.RECORD_AUDIO)
    val camGranted = granted(Manifest.permission.CAMERA)
    val locGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)
    val voiceState = JarvisVoice.state.value
    val location = LocationController.status.value
    val cameraOn = JarvisSession.cameraOn.value
    val captureActive = ScreenCaptureService.active.value

    var commandText by remember { mutableStateOf("") }
    var commandResult by remember { mutableStateOf("Nenhum comando executado ainda.") }
    var xText by remember { mutableStateOf("540") }
    var yText by remember { mutableStateOf("1200") }
    var tapLabel by remember { mutableStateOf("") }
    var typeText by remember { mutableStateOf("") }
    var appQuery by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("") }
    var cameraText by remember { mutableStateOf("Nenhum texto lido pela câmera.") }
    var cameraFrames by remember { mutableIntStateOf(0) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(text: String) {
        busy = true
        executor.executeText(text, speak = false) { r -> commandResult = (if (r.success) "✓ " else "✕ ") + r.message; busy = false }
    }
    fun runCommand(cmd: VoiceCommand, arg: String? = null) {
        busy = true
        executor.execute(ParsedCommand(cmd, arg)) { r -> commandResult = (if (r.success) "✓ " else "✕ ") + r.message; busy = false }
    }
    fun controlAction(block: (JarvisAccessibilityService) -> Unit) {
        val service = JarvisAccessibilityService.instance
        when {
            !JarvisSession.isActive -> commandResult = "✕ " + JarvisSession.blockedReason()
            service == null -> commandResult = "✕ Ative o serviço JARVIS Mobile Control na acessibilidade."
            else -> block(service)
        }
    }

    val controlState = when {
        !serviceEnabled -> ModuleState.WAITING_PERMISSION
        session == SessionState.INACTIVE -> ModuleState.AVAILABLE
        session == SessionState.PAUSED -> ModuleState.BLOCKED
        busy -> ModuleState.RUNNING
        else -> ModuleState.ACTIVE
    }
    val voiceModule = when {
        !micGranted -> ModuleState.WAITING_PERMISSION
        voiceState == JarvisVoice.State.UNAVAILABLE -> ModuleState.BLOCKED
        voiceState == JarvisVoice.State.ERROR -> ModuleState.ERROR
        voiceState == JarvisVoice.State.LISTENING || voiceState == JarvisVoice.State.PROCESSING -> ModuleState.RUNNING
        else -> ModuleState.AVAILABLE
    }
    val cameraModule = when {
        !camGranted -> ModuleState.WAITING_PERMISSION
        cameraError != null -> ModuleState.ERROR
        cameraOn -> ModuleState.ACTIVE
        else -> ModuleState.AVAILABLE
    }
    val gpsModule = when (location.kind) {
        LocationController.Kind.NO_PERMISSION -> ModuleState.WAITING_PERMISSION
        LocationController.Kind.SEARCHING -> ModuleState.RUNNING
        LocationController.Kind.FIXED, LocationController.Kind.LAST_KNOWN -> ModuleState.ACTIVE
        LocationController.Kind.DISABLED, LocationController.Kind.MOCK -> ModuleState.BLOCKED
        LocationController.Kind.NO_SIGNAL, LocationController.Kind.ERROR -> ModuleState.ERROR
        LocationController.Kind.IDLE -> if (locGranted) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION
    }
    val captureModule = when {
        captureActive -> ModuleState.ACTIVE
        Build.VERSION.SDK_INT >= 30 && serviceConnected -> ModuleState.AVAILABLE
        else -> ModuleState.WAITING_PERMISSION
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Cyan, secondary = Color(0xFF658BFF), background = Color(0xFF050B16),
        surface = Color(0xFF0D1929), surfaceVariant = Color(0xFF13243A), onSurface = TextMain
    )) {
        Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = Color(0xFF050B16)) {
            Box(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0xFF081629), Color(0xFF050B16), Color(0xFF07101D))))
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    JarvisHero(
                        active = session == SessionState.ACTIVE,
                        status = session.label,
                        voiceState = voiceState.label,
                        visionState = if (cameraOn) "ATIVA" else if (captureActive) "TELA" else "PRONTA",
                        gpsState = location.kind.label.take(10)
                    )

                    // 01 SESSÃO
                    TechSectionTitle("01", "SESSÃO", "Controle sempre nas mãos do proprietário")
                    JarvisCard {
                        Text(session.label, Modifier.testTag("txt_session_state"), color = if (session == SessionState.ACTIVE) Ok else Warn, fontWeight = FontWeight.Bold)
                        Text(JarvisSession.lastFeedback.value, Modifier.testTag("txt_feedback"), color = TextSoft, style = MaterialTheme.typography.bodySmall)
                        if (!serviceEnabled) {
                            Text("O serviço de acessibilidade está desativado: abra as configurações e ative \"JARVIS Mobile Control\" para liberar o controle do celular.", color = Warn, style = MaterialTheme.typography.bodySmall)
                            ActionButton("Abrir acessibilidade", "btn_open_accessibility") {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        ButtonGrid(
                            listOf(
                                Triple("Iniciar sessão", "btn_session_start", session == SessionState.INACTIVE),
                                Triple("Pausar", "btn_session_pause", session == SessionState.ACTIVE),
                                Triple("Retomar", "btn_session_resume", session == SessionState.PAUSED),
                                Triple("Encerrar", "btn_session_end", session != SessionState.INACTIVE)
                            )
                        ) { tag ->
                            when (tag) {
                                "btn_session_start" -> JarvisSession.start()
                                "btn_session_pause" -> JarvisSession.pause()
                                "btn_session_resume" -> JarvisSession.resume()
                                "btn_session_end" -> JarvisSession.end(context)
                            }
                        }
                        StateRow("Controle do celular", controlState)
                        StateRow("Controle flutuante", if (JarvisAccessibilityService.overlayVisible.value) ModuleState.ACTIVE else if (serviceConnected) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
                    }

                    // 02 COMANDOS
                    TechSectionTitle("02", "COMANDOS", "Voz em português ou texto digitado")
                    JarvisCard {
                        StateRow("Reconhecimento de voz", voiceModule)
                        Text(JarvisVoice.message.value, Modifier.testTag("txt_voice_message"), color = TextSoft, style = MaterialTheme.typography.bodySmall)
                        Text("Resposta falada: " + JarvisSpeaker.status.value, color = TextSoft, style = MaterialTheme.typography.bodySmall)
                        ActionButton(if (voiceState == JarvisVoice.State.LISTENING) "Ouvindo…" else "Falar comando", "btn_voice", enabled = voiceState != JarvisVoice.State.LISTENING) {
                            if (!micGranted) requestPermission(Manifest.permission.RECORD_AUDIO)
                            else JarvisVoice.listen(context) { results ->
                                executor.executeSpoken(results, speak = true) { r -> commandResult = (if (r.success) "✓ " else "✕ ") + r.message }
                            }
                        }
                        OutlinedTextField(
                            value = commandText, onValueChange = { commandText = it },
                            modifier = Modifier.fillMaxWidth().testTag("input_command"),
                            label = { Text("Comando (ex.: abrir configurações)") }, singleLine = true
                        )
                        ActionButton("Executar comando", "btn_command_run", enabled = commandText.isNotBlank()) { run(commandText) }
                        Text(commandResult, Modifier.testTag("txt_command_result"), color = if (commandResult.startsWith("✓")) Ok else if (commandResult.startsWith("✕")) Bad else TextSoft, style = MaterialTheme.typography.bodySmall)
                        Text("Exemplos: " + VoiceCommandParser.supportedPhrases.take(10).joinToString(" • "), color = Color(0xFF6E91A8), style = MaterialTheme.typography.labelSmall)
                    }

                    // 03 CONTROLE
                    TechSectionTitle("03", "CONTROLE DO CELULAR", "Ações reais pela acessibilidade")
                    JarvisCard {
                        StateRow("Serviço de acessibilidade", if (serviceConnected) ModuleState.ACTIVE else if (serviceEnabled) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
                        val pkg = JarvisSession.activeAppPackage.value
                        Text("APLICATIVO EM PRIMEIRO PLANO", color = Color(0xFF6FCDEB), style = MaterialTheme.typography.labelMedium)
                        Text(if (pkg == null) "Ainda não identificado nesta sessão." else "${AppCatalog.label(context, pkg)} ($pkg)", Modifier.testTag("txt_foreground_app"), color = TextMain, style = MaterialTheme.typography.bodySmall)
                        ButtonGrid(
                            listOf(
                                Triple("Voltar", "btn_back", true), Triple("Início", "btn_home", true),
                                Triple("Recentes", "btn_recents", true), Triple("Alternar app", "btn_switch_app", true),
                                Triple("Rolar para cima", "btn_scroll_up", true), Triple("Rolar para baixo", "btn_scroll_down", true)
                            )
                        ) { tag ->
                            when (tag) {
                                "btn_back" -> runCommand(VoiceCommand.BACK)
                                "btn_home" -> runCommand(VoiceCommand.HOME)
                                "btn_recents" -> runCommand(VoiceCommand.RECENTS)
                                "btn_switch_app" -> runCommand(VoiceCommand.SWITCH_APP)
                                "btn_scroll_up" -> runCommand(VoiceCommand.SCROLL_UP)
                                "btn_scroll_down" -> runCommand(VoiceCommand.SCROLL_DOWN)
                            }
                        }
                        Text("TOCAR OU ROLAR EM COORDENADAS (pixels da tela)", color = Color(0xFF6FCDEB), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(xText, { xText = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f).testTag("input_x"), label = { Text("X") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            OutlinedTextField(yText, { yText = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f).testTag("input_y"), label = { Text("Y") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                        ButtonGrid(listOf(Triple("Tocar aqui", "btn_tap_xy", true), Triple("Rolar aqui", "btn_scroll_xy", true))) { tag ->
                            val x = xText.toFloatOrNull(); val y = yText.toFloatOrNull()
                            if (x == null || y == null) commandResult = "✕ Informe X e Y em números."
                            else controlAction { s ->
                                if (tag == "btn_tap_xy") {
                                    val started = s.tap(x, y) { ok -> commandResult = if (ok) "✓ Toque executado em ($xText, $yText)." else "✕ O Android cancelou o toque." }
                                    if (!started) commandResult = "✕ Coordenadas fora da tela ou gesto não iniciado."
                                } else {
                                    val started = s.scroll(x, y, directionUp = false) { ok -> commandResult = if (ok) "✓ Rolagem executada em ($xText, $yText)." else "✕ O Android cancelou a rolagem." }
                                    if (!started) commandResult = "✕ Coordenadas fora da tela ou gesto não iniciado."
                                }
                            }
                        }
                        OutlinedTextField(tapLabel, { tapLabel = it }, Modifier.fillMaxWidth().testTag("input_tap_label"), label = { Text("Tocar no item com o texto") }, singleLine = true)
                        ActionButton("Tocar no item", "btn_tap_label", enabled = tapLabel.isNotBlank()) { runCommand(VoiceCommand.TAP_TEXT, tapLabel) }
                        OutlinedTextField(typeText, { typeText = it }, Modifier.fillMaxWidth().testTag("input_type_text"), label = { Text("Texto para o campo selecionado") })
                        Text("O JARVIS não digita em campos de senha. Toque antes no campo de destino no outro aplicativo.", color = Color(0xFF6E91A8), style = MaterialTheme.typography.labelSmall)
                        ActionButton("Digitar no campo selecionado", "btn_type_text", enabled = typeText.isNotBlank()) { runCommand(VoiceCommand.TYPE_TEXT, typeText) }
                    }

                    // 04 APLICATIVOS
                    TechSectionTitle("04", "APLICATIVOS", "Abrir apps instalados")
                    JarvisCard {
                        OutlinedTextField(appQuery, { appQuery = it }, Modifier.fillMaxWidth().testTag("input_app_query"), label = { Text("Nome do aplicativo") }, singleLine = true)
                        val apps = remember(appQuery, refreshTick) {
                            val all = AppCatalog.load(context)
                            if (appQuery.isBlank()) emptyList() else all.filter { it.label.contains(appQuery.trim(), ignoreCase = true) }.take(8)
                        }
                        if (appQuery.isNotBlank() && apps.isEmpty()) Text("Nenhum aplicativo instalado com esse nome.", color = Warn, style = MaterialTheme.typography.bodySmall)
                        apps.forEach { app ->
                            OutlinedButton(onClick = {
                                if (!JarvisSession.isActive) commandResult = "✕ " + JarvisSession.blockedReason()
                                else {
                                    val ok = AppCatalog.launch(context, app.packageName)
                                    JarvisSession.record(if (ok) "Aplicativo ${app.label} aberto" else "Falha ao abrir ${app.label}", ok)
                                    commandResult = if (ok) "✓ Abrindo ${app.label}." else "✕ Não consegui abrir ${app.label}."
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }

                    // 05 LEITURA DA TELA
                    TechSectionTitle("05", "LEITURA DA TELA", "Acessibilidade + OCR local, sem gravar telas")
                    JarvisCard {
                        StateRow("Leitura por acessibilidade", if (serviceConnected) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
                        StateRow("Captura de tela (OCR)", captureModule)
                        ButtonGrid(listOf(Triple("Ler tela", "btn_read_screen", true), Triple("OCR da tela", "btn_ocr_screen", true))) { tag ->
                            if (tag == "btn_read_screen") runCommand(VoiceCommand.READ_SCREEN) else runCommand(VoiceCommand.READ_SCREEN_OCR)
                        }
                        Text(JarvisSession.screenReadResult.value, Modifier.testTag("txt_screen_read"), color = TextMain, style = MaterialTheme.typography.bodySmall)
                        JarvisSession.lastReading.value?.elements?.take(25)?.forEach { el ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${el.role.label}: ${el.label}", Modifier.weight(1f), color = TextSoft, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (el.clickable) OutlinedButton(onClick = { runCommand(VoiceCommand.TAP_TEXT, el.label) }) { Text("Tocar") }
                            }
                        }
                        Text("OCR: " + JarvisSession.ocrResult.value, Modifier.testTag("txt_ocr_result"), color = TextSoft, style = MaterialTheme.typography.bodySmall, maxLines = 12, overflow = TextOverflow.Ellipsis)
                        Text(ScreenCaptureService.status.value, Modifier.testTag("txt_capture_state"), color = if (captureActive) Ok else TextSoft, style = MaterialTheme.typography.bodySmall)
                        if (captureActive) {
                            ActionButton("Parar captura de tela", "btn_capture_stop") { ScreenCaptureService.stop(context) }
                        } else {
                            ActionButton("Autorizar captura de tela", "btn_capture_auth") {
                                if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS) && Manifest.permission.POST_NOTIFICATIONS !in asked.value) {
                                    requestPermission(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    captureLauncher.launch(mpm.createScreenCaptureIntent())
                                }
                            }
                        }
                        Text("A captura só roda com seu aviso do Android aceito, mostra notificação \"Parar captura\" e nada é salvo em arquivo nem enviado para a internet.", color = Color(0xFF6E91A8), style = MaterialTheme.typography.labelSmall)
                    }

                    // 06 CÂMERA
                    TechSectionTitle("06", "CÂMERA", "Prévia e OCR local")
                    JarvisCard {
                        StateRow("Câmera traseira", cameraModule)
                        Text(if (cameraOn) "CÂMERA LIGADA" else "CÂMERA DESLIGADA", Modifier.testTag("txt_camera_state"), color = if (cameraOn) Ok else TextSoft, fontWeight = FontWeight.Bold)
                        ActionButton(if (cameraOn) "Desligar câmera" else "Ligar câmera", "btn_camera_toggle") {
                            if (!camGranted) requestPermission(Manifest.permission.CAMERA)
                            else {
                                cameraError = null
                                JarvisSession.cameraOn.value = !cameraOn
                                JarvisSession.record(if (!cameraOn) "Câmera ligada pelo usuário" else "Câmera desligada pelo usuário", true)
                            }
                        }
                        if (cameraOn && camGranted) {
                            CameraPreviewPanel(
                                onFrame = { cameraFrames++ },
                                onTextDetected = { cameraText = it.ifBlank { "Nenhum texto legível no quadro atual." } },
                                onError = { msg -> cameraError = msg; JarvisSession.cameraOn.value = false; JarvisSession.record("Erro na câmera: $msg", false) }
                            )
                        }
                        Text("Quadros analisados: $cameraFrames", Modifier.testTag("txt_camera_frames"), color = TextSoft, style = MaterialTheme.typography.bodySmall)
                        cameraError?.let { Text("Erro: $it", Modifier.testTag("txt_camera_error"), color = Bad, style = MaterialTheme.typography.bodySmall) }
                        Text("Texto lido: $cameraText", Modifier.testTag("txt_camera_text"), color = TextMain, style = MaterialTheme.typography.bodySmall, maxLines = 8, overflow = TextOverflow.Ellipsis)
                    }

                    // 07 GPS
                    TechSectionTitle("07", "GPS E ROTAS", "Localização real, sem posição inventada")
                    JarvisCard {
                        StateRow("Localização", gpsModule)
                        Text(location.kind.label, color = Color(0xFF6FCDEB), style = MaterialTheme.typography.labelMedium)
                        Text(location.message, Modifier.testTag("txt_location"), color = TextMain, style = MaterialTheme.typography.bodySmall)
                        ActionButton(if (location.kind == LocationController.Kind.SEARCHING) "Buscando…" else "Obter localização", "btn_location", enabled = location.kind != LocationController.Kind.SEARCHING) {
                            if (!locGranted) requestPermission(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                            else LocationController.request(context) { st -> JarvisSession.record("Localização: ${st.kind.label}", st.hasPosition) }
                        }
                        if (location.kind == LocationController.Kind.DISABLED) {
                            ActionButton("Ligar localização", "btn_location_settings") {
                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        if (location.hasPosition) {
                            ActionButton("Ver posição no mapa", "btn_location_map") {
                                val lat = location.latitude!!; val lon = location.longitude!!
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RouteBuilder.positionGeo(lat, lon))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) {
                                    commandResult = "✕ Nenhum aplicativo de mapas abriu a posição."
                                }
                            }
                        }
                        OutlinedTextField(destination, { destination = it }, Modifier.fillMaxWidth().testTag("input_destination"), label = { Text("Destino da rota") }, singleLine = true)
                        ButtonGrid(listOf(Triple("Rota no Google Maps", "btn_route_google", destination.isNotBlank()), Triple("Outro app de mapas", "btn_route_other", destination.isNotBlank()))) { tag ->
                            val r = executor.openRoute(destination, preferGoogle = tag == "btn_route_google")
                            commandResult = (if (r.success) "✓ " else "✕ ") + r.message
                        }
                    }

                    // 08 PERMISSÕES
                    TechSectionTitle("08", "PERMISSÕES", "Cada recurso só funciona com sua autorização")
                    JarvisCard {
                        jarvisPermissions().forEach { p ->
                            val st = statusOf(p.permission)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.title, color = TextMain, fontWeight = FontWeight.SemiBold)
                                    Text(p.purpose, color = Color(0xFF6E91A8), style = MaterialTheme.typography.labelSmall)
                                    Text(st.label, color = if (st == PermissionStatus.GRANTED) Ok else Warn, style = MaterialTheme.typography.labelSmall)
                                }
                                if (st != PermissionStatus.GRANTED) {
                                    OutlinedButton(onClick = { requestPermission(p.permission) }) {
                                        Text(if (st == PermissionStatus.PERMANENTLY_DENIED) "Configurações" else "Autorizar")
                                    }
                                }
                            }
                        }
                    }

                    // 09 REGISTRO
                    TechSectionTitle("09", "REGISTRO DE AÇÕES", "Retorno de cada ação desta sessão")
                    JarvisCard {
                        val actions = JarvisSession.actions
                        if (actions.isEmpty()) Text("Nenhuma ação registrada.", color = TextSoft, style = MaterialTheme.typography.bodySmall)
                        val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-BR")) }
                        actions.take(15).forEach { a ->
                            Text("${fmt.format(Date(a.timestampMillis))}  ${if (a.success) "✓" else "✕"} ${a.description}", color = if (a.success) TextSoft else Bad, style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // 10 MÓDULOS
                    TechSectionTitle("10", "MÓDULOS", "Estado atual de cada recurso")
                    JarvisCard {
                        StateRow("Controle do celular", controlState)
                        StateRow("Leitura da tela", if (serviceConnected) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
                        StateRow("OCR da tela", captureModule)
                        StateRow("Voz", voiceModule)
                        StateRow("Câmera", cameraModule)
                        StateRow("GPS", gpsModule)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

@Composable
private fun JarvisCard(content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = CardColor)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun ActionButton(label: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Botões em duas colunas: legíveis em telas pequenas e sem menus escondidos na horizontal. */
@Composable
private fun ButtonGrid(items: List<Triple<String, String, Boolean>>, onClick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, tag, enabled) ->
                    OutlinedButton(
                        onClick = { onClick(tag) }, enabled = enabled,
                        modifier = Modifier.weight(1f).testTag(tag),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Cyan)
                    ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StateRow(title: String, state: ModuleState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(1f), color = TextMain, style = MaterialTheme.typography.bodyMedium)
        StateChip(state)
    }
}

@Composable
private fun StateChip(state: ModuleState) {
    val color = when (state) {
        ModuleState.ACTIVE -> Ok
        ModuleState.AVAILABLE -> Cyan
        ModuleState.RUNNING -> Color(0xFF8FA8FF)
        ModuleState.WAITING_PERMISSION, ModuleState.BLOCKED -> Warn
        ModuleState.ERROR -> Bad
    }
    Text(
        state.label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun TechSectionTitle(index: String, title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(index, color = Cyan, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = Color(0xFFE4F7FF), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color(0xFF52758D), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.width(38.dp).height(2.dp).background(Brush.horizontalGradient(listOf(Cyan, Color.Transparent))))
    }
}

@Composable
private fun JarvisHero(active: Boolean, status: String, voiceState: String, visionState: String, gpsState: String) {
    Card(
        modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF1B7794).copy(alpha = 0.55f), RoundedCornerShape(28.dp)),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF08192B))
    ) {
        Box(
            modifier = Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF102D49), Color(0xFF071321), Color(0xFF0B2034))))
                .padding(20.dp)
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("J.A.R.V.I.S.", color = Color(0xFFE7FAFF), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("MOBILE CONTROL", color = Color(0xFF6FCDEB), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text("v$APP_VERSION", color = Color(0xFF6E91A8), style = MaterialTheme.typography.labelSmall)
                }
                JarvisEnergyCore(active = active)
                Text(status, color = if (active) Color(0xFF62F2D0) else Color(0xFF82B8D4), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (active) "Pronto para receber comandos" else "Inteligência pessoal • Voz • Visão • Controle",
                    color = Color(0xFFA8C6D8), style = MaterialTheme.typography.bodySmall
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    HeroMetric("VOZ", voiceState, Modifier.weight(1f))
                    HeroMetric("VISÃO", visionState, Modifier.weight(1f))
                    HeroMetric("GPS", gpsState, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun JarvisEnergyCore(active: Boolean) {
    Box(Modifier.size(156.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = this.center
            val base = size.minDimension / 2f
            drawCircle(Color(0xFF0B4967).copy(alpha = 0.18f), radius = base * 0.94f)
            drawCircle(Color(0xFF2BD9F4).copy(alpha = 0.18f), radius = base * 0.82f, style = Stroke(width = 2.dp.toPx()))
            drawCircle(Color(0xFF2BD9F4).copy(alpha = 0.65f), radius = base * 0.68f, style = Stroke(width = 1.4.dp.toPx()))
            drawCircle(Color(0xFF6E9EFF).copy(alpha = 0.5f), radius = base * 0.52f, style = Stroke(width = 5.dp.toPx()))
            drawCircle(Color(0xFF31DDF5).copy(alpha = if (active) 0.20f else 0.10f), radius = base * 0.38f)
            drawCircle(Color(0xFF75F3FF).copy(alpha = 0.95f), radius = base * 0.20f)
            drawCircle(Color.White.copy(alpha = 0.85f), radius = base * 0.07f)
            for (i in 0 until 36) {
                rotate(i * 10f, pivot = center) {
                    drawLine(
                        Color(0xFF65DFF8).copy(alpha = if (i % 3 == 0) 0.9f else 0.28f),
                        start = androidx.compose.ui.geometry.Offset(center.x, center.y - base * 0.89f),
                        end = androidx.compose.ui.geometry.Offset(center.x, center.y - base * if (i % 3 == 0) 0.78f else 0.84f),
                        strokeWidth = if (i % 3 == 0) 2.dp.toPx() else 1.dp.toPx()
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.background(Color(0xFF10263A), RoundedCornerShape(12.dp)).padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = Color(0xFF719BB4), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color(0xFFD9F7FF), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Prévia da câmera traseira com OCR local. A câmera é liberada assim que o painel sai da tela
 * (botão Desligar, pausa da sessão ou saída do app). O OCR roda no máximo uma vez por segundo.
 */
@Composable
private fun CameraPreviewPanel(onFrame: () -> Unit, onTextDetected: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(lifecycleOwner, previewView) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val lastOcr = AtomicLong(0)
        val ocrBusy = AtomicBoolean(false)
        val main = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            try {
                val p = future.get()
                provider = p
                if (!p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) && !p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    onError("Nenhuma câmera disponível neste aparelho.")
                    return@addListener
                }
                val selector = if (p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    main.execute { if (!disposed) onFrame() }
                    val now = System.currentTimeMillis()
                    if (disposed || ocrBusy.get() || now - lastOcr.get() < 1000) {
                        imageProxy.close()
                    } else {
                        // Copia o quadro e libera a câmera na hora: a prévia e a análise seguem
                        // enquanto o OCR local trabalha. A cópia fica só na memória.
                        val rotation = imageProxy.imageInfo.rotationDegrees
                        val bitmap = runCatching { imageProxy.toBitmap() }.getOrNull()
                        imageProxy.close()
                        if (bitmap != null) {
                            ocrBusy.set(true)
                            lastOcr.set(now)
                            textRecognizer.process(InputImage.fromBitmap(bitmap, rotation))
                                .addOnSuccessListener { result -> if (!disposed) onTextDetected(result.text.trim()) }
                                .addOnCompleteListener { ocrBusy.set(false); bitmap.recycle() }
                        }
                    }
                }
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            } catch (e: Exception) {
                provider?.unbindAll()
                onError(e.message ?: e.javaClass.simpleName)
            }
        }, main)
        onDispose {
            disposed = true
            provider?.unbindAll()
            textRecognizer.close()
            analysisExecutor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxWidth().height(240.dp).testTag("camera_preview"))
}
