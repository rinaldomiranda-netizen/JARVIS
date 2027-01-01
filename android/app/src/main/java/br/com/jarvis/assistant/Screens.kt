package br.com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.jarvis.assistant.core.VozAzure
import br.com.jarvis.assistant.core.BrainConfig
import br.com.jarvis.assistant.core.GeminiVoices
import br.com.jarvis.assistant.core.ModuleState
import br.com.jarvis.assistant.core.MobileAction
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

private fun setResult(r: CommandResult) { JarvisAssistant.result.value = resultText(r) }
private fun setResult(text: String) { JarvisAssistant.result.value = text }

private fun runCmd(context: Context, cmd: VoiceCommand, arg: String? = null) {
    CommandExecutor(context).execute(ParsedCommand(cmd, arg)) { setResult(it) }
}

// ---------------------------------------------------------------------------------------
// Controle do celular: sessão, botões de navegação, toques e digitação.
// ---------------------------------------------------------------------------------------
@Composable
fun ControlScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    val session = JarvisSession.state.value
    val serviceConnected = JarvisAccessibilityService.connected.value
    val serviceEnabled = env.tick >= 0 && (serviceConnected || isAccessibilityServiceEnabled(context))
    var xText by remember { mutableStateOf("540") }
    var yText by remember { mutableStateOf("1200") }
    var tapLabel by remember { mutableStateOf("") }
    var typeText by remember { mutableStateOf("") }

    fun controlAction(block: (JarvisAccessibilityService) -> Unit) {
        val service = JarvisAccessibilityService.instance
        // Toque do dono num botão de controle: a sessão começa sozinha (pausada continua pausada).
        if (JarvisSession.state.value == SessionState.INACTIVE) JarvisSession.start()
        when {
            !JarvisSession.isActive -> setResult("✕ " + JarvisSession.blockedReason())
            service == null -> setResult("✕ O controle do celular está desligado: toque em LIGAR CONTROLE DO CELULAR, aqui em cima.")
            else -> block(service)
        }
    }

    SectionLabel("SESSÃO")
    JCard {
        Text(session.label, Modifier.testTag("txt_session_state"), color = if (session == SessionState.ACTIVE) p.ok else p.warn, fontWeight = FontWeight.Bold)
        Text(JarvisSession.lastFeedback.value, Modifier.testTag("txt_feedback"), color = p.soft, style = MaterialTheme.typography.bodySmall)
        if (!serviceEnabled) {
            Text("CONTROLE DO CELULAR DESLIGADO", color = p.warn, fontWeight = FontWeight.Bold)
            BodyText("Sem ele o JARVIS não consegue voltar, ir ao início, rolar, ler a tela, tocar em botões nem digitar em outros apps. Foto, câmera, apps, rotas e a casa funcionam mesmo assim.")
            BodyText("1. Toque em LIGAR CONTROLE DO CELULAR. Na tela que abrir, toque em \"JARVIS Mobile Control\" e ligue a chave (confirme em Permitir).")
            BigButton("Ligar controle do celular", "btn_open_accessibility") { ControleCelular.abrirServico(context) }
            if (ControleCelular.temConfiguracaoRestrita) {
                BodyText("2. Se a chave estiver apagada ou aparecer \"Configuração restrita\": é uma trava do Android para apps instalados fora da Play Store. Toque em LIBERAR CONFIGURAÇÃO RESTRITA, depois nos três pontinhos (⋮) no canto de cima e em \"Permitir configurações restritas\" (pode pedir sua senha ou digital). Volte e repita o passo 1.")
                BigButton("Liberar configuração restrita", "btn_restricted_settings", outlined = true) { ControleCelular.abrirInfoDoApp(context) }
                BodyText("Em alguns celulares (Samsung, Xiaomi) o JARVIS fica em Acessibilidade › Aplicativos instalados (ou Serviços baixados).")
            }
        }
        ButtonColumn(listOf(
            Triple("Iniciar sessão", "btn_session_start", session == SessionState.INACTIVE),
            Triple("Pausar", "btn_session_pause", session == SessionState.ACTIVE),
            Triple("Retomar", "btn_session_resume", session == SessionState.PAUSED),
            Triple("Encerrar", "btn_session_end", session != SessionState.INACTIVE)
        )) { tag ->
            when (tag) {
                "btn_session_start" -> JarvisSession.start()
                "btn_session_pause" -> JarvisSession.pause()
                "btn_session_resume" -> JarvisSession.resume()
                "btn_session_end" -> JarvisSession.end(context)
            }
        }
        StateRow("Serviço de acessibilidade", if (serviceConnected) ModuleState.ACTIVE else if (serviceEnabled) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
        StateRow("Controle flutuante", if (JarvisAccessibilityService.overlayVisible.value) ModuleState.ACTIVE else if (serviceConnected) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
    }

    SectionLabel("COMANDO DE VOZ")
    JCard {
        Text(JarvisVoice.message.value, Modifier.testTag("txt_voice_message"), color = p.soft, style = MaterialTheme.typography.bodySmall)
        val listening = JarvisVoice.state.value == JarvisVoice.State.LISTENING
        BigButton(if (listening) "Ouvindo…" else "Falar comando", "btn_voice", enabled = !listening) {
            if (!env.micGranted) env.request(Manifest.permission.RECORD_AUDIO)
            else JarvisVoice.listen(context) { results -> CommandExecutor(context).executeSpoken(results, speak = true) { setResult(it) } }
        }
        BodyText("Exemplos: " + VoiceCommandParser.supportedPhrases.take(8).joinToString(" • "))
    }

    SectionLabel("FUNÇÕES DO CELULAR")
    JCard {
        if (FuncoesCelular.temLanterna(context)) {
            ToggleRow("Lanterna", "Por voz: \"Jarvis, liga a lanterna\" / \"desliga a lanterna\".", FuncoesCelular.lanternaLigada.value, "toggle_lanterna") { on ->
                setResult(FuncoesCelular.lanterna(context, on))
            }
        } else BodyText("Este aparelho não tem lanterna.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) { BigButton("Volume −", "btn_vol_menos", outlined = true) { setResult(FuncoesCelular.volume(context, android.media.AudioManager.ADJUST_LOWER)) } }
            Box(Modifier.weight(1f)) { BigButton("Volume +", "btn_vol_mais", outlined = true) { setResult(FuncoesCelular.volume(context, android.media.AudioManager.ADJUST_RAISE)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) { BigButton("Wi-Fi", "btn_wifi", outlined = true) { setResult(FuncoesCelular.painel(context, wifi = true)) } }
            Box(Modifier.weight(1f)) { BigButton("Bluetooth", "btn_bluetooth", outlined = true) { setResult(FuncoesCelular.painel(context, wifi = false)) } }
        }
        BigButton("Tirar foto", "btn_controle_foto", outlined = true) { FotoJarvis.pedir(context, frente = false) }
    }

    SectionLabel("NAVEGAÇÃO")
    JCard {
        val pkg = JarvisSession.activeAppPackage.value
        Text("APLICATIVO EM PRIMEIRO PLANO", color = p.primary, style = MaterialTheme.typography.labelMedium)
        Text(if (pkg == null) "Ainda não identificado nesta sessão." else "${AppCatalog.label(context, pkg)} ($pkg)", Modifier.testTag("txt_foreground_app"), color = p.text, style = MaterialTheme.typography.bodySmall)
        ButtonColumn(listOf(
            Triple("Voltar", "btn_back", true), Triple("Início do celular", "btn_home", true),
            Triple("Recentes", "btn_recents", true), Triple("Alternar app", "btn_switch_app", true),
            Triple("Rolar para cima", "btn_scroll_up", true), Triple("Rolar para baixo", "btn_scroll_down", true)
        )) { tag ->
            when (tag) {
                "btn_back" -> runCmd(context, VoiceCommand.BACK)
                "btn_home" -> runCmd(context, VoiceCommand.HOME)
                "btn_recents" -> runCmd(context, VoiceCommand.RECENTS)
                "btn_switch_app" -> runCmd(context, VoiceCommand.SWITCH_APP)
                "btn_scroll_up" -> runCmd(context, VoiceCommand.SCROLL_UP)
                "btn_scroll_down" -> runCmd(context, VoiceCommand.SCROLL_DOWN)
            }
        }
    }

    SectionLabel("TOCAR, ROLAR E DIGITAR")
    JCard {
        Text("Coordenadas em pixels da tela", color = p.soft, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(xText, { xText = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f).testTag("input_x"), label = { Text("X") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(yText, { yText = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f).testTag("input_y"), label = { Text("Y") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        ButtonColumn(listOf(Triple("Tocar aqui", "btn_tap_xy", true), Triple("Rolar aqui", "btn_scroll_xy", true))) { tag ->
            val x = xText.toFloatOrNull(); val y = yText.toFloatOrNull()
            if (x == null || y == null) setResult("✕ Informe X e Y em números.")
            else controlAction { s ->
                if (tag == "btn_tap_xy") {
                    val started = s.tap(x, y) { ok -> setResult(if (ok) "✓ Toque executado em ($xText, $yText)." else "✕ O Android cancelou o toque.") }
                    if (!started) setResult("✕ Coordenadas fora da tela ou gesto não iniciado.")
                } else {
                    val started = s.scroll(x, y, directionUp = false) { ok -> setResult(if (ok) "✓ Rolagem executada em ($xText, $yText)." else "✕ O Android cancelou a rolagem.") }
                    if (!started) setResult("✕ Coordenadas fora da tela ou gesto não iniciado.")
                }
            }
        }
        OutlinedTextField(tapLabel, { tapLabel = it }, Modifier.fillMaxWidth().testTag("input_tap_label"), label = { Text("Tocar no item com o texto") }, singleLine = true)
        BigButton("Tocar no item", "btn_tap_label", enabled = tapLabel.isNotBlank(), outlined = true) { runCmd(context, VoiceCommand.TAP_TEXT, tapLabel) }
        OutlinedTextField(typeText, { typeText = it }, Modifier.fillMaxWidth().testTag("input_type_text"), label = { Text("Texto para o campo selecionado") })
        BodyText("O JARVIS não digita em campos de senha. Toque antes no campo de destino no outro aplicativo.")
        BigButton("Digitar no campo selecionado", "btn_type_text", enabled = typeText.isNotBlank(), outlined = true) { runCmd(context, VoiceCommand.TYPE_TEXT, typeText) }
    }

    SectionLabel("REGISTRO DE AÇÕES")
    JCard {
        val actions = JarvisSession.actions
        if (actions.isEmpty()) BodyText("Nenhuma ação registrada.")
        val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-BR")) }
        actions.take(15).forEach { a ->
            Text("${fmt.format(Date(a.timestampMillis))}  ${if (a.success) "✓" else "✕"} ${a.description}", color = if (a.success) p.soft else p.bad, style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ---------------------------------------------------------------------------------------
// Abrir aplicativos instalados.
// ---------------------------------------------------------------------------------------
@Composable
fun AppsScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    var appQuery by remember { mutableStateOf("") }
    JCard {
        OutlinedTextField(appQuery, { appQuery = it }, Modifier.fillMaxWidth().testTag("input_app_query"), label = { Text("Nome do aplicativo") }, singleLine = true)
        BodyText("A sessão precisa estar iniciada em Controle do celular.")
        val apps = remember(appQuery, env.tick) {
            if (appQuery.isBlank()) emptyList() else AppCatalog.load(context).filter { it.label.contains(appQuery.trim(), ignoreCase = true) }.take(10)
        }
        if (appQuery.isNotBlank() && apps.isEmpty()) Text("Nenhum aplicativo instalado com esse nome.", color = p.warn, style = MaterialTheme.typography.bodySmall)
        apps.forEach { app ->
            BigButton(app.label, "btn_app_${app.packageName}", outlined = true) {
                if (!JarvisSession.isActive) setResult("✕ " + JarvisSession.blockedReason())
                else {
                    val ok = AppCatalog.launch(context, app.packageName)
                    JarvisSession.record(if (ok) "Aplicativo ${app.label} aberto" else "Falha ao abrir ${app.label}", ok)
                    setResult(if (ok) "✓ Abrindo ${app.label}." else "✕ Não consegui abrir ${app.label}.")
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Visão: leitura da tela (acessibilidade e OCR) e câmera.
// ---------------------------------------------------------------------------------------
@Composable
fun VisionScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    val serviceConnected = JarvisAccessibilityService.connected.value
    val captureActive = ScreenCaptureService.active.value
    val camGranted = env.granted(Manifest.permission.CAMERA)
    val cameraOn = JarvisSession.cameraOn.value
    var cameraText by remember { mutableStateOf("Nenhum texto lido pela câmera.") }
    var cameraFrames by remember { mutableIntStateOf(0) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val captureModule = when {
        captureActive -> ModuleState.ACTIVE
        Build.VERSION.SDK_INT >= 30 && serviceConnected -> ModuleState.AVAILABLE
        else -> ModuleState.WAITING_PERMISSION
    }
    val cameraModule = when {
        !camGranted -> ModuleState.WAITING_PERMISSION
        cameraError != null -> ModuleState.ERROR
        cameraOn -> ModuleState.ACTIVE
        else -> ModuleState.AVAILABLE
    }

    SectionLabel("LEITURA DA TELA")
    JCard {
        StateRow("Leitura por acessibilidade", if (serviceConnected) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
        StateRow("Captura de tela (OCR)", captureModule)
        ButtonColumn(listOf(Triple("Ler tela", "btn_read_screen", true), Triple("Ler tela por OCR", "btn_ocr_screen", true))) { tag ->
            if (tag == "btn_read_screen") runCmd(context, VoiceCommand.READ_SCREEN) else runCmd(context, VoiceCommand.READ_SCREEN_OCR)
        }
        Text(JarvisSession.screenReadResult.value, Modifier.testTag("txt_screen_read"), color = p.text, style = MaterialTheme.typography.bodySmall)
        JarvisSession.lastReading.value?.elements?.take(25)?.forEach { el ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${el.role.label}: ${el.label}", Modifier.weight(1f), color = p.soft, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (el.clickable) OutlinedButton(onClick = { runCmd(context, VoiceCommand.TAP_TEXT, el.label) }) { Text("Tocar") }
            }
        }
        Text("OCR: " + JarvisSession.ocrResult.value, Modifier.testTag("txt_ocr_result"), color = p.soft, style = MaterialTheme.typography.bodySmall, maxLines = 12, overflow = TextOverflow.Ellipsis)
        Text(ScreenCaptureService.status.value, Modifier.testTag("txt_capture_state"), color = if (captureActive) p.ok else p.soft, style = MaterialTheme.typography.bodySmall)
        if (captureActive) {
            BigButton("Parar captura de tela", "btn_capture_stop", outlined = true) { ScreenCaptureService.stop(context) }
        } else {
            BigButton("Autorizar captura de tela", "btn_capture_auth", outlined = true) {
                if (Build.VERSION.SDK_INT >= 33 && !env.granted(Manifest.permission.POST_NOTIFICATIONS) && Manifest.permission.POST_NOTIFICATIONS !in env.asked) {
                    env.request(Manifest.permission.POST_NOTIFICATIONS)
                } else env.launchCapture()
            }
        }
        BodyText("A captura só roda com o seu aviso do Android aceito, mostra a notificação \"Parar captura\" e nada é salvo em arquivo nem enviado para a internet.")
    }

    SectionLabel("CÂMERA")
    JCard {
        StateRow("Câmera traseira", cameraModule)
        Text(if (cameraOn) "CÂMERA LIGADA" else "CÂMERA DESLIGADA", Modifier.testTag("txt_camera_state"), color = if (cameraOn) p.ok else p.soft, fontWeight = FontWeight.Bold)
        BigButton(if (cameraOn) "Desligar câmera" else "Ligar câmera", "btn_camera_toggle") {
            if (!camGranted) env.request(Manifest.permission.CAMERA)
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
        Text("Quadros analisados: $cameraFrames", Modifier.testTag("txt_camera_frames"), color = p.soft, style = MaterialTheme.typography.bodySmall)
        cameraError?.let { Text("Erro: $it", Modifier.testTag("txt_camera_error"), color = p.bad, style = MaterialTheme.typography.bodySmall) }
        Text("Texto lido: $cameraText", Modifier.testTag("txt_camera_text"), color = p.text, style = MaterialTheme.typography.bodySmall, maxLines = 8, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------------------------
// Localização e rotas.
// ---------------------------------------------------------------------------------------
@Composable
fun LocationScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    val location = LocationController.status.value
    val locGranted = env.granted(Manifest.permission.ACCESS_FINE_LOCATION) || env.granted(Manifest.permission.ACCESS_COARSE_LOCATION)
    var destination by remember { mutableStateOf("") }
    val gpsModule = when (location.kind) {
        LocationController.Kind.NO_PERMISSION -> ModuleState.WAITING_PERMISSION
        LocationController.Kind.SEARCHING -> ModuleState.RUNNING
        LocationController.Kind.FIXED, LocationController.Kind.LAST_KNOWN -> ModuleState.ACTIVE
        LocationController.Kind.DISABLED, LocationController.Kind.MOCK -> ModuleState.BLOCKED
        LocationController.Kind.NO_SIGNAL, LocationController.Kind.ERROR -> ModuleState.ERROR
        LocationController.Kind.IDLE -> if (locGranted) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION
    }
    SectionLabel("MINHA POSIÇÃO")
    JCard {
        StateRow("Localização", gpsModule)
        Text(location.kind.label, color = p.primary, style = MaterialTheme.typography.labelMedium)
        Text(location.message, Modifier.testTag("txt_location"), color = p.text, style = MaterialTheme.typography.bodySmall)
        BigButton(if (location.kind == LocationController.Kind.SEARCHING) "Buscando…" else "Obter localização", "btn_location", enabled = location.kind != LocationController.Kind.SEARCHING) {
            if (!locGranted) env.request(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            else LocationController.request(context) { st -> JarvisSession.record("Localização: ${st.kind.label}", st.hasPosition) }
        }
        if (location.kind == LocationController.Kind.DISABLED) {
            BigButton("Ligar localização", "btn_location_settings", outlined = true) {
                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        if (location.hasPosition) {
            BigButton("Ver posição no mapa", "btn_location_map", outlined = true) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RouteBuilder.positionGeo(location.latitude!!, location.longitude!!))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    setResult("✕ Nenhum aplicativo de mapas abriu a posição.")
                }
            }
        }
    }
    SectionLabel("ROTA")
    JCard {
        OutlinedTextField(destination, { destination = it }, Modifier.fillMaxWidth().testTag("input_destination"), label = { Text("Destino da rota") }, singleLine = true)
        ButtonColumn(listOf(Triple("Rota no Google Maps", "btn_route_google", destination.isNotBlank()), Triple("Outro app de mapas", "btn_route_other", destination.isNotBlank()))) { tag ->
            setResult(CommandExecutor(context).openRoute(destination, preferGoogle = tag == "btn_route_google"))
        }
    }
}

// ---------------------------------------------------------------------------------------
// Atualizações.
// ---------------------------------------------------------------------------------------
@Composable
fun UpdatesScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    JCard {
        Text("Versão instalada: $APP_VERSION", Modifier.testTag("txt_version"), color = p.text, fontWeight = FontWeight.Bold)
        Text(JarvisUpdater.status.value, Modifier.testTag("txt_update_status"), color = p.soft, style = MaterialTheme.typography.bodySmall)
        BigButton("Verificar agora", "btn_update_check", enabled = JarvisUpdater.configured && !JarvisUpdater.busy.value, outlined = true) { JarvisUpdater.check(context) }
        JarvisUpdater.available.value?.let { m ->
            if (m.notes.isNotBlank()) BodyText("Novidades: ${m.notes}")
            BigButton("Atualizar para ${m.versionName}", "btn_update_install", enabled = !JarvisUpdater.busy.value) { JarvisUpdater.downloadAndInstall(context) }
        }
    }
    SectionLabel("COMO FUNCIONA")
    JCard {
        BodyText("Ao abrir, o JARVIS confere se há versão nova. Se houver, baixa, confere a assinatura do arquivo (SHA-256) e chama o instalador do Android.")
        BodyText("O Android sempre pede um toque de confirmação em “Atualizar”. Na primeira vez ele também pede para permitir “Instalar apps desconhecidos” para o JARVIS.")
    }
}

// ---------------------------------------------------------------------------------------
// Ajustes: tema, empresa, voz, escuta, permissões e módulos.
// ---------------------------------------------------------------------------------------
@Composable
fun SettingsScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    fun save() = JarvisSettings.save(context)

    SectionLabel("TEMA")
    JCard {
        JarvisTheme.entries.forEach { t ->
            ChoiceRow(t.label, null, JarvisSettings.theme.value == t, "opt_theme_${t.id}") { JarvisSettings.theme.value = t; save() }
        }
    }

    SectionLabel("EMPRESA")
    JCard {
        var company by remember { mutableStateOf(JarvisSettings.company.value) }
        OutlinedTextField(company, { company = it.take(60) }, Modifier.fillMaxWidth().testTag("input_company"), label = { Text("Nome da empresa") }, singleLine = true)
        BigButton("Salvar nome", "btn_company_save", enabled = company.isNotBlank() && company != JarvisSettings.company.value, outlined = true) {
            JarvisSettings.company.value = company.trim(); save()
        }
    }

    SectionLabel("VOZ DO JARVIS")
    JCard {
        BodyText("Vozes masculinas, calmas, em português do Brasil. Nenhuma imita ou clona a voz de um ator ou pessoa real.")
        if (!JarvisSettings.geminiConfigured.value) Text("As vozes do Gemini precisam da chave. Sem ela a voz principal fica indisponível, e o aviso aparece na conversa e no Diagnóstico.", Modifier.testTag("txt_voice_needs_key"), color = p.warn, style = MaterialTheme.typography.labelSmall)
        JarvisSpeaker.mainVoiceProblem.value?.let { Text(it, Modifier.testTag("txt_voice_problem_settings"), color = p.bad, style = MaterialTheme.typography.labelSmall) }
        val current = JarvisSettings.voice.value
        GeminiVoices.MALE.forEach { (name, note) ->
            ChoiceRow("Gemini · $name", note, current == "gemini:$name", "opt_voice_$name") {
                JarvisSettings.voice.value = "gemini:$name"
                JarvisSettings.brain.value = JarvisSettings.brain.value.copy(voice = name)
                save()
            }
        }
        ChoiceRow("Voz do sistema (padrão pt-BR)", "Funciona sem internet", current == "sistema", "opt_voice_sistema") { JarvisSettings.voice.value = "sistema"; save() }
        JarvisSpeaker.systemVoices().take(8).forEach { name ->
            ChoiceRow("Sistema · $name", null, current == "sistema:$name", "opt_voice_sys_$name") { JarvisSettings.voice.value = "sistema:$name"; save() }
        }
        Text("Velocidade: ${"%.1f".format(Locale.forLanguageTag("pt-BR"), JarvisSettings.rate.floatValue)}×", color = p.text, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = JarvisSettings.rate.floatValue, onValueChange = { JarvisSettings.rate.floatValue = (it * 10).toInt() / 10f },
            onValueChangeFinished = { save() }, valueRange = 0.6f..1.5f, steps = 8, modifier = Modifier.testTag("slider_rate")
        )
        BigButton("▶ Ouvir exemplo", "btn_voice_sample", outlined = true) {
            JarvisSpeaker.speak(context, "Às suas ordens, ${JarvisSettings.brain.value.title}. Esta é a minha voz.", force = true)
        }
        BodyText("Frases repetidas tocam gravadas, sem gastar o limite. Quando o limite de um modelo acaba, entra o próximo com a mesma voz; depois a voz reserva do Azure e, por último, a do aparelho.")
    }

    SectionLabel("ESCUTA")
    JCard {
        ToggleRow("Escuta contínua", "Ouvir enquanto a tela do JARVIS estiver aberta", JarvisSettings.continuousListening.value, "sw_continuous") {
            JarvisSettings.continuousListening.value = it; save()
            if (it) JarvisListener.start(context) else JarvisListener.stop()
        }
        ToggleRow("Atender só quando eu disser “Jarvis”", null, JarvisSettings.wakeWord.value, "sw_wake") { JarvisSettings.wakeWord.value = it; save() }
        ToggleRow("Responder em voz alta", null, JarvisSettings.speakReplies.value, "sw_speak") { JarvisSettings.speakReplies.value = it; save() }
        BodyText("O JARVIS pausa o microfone enquanto fala, para não ouvir a própria voz.")
    }

    SectionLabel("PERMISSÕES")
    JCard {
        jarvisPermissions().forEach { perm ->
            val st = env.statusOf(perm.permission)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(perm.title, color = p.text, fontWeight = FontWeight.SemiBold)
                    Text(perm.purpose, color = p.faint, style = MaterialTheme.typography.labelSmall)
                    Text(st.label, color = if (st == PermissionStatus.GRANTED) p.ok else p.warn, style = MaterialTheme.typography.labelSmall)
                }
                if (st != PermissionStatus.GRANTED) {
                    OutlinedButton(onClick = { env.request(perm.permission) }) { Text(if (st == PermissionStatus.PERMANENTLY_DENIED) "Configurações" else "Autorizar") }
                }
            }
        }
        BigButton("Ligar controle do celular (acessibilidade)", "btn_settings_accessibility", outlined = true) { ControleCelular.abrirServico(context) }
        if (ControleCelular.temConfiguracaoRestrita) {
            BigButton("Liberar configuração restrita", "btn_settings_restricted", outlined = true) { ControleCelular.abrirInfoDoApp(context) }
        }
    }

    SectionLabel("DESPERTADORES E LEMBRETES")
    JCard {
        val v = AgendaAndroid.versao.intValue
        val itens = remember(v) { AgendaAndroid.lista(context).filter { it.estado == "ativo" }.sortedBy { it.quando } }
        BodyText("Diga, por exemplo: “Jarvis, me acorda amanhã às 6h30”, “me lembra daqui a 20 minutos de tirar o bolo” ou “todo dia às 8 me lembra do remédio”. Despertador vai direto para o app Relógio do celular.")
        if (!AgendaAndroid.podeExato(context)) {
            BodyText("Para os lembretes tocarem na hora exata, permita “Alarmes e lembretes” para o JARVIS.", soft = false)
            BigButton("PERMITIR ALARMES NA HORA EXATA", "btn_exact_alarm", outlined = true) { AgendaAndroid.pedirExato(context) }
        }
        if (itens.isEmpty()) BodyText("Nada marcado.")
        itens.forEach { i ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("• " + br.com.jarvis.assistant.core.Agenda.descrever(i) + if (i.noRelogio) " (Relógio)" else "", Modifier.weight(1f), color = p.soft, style = MaterialTheme.typography.bodyMedium)
                if (!i.noRelogio) OutlinedButton(onClick = { AgendaAndroid.cancelar(context, i.id) }) { Text("Cancelar") }
            }
        }
        if (itens.any { it.noRelogio }) BodyText("Os despertadores do Relógio se apagam no próprio app Relógio.")
    }

    SectionLabel("MEMÓRIA DO JARVIS")
    JCard {
        LaunchedEffect(Unit) { JarvisBrain.loadMemory(context) }
        val count = JarvisBrain.memoryCount.intValue
        var facts by remember(count) { mutableStateOf(JarvisBrain.memory.facts()) }
        BodyText("Fica guardada só neste celular, cifrada, e continua depois de fechar o JARVIS. Para guardar, diga: “Jarvis, lembre que…”. Para tirar: “Jarvis, esqueça…”. Senhas e números de documento nunca são guardados.")
        Text(if (facts.isEmpty()) "Ainda não há lembranças guardadas." else "${facts.size} ${if (facts.size == 1) "lembrança" else "lembranças"}:",
            Modifier.testTag("txt_memory_count"), color = p.text, style = MaterialTheme.typography.bodyMedium)
        facts.forEachIndexed { i, f ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("• " + f.text, Modifier.weight(1f), color = p.soft, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { JarvisBrain.memory.forgetAt(i); JarvisBrain.saveMemory(context); facts = JarvisBrain.memory.facts() }) { Text("Esquecer") }
            }
        }
        if (facts.isNotEmpty()) BigButton("Apagar toda a memória", "btn_memory_clear", outlined = true) {
            JarvisBrain.forgetAll(context); facts = emptyList()
        }
    }

    SectionLabel("MÓDULOS")
    JCard {
        StateRow("Inteligência (Gemini)", if (JarvisSettings.geminiConfigured.value) ModuleState.ACTIVE else ModuleState.WAITING_PERMISSION)
        StateRow("Memória", ModuleState.ACTIVE)
        StateRow("Escuta contínua", when (JarvisListener.state.value) {
            JarvisListener.State.LISTENING -> ModuleState.ACTIVE
            JarvisListener.State.PAUSED -> ModuleState.RUNNING
            JarvisListener.State.UNAVAILABLE -> ModuleState.BLOCKED
            JarvisListener.State.OFF -> if (env.micGranted) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION
        })
        StateRow("Controle do celular", if (JarvisAccessibilityService.connected.value) ModuleState.ACTIVE else ModuleState.WAITING_PERMISSION)
        StateRow("Câmera", if (env.granted(Manifest.permission.CAMERA)) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
        StateRow("GPS", if (env.granted(Manifest.permission.ACCESS_FINE_LOCATION) || env.granted(Manifest.permission.ACCESS_COARSE_LOCATION)) ModuleState.AVAILABLE else ModuleState.WAITING_PERMISSION)
        Text("Voz de resposta: " + JarvisSpeaker.status.value, color = p.soft, style = MaterialTheme.typography.labelSmall)
    }

    BigButton("Desenvolvedor RMD", "btn_open_dev", outlined = true) { JarvisNav.go(Screen.DESENVOLVEDOR) }
}

// ---------------------------------------------------------------------------------------
// Desenvolvedor RMD: chave do Gemini, modelo, ações liberadas, cliente e senha.
// ---------------------------------------------------------------------------------------
@Composable
fun DeveloperScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    var message by remember { mutableStateOf("") }

    if (!JarvisSettings.devUnlocked.value) {
        var password by remember { mutableStateOf("") }
        JCard {
            Text("Área protegida", color = p.text, fontWeight = FontWeight.Bold)
            BodyText("Digite a senha do desenvolvedor para ver e mudar a inteligência, as ações liberadas e os menus do cliente.")
            OutlinedTextField(
                password, { password = it.take(64) }, Modifier.fillMaxWidth().testTag("input_dev_password"),
                label = { Text("Senha do desenvolvedor") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            BigButton("Entrar", "btn_dev_login", enabled = password.isNotEmpty()) {
                val error = JarvisSettings.unlock(context, password)
                password = ""
                message = error ?: ""
            }
            if (message.isNotEmpty()) Text(message, Modifier.testTag("txt_dev_message"), color = p.bad, style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    fun save() = JarvisSettings.save(context)
    val brain = JarvisSettings.brain.value

    if (JarvisSettings.passwordIsInitial(context)) {
        Text("A senha ainda é a inicial. Recomendo trocar no fim desta tela.", Modifier.testTag("txt_dev_initial"), color = p.warn, style = MaterialTheme.typography.bodySmall)
    }

    SectionLabel("INTELIGÊNCIA (GEMINI)")
    JCard {
        var key by remember { mutableStateOf("") }
        var keyMessage by remember { mutableStateOf("") }
        Text(
            if (JarvisSettings.geminiConfigured.value) "✓ Chave guardada com proteção do Android" else "Nenhuma chave guardada",
            Modifier.testTag("txt_gemini_state"), color = if (JarvisSettings.geminiConfigured.value) p.ok else p.warn, fontWeight = FontWeight.Bold
        )
        OutlinedTextField(
            key, { key = it.trim().take(200) }, Modifier.fillMaxWidth().testTag("input_gemini_key"),
            label = { Text(if (JarvisSettings.geminiConfigured.value) "Nova chave do Gemini" else "Chave do Gemini") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        BigButton("Guardar chave", "btn_gemini_save", enabled = key.isNotEmpty()) {
            keyMessage = JarvisSettings.saveGeminiKey(context, key) ?: "✓ Chave guardada. Ela não aparece mais na tela."
            key = ""
        }
        if (JarvisSettings.geminiConfigured.value) {
            BigButton("Testar agora", "btn_gemini_test", outlined = true) {
                keyMessage = "Testando…"
                JarvisBrain.test(context) { keyMessage = it }
            }
            BigButton("Apagar chave", "btn_gemini_delete", outlined = true) {
                JarvisSettings.deleteGeminiKey(context); keyMessage = "Chave apagada. O JARVIS volta a usar só os comandos fixos."
            }
        }
        if (keyMessage.isNotEmpty()) Text(keyMessage, Modifier.testTag("txt_gemini_message"), color = if (keyMessage.startsWith("✕")) p.bad else p.soft, style = MaterialTheme.typography.bodySmall)
        Text("Como criar a chave (grátis):", color = p.text, style = MaterialTheme.typography.labelLarge)
        BodyText("1. No computador, abra aistudio.google.com e entre com a sua conta Google.")
        BodyText("2. Clique em “Get API key” (Obter chave de API) e depois em “Create API key” (Criar chave).")
        BodyText("3. Copie a chave, cole no campo acima e toque em Guardar chave.")
        BodyText("A chave fica cifrada no aparelho e nunca volta para a tela.")
    }

    SectionLabel("VOZ RESERVA (AZURE)")
    JCard {
        var azKey by remember { mutableStateOf("") }
        var azMsg by remember { mutableStateOf("") }
        var regiao by remember { mutableStateOf(JarvisSettings.azureRegion.value) }
        val azOk = JarvisSettings.azureConfigured.value
        BodyText("Entra sozinha quando acaba o limite dos três modelos de voz do Gemini, no lugar da voz do aparelho.")
        Text(if (azOk) "✓ Chave guardada com proteção do Android" else "Nenhuma chave guardada", Modifier.testTag("txt_azure_state"),
            color = if (azOk) p.ok else p.warn, fontWeight = FontWeight.Bold)
        OutlinedTextField(azKey, { azKey = it.trim().take(200) }, Modifier.fillMaxWidth().testTag("input_azure_key"),
            label = { Text(if (azOk) "Nova chave do Azure" else "Chave do Azure") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        OutlinedTextField(regiao, { regiao = it.take(30) }, Modifier.fillMaxWidth().testTag("input_azure_region"), label = { Text("Região do Azure") }, singleLine = true)
        BigButton("Guardar voz reserva", "btn_azure_save", enabled = azKey.isNotEmpty() || VozAzure.limparRegiao(regiao) != JarvisSettings.azureRegion.value) {
            val r = VozAzure.limparRegiao(regiao)
            azMsg = if (!VozAzure.regiaoValida(r)) "✕ Confira a região (ex.: brazilsouth)."
                else (if (azKey.isNotEmpty()) JarvisSettings.saveAzureKey(context, azKey)?.let { "✕ $it" } else null) ?: "✓ Guardado."
            if (azMsg.startsWith("✓")) { JarvisSettings.azureRegion.value = r; regiao = r; save() }
            azKey = ""
        }
        if (azOk) {
            BigButton("▶ Ouvir voz reserva", "btn_azure_test", outlined = true) {
                azMsg = "Testando…"
                JarvisBrain.testAzure(context) { r ->
                    r.onSuccess { azMsg = "✓ Voz reserva funcionando."; JarvisSpeaker.tocarTeste(it) }
                        .onFailure { azMsg = "✕ " + ((it as? br.com.jarvis.assistant.core.BrainError)?.speech ?: "Falhou.") }
                }
            }
            BigButton("Apagar chave do Azure", "btn_azure_delete", outlined = true) { JarvisSettings.deleteAzureKey(context); azMsg = "Chave apagada." }
        }
        if (azMsg.isNotEmpty()) Text(azMsg, Modifier.testTag("txt_azure_message"), color = if (azMsg.startsWith("✕")) p.bad else p.soft, style = MaterialTheme.typography.bodySmall)
        VozAzure.VOZES.forEach { v ->
            ChoiceRow(VozAzure.nome(v), null, JarvisSettings.azureVoice.value == v, "opt_azure_$v") { JarvisSettings.azureVoice.value = v; save() }
        }
    }

    SectionLabel("GPS REALÍSTICO (OPENROUTESERVICE)")
    JCard {
        var orsKey by remember { mutableStateOf("") }
        var orsMsg by remember { mutableStateOf("") }
        LaunchedEffect(Unit) { NavegacaoGps.carregar(context) }
        val orsOk = NavegacaoGps.chaveConfigurada.value
        Text(if (orsOk) "✓ Chave do GPS guardada com proteção do Android" else "Nenhuma chave do GPS guardada",
            Modifier.testTag("txt_ors_state"), color = if (orsOk) p.ok else p.warn, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            orsKey, { orsKey = it.trim().take(400) }, Modifier.fillMaxWidth().testTag("input_ors_key"),
            label = { Text(if (orsOk) "Nova chave do OpenRouteService" else "Chave do OpenRouteService") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        BigButton("Guardar chave do GPS", "btn_ors_save", enabled = orsKey.isNotEmpty()) {
            orsMsg = NavegacaoGps.guardarChave(context, orsKey)?.let { "✕ $it" } ?: "✓ Chave guardada. Diga: Jarvis, me leva para…"
            orsKey = ""
        }
        if (orsOk) {
            BigButton("Testar GPS agora", "btn_ors_test", outlined = true) { orsMsg = "Testando…"; NavegacaoGps.testar(context) { orsMsg = it } }
            BigButton("Apagar chave do GPS", "btn_ors_delete", outlined = true) {
                NavegacaoGps.apagarChave(context); orsMsg = "Chave apagada. As rotas voltam a abrir no Google Maps."
            }
        }
        if (orsMsg.isNotEmpty()) Text(orsMsg, Modifier.testTag("txt_ors_message"), color = if (orsMsg.startsWith("✕")) p.bad else p.soft, style = MaterialTheme.typography.bodySmall)
        Text("Como criar a chave (grátis, 2.000 rotas por dia):", color = p.text, style = MaterialTheme.typography.labelLarge)
        BodyText("1. Abra account.heigit.org/signup (pode ser no navegador do celular) e crie a conta.")
        BodyText("2. Confirme o e-mail, entre no painel e crie um token no plano Standard (gratuito).")
        BodyText("3. Copie o token, cole no campo acima e toque em Guardar chave do GPS.")
        BodyText("Com a chave, “Jarvis, me leva para…” abre o GPS com a câmera e a seta na pista. Sem ela, a rota abre no Google Maps.")
    }

    SectionLabel("MODELO DE IA")
    JCard {
        BrainConfig.MODELS.forEach { m ->
            ChoiceRow(m, if (m == BrainConfig.DEFAULT_MODEL) "mais novo, recomendado" else null, brain.model == m, "opt_model_$m") {
                JarvisSettings.brain.value = brain.copy(model = m); save()
            }
        }
        Text("Voz do Gemini", color = p.text, style = MaterialTheme.typography.labelLarge)
        BrainConfig.TTS_MODELS.forEach { m ->
            ChoiceRow(m, null, brain.ttsModel == m, "opt_tts_$m") { JarvisSettings.brain.value = brain.copy(ttsModel = m); save() }
        }
    }

    SectionLabel("TRATAMENTO")
    JCard {
        var title by remember { mutableStateOf(brain.title) }
        var name by remember { mutableStateOf(brain.userName) }
        OutlinedTextField(title, { title = it.take(30) }, Modifier.fillMaxWidth().testTag("input_title"), label = { Text("Como o JARVIS chama o usuário") }, singleLine = true)
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().testTag("input_user_name"), label = { Text("Nome do usuário") }, singleLine = true)
        BigButton("Salvar", "btn_title_save", enabled = title.isNotBlank(), outlined = true) {
            JarvisSettings.brain.value = JarvisSettings.brain.value.copy(title = title.trim(), userName = name.trim()); save()
        }
    }

    SectionLabel("AÇÕES PERMITIDAS PARA A IA")
    JCard {
        BodyText("Digitar texto e qualquer ação que envie, apague ou pague sempre pedem um “sim” antes.")
        MobileAction.entries.forEach { a ->
            ToggleRow(a.label, if (a.alwaysConfirm) "sempre pede confirmação" else null, a in brain.allowed, "sw_action_${a.id}") { on ->
                val now = JarvisSettings.brain.value
                JarvisSettings.brain.value = now.copy(allowed = if (on) now.allowed + a else now.allowed - a); save()
            }
        }
    }

    SectionLabel("CLIENTE · MENUS VISÍVEIS")
    JCard {
        JarvisMenu.entries.forEach { m ->
            ToggleRow(m.label, if (m in JarvisMenu.ALWAYS) "sempre visível" else null, m in JarvisSettings.menus.value, "sw_menu_${m.id}", enabled = m !in JarvisMenu.ALWAYS) { on ->
                JarvisSettings.menus.value = if (on) JarvisSettings.menus.value + m else JarvisSettings.menus.value - m; save()
            }
        }
    }

    SectionLabel("SENHA DO DESENVOLVEDOR")
    JCard {
        var current by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var passMessage by remember { mutableStateOf("") }
        OutlinedTextField(current, { current = it.take(64) }, Modifier.fillMaxWidth().testTag("input_dev_current"), label = { Text("Senha atual") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(new, { new = it.take(64) }, Modifier.fillMaxWidth().testTag("input_dev_new"), label = { Text("Nova senha") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        BigButton("Trocar senha", "btn_dev_change", enabled = current.isNotEmpty() && new.isNotEmpty(), outlined = true) {
            passMessage = JarvisSettings.changePassword(context, current, new) ?: "✓ Senha trocada."
            current = ""; new = ""
        }
        if (passMessage.isNotEmpty()) Text(passMessage, color = if (passMessage.startsWith("✓")) p.ok else p.bad, style = MaterialTheme.typography.bodySmall)
    }

    BigButton("Sair da área Desenvolvedor RMD", "btn_dev_logout", outlined = true) { JarvisSettings.lock() }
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
                        // Copia o quadro e libera a câmera na hora; a cópia fica só na memória.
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
