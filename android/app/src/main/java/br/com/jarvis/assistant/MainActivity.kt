package br.com.jarvis.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import java.util.Locale
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { JarvisApp() }
    }
}

@Composable
private fun JarvisApp() {
    val context = LocalContext.current
    var sessionActive by JarvisAccessibilityService.sessionActive
    var cameraActive by remember { mutableStateOf(false) }
    var cameraText by remember { mutableStateOf("Aguardando texto visível na câmera.") }
    var locationText by remember { mutableStateOf("Localização ainda não consultada.") }
    var latitude by remember { mutableStateOf<Double?>(null) }
    var longitude by remember { mutableStateOf<Double?>(null) }
    var destinationText by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("Pronto para iniciar. Permissões só serão solicitadas quando você tocar em ativar.") }
    var accessibilityReady by remember { mutableStateOf(false) }
    var targetX by remember(context) { mutableStateOf((context.resources.displayMetrics.widthPixels / 2).toString()) }
    var targetY by remember(context) { mutableStateOf((context.resources.displayMetrics.heightPixels / 2).toString()) }
    var textToType by remember { mutableStateOf("") }
    var controlFeedback by remember { mutableStateOf("Verifique se o serviço JARVIS está ativado nas configurações.") }
    var voiceFeedback by remember { mutableStateOf("Comandos de voz ainda não iniciados.") }
    var ttsReady by remember { mutableStateOf(false) }
    val speechEngine = remember(context) { TextToSpeech(context) { status -> ttsReady = status == TextToSpeech.SUCCESS } }
    DisposableEffect(speechEngine) { onDispose { speechEngine.stop(); speechEngine.shutdown() } }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == android.app.Activity.RESULT_OK && !spoken.isNullOrBlank()) {
            val command = VoiceCommandParser.parse(spoken)
            val service = JarvisAccessibilityService.instance
            val response = when {
                !sessionActive -> "Inicie uma sessão do JARVIS antes de executar comandos."
                command == VoiceCommand.OPEN_SETTINGS ||
                    command == VoiceCommand.OPEN_MAPS ||
                    command == VoiceCommand.OPEN_BROWSER ||
                    command == VoiceCommand.OPEN_CALCULATOR -> launchVoiceApp(context, command)
                service == null -> "Ative o controle de acessibilidade do JARVIS para comandos de navegação e controle."
                command == VoiceCommand.BACK -> if (service.goBack()) "Voltando." else "Não consegui voltar."
                command == VoiceCommand.HOME -> if (service.goHome()) "Indo para o início." else "Não consegui abrir o início."
                command == VoiceCommand.RECENTS -> if (service.openRecents()) "Abrindo aplicativos recentes." else "Não consegui abrir os recentes."
                command == VoiceCommand.SCROLL_UP -> if (service.scroll(context.resources.displayMetrics.widthPixels / 2f, context.resources.displayMetrics.heightPixels * 0.72f, true)) "Rolando para cima." else "Não consegui rolar."
                command == VoiceCommand.SCROLL_DOWN -> if (service.scroll(context.resources.displayMetrics.widthPixels / 2f, context.resources.displayMetrics.heightPixels * 0.28f, false)) "Rolando para baixo." else "Não consegui rolar."
                else -> "Comando reconhecido: $spoken. Ainda não há uma ação configurada para esse comando."
            }
            voiceFeedback = "Você disse: $spoken. $response"
            if (ttsReady) speechEngine.speak(response, TextToSpeech.QUEUE_FLUSH, null, "jarvis-voice-response")
        } else {
            voiceFeedback = "Não consegui reconhecer o comando. Tente novamente."
        }
    }
    val permissionState = remember { mutableStateMapOf(
        "Câmera" to (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED),
        "Microfone" to (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED),
        "Localização" to (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    ) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionState["Câmera"] = result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        permissionState["Microfone"] = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        permissionState["Localização"] =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        statusMessage = "Permissões atualizadas. Voz, câmera com OCR e GPS já têm funções iniciais; os módulos avançados continuam em implementação."
    }

    // Recheck runtime permissions and the manually enabled accessibility service
    // whenever the user returns from Android Settings or another external screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    permissionState["Câmera"] =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    permissionState["Microfone"] =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    permissionState["Localização"] =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

                    accessibilityReady = JarvisAccessibilityService.instance != null
                    if (sessionActive && accessibilityReady) {
                        JarvisAccessibilityService.setSessionMonitoring(true)
                    } else if (!sessionActive || !accessibilityReady) {
                        JarvisAccessibilityService.setSessionMonitoring(false)
                    }
                    if (!permissionState["Câmera"]!!) {
                        cameraActive = false
                    }
                    if (!accessibilityReady) {
                        controlFeedback = "Serviço de acessibilidade desligado. Ative-o nas configurações do Android para liberar o controle."
                    } else {
                        controlFeedback = "Serviço de acessibilidade ativo neste aparelho."
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    // Do not leave the camera session running when the app is no longer visible.
                    cameraActive = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }



    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF42D9F5),
        secondary = Color(0xFF658BFF),
        background = Color(0xFF050B16),
        surface = Color(0xFF0D1929),
        surfaceVariant = Color(0xFF13243A),
        onSurface = Color(0xFFEAF7FF)
    )) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF050B16)) {
            Column(
                modifier = Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xFF081629), Color(0xFF050B16), Color(0xFF07101D)))
                ).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                JarvisHero(
                    active = sessionActive,
                    status = if (sessionActive) "SISTEMA ONLINE" else "SISTEMA EM ESPERA",
                    voiceState = if (permissionState["Microfone"] == true) {
                        if (sessionActive) "READY" else "STANDBY"
                    } else "LOCKED",
                    visionState = if (cameraActive && sessionActive) "ACTIVE" else if (permissionState["Câmera"] == true) "STANDBY" else "LOCKED",
                    gpsState = if (latitude != null && longitude != null) "FIXED" else if (permissionState["Localização"] == true) "READY" else "LOCKED"
                )
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (sessionActive) "SESSÃO ATIVA" else "SESSÃO ENCERRADA", style = MaterialTheme.typography.titleLarge)
                        Text(statusMessage)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                sessionActive = !sessionActive
                                JarvisAccessibilityService.setSessionMonitoring(sessionActive)
                                if (!sessionActive) {
                                    cameraActive = false
                                }
                                statusMessage = if (sessionActive) "Sessão local iniciada. O JARVIS observa somente o aplicativo em primeiro plano; câmera e microfone continuam desligados até autorização explícita." else "Sessão encerrada. Monitoramento pausado."
                            }) { Text(if (sessionActive) "Encerrar sessão" else "Iniciar sessão") }
                            OutlinedButton(onClick = {
                                permissionLauncher.launch(arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO,
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                ))
                            }) { Text("Permissões") }
                        }
                    }
                }
                TechSectionTitle("01", "VOZ E COMANDOS", "VOICE INTERFACE")
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Assistente por voz — comandos locais e abertura segura de aplicativos")
                        Text("Diga: voltar, início, recentes, rolar para cima/baixo, abrir configurações, mapas, navegador ou calculadora.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9CB8C9))
                        Text(voiceFeedback, style = MaterialTheme.typography.bodySmall)
                        Button(enabled = sessionActive, onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            } else {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Diga: voltar, início, recentes, rolar ou abrir configurações, mapas, navegador ou calculadora.")
                                }
                                try { voiceLauncher.launch(intent) } catch (_: Exception) {
                                    voiceFeedback = "Reconhecimento de voz indisponível neste aparelho."
                                }
                            }
                        }) { Text("Falar comando") }
                    }
                }
                TechSectionTitle("02", "GPS E LOCALIZAÇÃO", "POSITION / ROUTING")
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(locationText)
                        Button(enabled = sessionActive, onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            } else {
                                try {
                                    val client = LocationServices.getFusedLocationProviderClient(context)
                                    val token = CancellationTokenSource()
                                    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, token.token)
                                        .addOnSuccessListener { location ->
                                            if (location != null) {
                                                latitude = location.latitude
                                                longitude = location.longitude
                                                locationText = "Latitude: %.6f • Longitude: %.6f".format(Locale.US, location.latitude, location.longitude)
                                            } else {
                                                locationText = "GPS sem posição disponível. Verifique o sinal e tente novamente."
                                            }
                                        }
                                        .addOnFailureListener { error -> locationText = "Falha ao obter GPS: ${error.localizedMessage ?: "erro desconhecido"}" }
                                } catch (_: SecurityException) {
                                    locationText = "Permissão de localização não concedida."
                                }
                            }
                        }) { Text("Obter minha localização") }
                        if (latitude != null && longitude != null) {
                            OutlinedButton(onClick = {
                                val uri = Uri.parse("geo:${latitude},${longitude}?q=${latitude},${longitude}(JARVIS)")
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }) { Text("Abrir posição no mapa") }
                        }
                        OutlinedTextField(value = destinationText, onValueChange = { destinationText = it.take(180) }, label = { Text("Destino da rota") }, singleLine = true)
                        Button(enabled = sessionActive && latitude != null && longitude != null && destinationText.isNotBlank(), onClick = {
                            val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&origin=${latitude},${longitude}&destination=${Uri.encode(destinationText)}&travelmode=driving")
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }) { Text("Traçar rota no Google Maps") }
                        Text("A navegação e o trânsito são fornecidos pelo Google Maps externo nesta etapa; o JARVIS ainda não calcula rotas internamente.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                TechSectionTitle("03", "CÂMERA E VISÃO", "COMPUTER VISION")
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (cameraActive) "CÂMERA ATIVA — PRÉVIA LOCAL" else "CÂMERA DESLIGADA")
                        Text("A prévia só funciona durante uma sessão ativa e após permissão explícita. A imagem não é enviada a servidor; nesta etapa, somente OCR local tenta ler textos visíveis. Isso não identifica sozinho semáforos, faixas ou riscos.")
                        Button(enabled = sessionActive, onClick = {
                            if (!permissionState["Câmera"]!!) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                            } else {
                                cameraActive = !cameraActive
                            }
                        }) { Text(if (cameraActive) "Desligar câmera" else "Ativar prévia da câmera") }
                        if (cameraActive && sessionActive) {
                            CameraPreviewPanel(onTextDetected = { text -> cameraText = if (text.isBlank()) "Nenhum texto legível detectado." else text.take(500) })
                            Text("LEITURA DE TEXTO NA CÂMERA", style = MaterialTheme.typography.labelMedium)
                            Text(cameraText, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                TechSectionTitle("04", "DIAGNÓSTICO DE PERMISSÕES", "SECURITY / ACCESS")
                permissionState.forEach { (name, granted) ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(name)
                            Text(if (granted) "Autorizado" else "Não autorizado", color = if (granted) Color(0xFF54D6C8) else Color(0xFFFFC36B))
                        }
                    }
                }
                if (permissionState.values.any { !it }) {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF17253A))) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ALGUMAS PERMISSÕES ESTÃO DESATIVADAS", color = Color(0xFFFFC36B), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text("Quando uma permissão é negada permanentemente, habilite-a nas configurações do aplicativo. Ao retornar, o JARVIS atualizará o diagnóstico automaticamente.", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                context.startActivity(intent)
                            }) { Text("Abrir configurações do aplicativo") }
                        }
                    }
                }
                TechSectionTitle("05", "CONTROLE DO CELULAR", "DEVICE CONTROL")
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Acessibilidade — controle autorizado")
                        val activePackage = JarvisAccessibilityService.activeAppPackage.value
                        val activeAppLabel = remember(activePackage) {
                            if (activePackage.isNullOrBlank()) {
                                "Aguardando aplicativo em primeiro plano durante a sessão."
                            } else {
                                try {
                                    val appInfo = context.packageManager.getApplicationInfo(activePackage, 0)
                                    context.packageManager.getApplicationLabel(appInfo).toString()
                                } catch (_: Exception) {
                                    activePackage
                                }
                            }
                        }
                        Text("APLICATIVO EM PRIMEIRO PLANO", style = MaterialTheme.typography.labelMedium, color = Color(0xFF6FCDEB))
                        Text(activeAppLabel, style = MaterialTheme.typography.bodyMedium)
                        Text("Somente o nome do pacote do aplicativo ativo é observado automaticamente. A leitura ocorre apenas quando você toca em LER TELA na etiqueta flutuante; campos editáveis e senhas são excluídos, e o conteúdo não é salvo nem enviado.", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                        Text("Depois de ativar o serviço de acessibilidade, uma etiqueta flutuante JARVIS aparece sobre outros aplicativos durante a sessão. Toque em LER TELA para capturar o texto acessível e em PAUSAR para encerrar imediatamente. Volte ao JARVIS para consultar o resultado.", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                        Text(JarvisAccessibilityService.screenReadResult.value, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD5EAF5))

                        Text("Para permitir toques, rolagem, navegação e digitação em aplicativos compatíveis, o proprietário precisa ativar manualmente o serviço do JARVIS nas configurações do Android. O serviço não é ativado sozinho.")
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) { Text("Abrir configurações de acessibilidade") }
                        OutlinedButton(onClick = {
                            accessibilityReady = JarvisAccessibilityService.instance != null
                            controlFeedback = if (accessibilityReady) "Serviço ativo neste aparelho." else "Ative o serviço nas configurações e verifique novamente."
                        }) { Text("Verificar serviço") }
                        Text(if (accessibilityReady) "SERVIÇO ATIVO" else "SERVIÇO NÃO VERIFICADO", color = if (accessibilityReady) Color(0xFF54D6C8) else Color(0xFFFFC36B))
                        Text(controlFeedback, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = targetX, onValueChange = { targetX = it.filter(Char::isDigit).take(5) }, label = { Text("Coordenada X") }, singleLine = true)
                        OutlinedTextField(value = targetY, onValueChange = { targetY = it.filter(Char::isDigit).take(5) }, label = { Text("Coordenada Y") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = accessibilityReady && sessionActive, onClick = {
                                val ok = JarvisAccessibilityService.instance?.tap(targetX.toFloatOrNull() ?: 0f, targetY.toFloatOrNull() ?: 0f) == true
                                controlFeedback = if (ok) "Toque enviado." else "Não foi possível executar o toque."
                            }) { Text("Tocar") }
                            OutlinedButton(enabled = accessibilityReady && sessionActive, onClick = {
                                val ok = JarvisAccessibilityService.instance?.scroll(targetX.toFloatOrNull() ?: 0f, targetY.toFloatOrNull() ?: 0f, true) == true
                                controlFeedback = if (ok) "Rolagem solicitada." else "Falha ao rolar."
                            }) { Text("Rolar para cima") }
                            OutlinedButton(enabled = accessibilityReady && sessionActive, onClick = {
                                val ok = JarvisAccessibilityService.instance?.scroll(targetX.toFloatOrNull() ?: 0f, targetY.toFloatOrNull() ?: 0f, false) == true
                                controlFeedback = if (ok) "Rolagem para baixo solicitada." else "Falha ao rolar."
                            }) { Text("Rolar para baixo") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                controlFeedback = if (JarvisAccessibilityService.instance?.goBack() == true) "Voltar executado." else "Falha ao voltar."
                            }) { Text("Voltar") }
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                controlFeedback = if (JarvisAccessibilityService.instance?.goHome() == true) "Início executado." else "Falha ao ir para início."
                            }) { Text("Início") }
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                controlFeedback = if (JarvisAccessibilityService.instance?.openRecents() == true) "Recentes abertos." else "Falha ao abrir recentes."
                            }) { Text("Recentes") }
                        }
                        OutlinedTextField(value = textToType, onValueChange = { textToType = it.take(2000) }, label = { Text("Texto para digitar no campo ativo") }, minLines = 2)
                        Button(enabled = accessibilityReady && sessionActive && textToType.isNotBlank(), onClick = {
                            controlFeedback = if (JarvisAccessibilityService.instance?.typeIntoFocusedField(textToType) == true) "Texto enviado." else "Selecione um campo editável primeiro."
                        }) { Text("Digitar no campo ativo") }
                    }
                }
                TechSectionTitle("06", "MÓDULOS DO JARVIS", "SYSTEM COMPONENTS")
                ModuleStatus("Voz e comandos", "Parcial — comandos locais pt-BR, abertura de aplicativos permitidos e resposta por voz; conversa contextual pendente")
                ModuleStatus("Visão computacional", "Parcial — prévia CameraX e OCR local; semáforos, faixas e obstáculos ainda pendentes")
                ModuleStatus("GPS e navegação", "Parcial — posição atual e abertura no mapa; navegação turn-by-turn pendente")
                ModuleStatus("Trânsito em tempo real", "Planejado — depende de provedor externo")
                ModuleStatus("Contexto e inteligência", "Planejado — orquestrador ainda não implementado")
                ModuleStatus("Seta direcional 3D", "Planejado — depende do motor de navegação")
                Spacer(Modifier.height(8.dp))
                Text("Privacidade: câmera e GPS são processados localmente nesta etapa. O reconhecimento de fala é delegado ao serviço configurado no Android e pode depender da política desse provedor.", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                Text("Versão 0.1.0 • Base Android", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
        }
    }
}

private fun launchVoiceApp(context: android.content.Context, command: VoiceCommand): String {
    val intent = when (command) {
        VoiceCommand.OPEN_SETTINGS -> Intent(Settings.ACTION_SETTINGS)
        VoiceCommand.OPEN_MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))
        VoiceCommand.OPEN_BROWSER -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        VoiceCommand.OPEN_CALCULATOR -> Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_CALCULATOR")
        else -> return "Esse aplicativo não está na lista de comandos disponíveis."
    }
    return try {
        context.startActivity(intent)
        when (command) {
            VoiceCommand.OPEN_SETTINGS -> "Abrindo configurações."
            VoiceCommand.OPEN_MAPS -> "Abrindo mapas."
            VoiceCommand.OPEN_BROWSER -> "Abrindo navegador."
            VoiceCommand.OPEN_CALCULATOR -> "Abrindo calculadora."
            else -> "Comando executado."
        }
    } catch (_: Exception) {
        when (command) {
            VoiceCommand.OPEN_CALCULATOR -> "Não encontrei uma calculadora compatível neste aparelho."
            VoiceCommand.OPEN_MAPS -> "Não encontrei um aplicativo de mapas neste aparelho."
            VoiceCommand.OPEN_BROWSER -> "Não encontrei um navegador disponível."
            else -> "Não consegui abrir o aplicativo solicitado."
        }
    }
}

@Composable
private fun TechSectionTitle(index: String, title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(index, color = Color(0xFF42D9F5), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = Color(0xFFE4F7FF), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color(0xFF52758D), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.width(38.dp).height(2.dp).background(Brush.horizontalGradient(listOf(Color(0xFF42D9F5), Color.Transparent))))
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("J.A.R.V.I.S.", color = Color(0xFFE7FAFF), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("INTELLIGENT ASSISTANT", color = Color(0xFF6FCDEB), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text("v0.1.0", color = Color(0xFF6E91A8), style = MaterialTheme.typography.labelSmall)
                }
                JarvisEnergyCore(active = active)
                Text(status, color = if (active) Color(0xFF62F2D0) else Color(0xFF82B8D4), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (active) "Pronto para receber comandos" else "Inteligência pessoal • Voz • Visão • Controle",
                    color = Color(0xFFA8C6D8), style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    HeroMetric("VOICE", voiceState)
                    HeroMetric("VISION", visionState)
                    HeroMetric("GPS", gpsState)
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
private fun HeroMetric(label: String, value: String) {
    Column(
        modifier = Modifier.width(88.dp).background(Color(0xFF10263A), RoundedCornerShape(12.dp)).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = Color(0xFF719BB4), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color(0xFFD9F7FF), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ModuleStatus(title: String, status: String) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2D))) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(status, style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
        }
    }
}


@Composable
private fun CameraPreviewPanel(onTextDetected: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    } }
    DisposableEffect(lifecycleOwner, previewView) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!disposed) {
                provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                    } else {
                        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                        textRecognizer.process(input)
                            .addOnSuccessListener { result -> onTextDetected(result.text) }
                            .addOnCompleteListener { imageProxy.close() }
                    }
                }
                try {
                    provider?.unbindAll()
                    provider?.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (_: Exception) {
                    provider?.unbindAll()
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            provider?.unbindAll()
            textRecognizer.close()
            analysisExecutor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxWidth().height(240.dp))
}
