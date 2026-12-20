package br.com.jarvis.assistant

import android.Manifest
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foto por voz: "Jarvis, tira uma foto" abre a câmera do próprio JARVIS, conta 3, 2, 1,
 * tira a foto e salva na galeria (pasta Imagens/JARVIS). Não precisa da acessibilidade.
 */
object FotoJarvis {
    val frente = mutableStateOf(false)
    val automatica = mutableStateOf(true)
    val pedido = mutableIntStateOf(0)
    val ultima = mutableStateOf<Uri?>(null)
    private val main = Handler(Looper.getMainLooper())

    fun pedir(context: Context, frente: Boolean, automatica: Boolean = true) {
        main.post {
            this.frente.value = frente
            this.automatica.value = automatica
            pedido.intValue++
            JarvisNav.go(Screen.FOTO)
        }
        // Traz o JARVIS para a frente (se o pedido veio com ele em segundo plano).
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    fun abrirGaleria(context: Context) {
        val uri = ultima.value ?: return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Ligar o controle do celular (serviço de acessibilidade), inclusive no Android 13+ com "configuração restrita". */
object ControleCelular {
    val precisamDoServico = setOf(
        VoiceCommand.BACK, VoiceCommand.HOME, VoiceCommand.RECENTS, VoiceCommand.SCROLL_UP, VoiceCommand.SCROLL_DOWN,
        VoiceCommand.READ_SCREEN, VoiceCommand.TAP_TEXT, VoiceCommand.TYPE_TEXT
    )
    private val main = Handler(Looper.getMainLooper())

    fun mostrarGuia() = main.post { JarvisNav.go(Screen.CONTROLE) }

    /** Abre direto a página do "JARVIS Mobile Control" (Android 13+); nos outros, a lista de acessibilidade. */
    fun abrirServico(context: Context) {
        val direto = if (Build.VERSION.SDK_INT >= 33) Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(context, JarvisAccessibilityService::class.java).flattenToString()) else null
        val ok = direto?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } ?: false
        if (!ok) runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Página "Informações do app" do JARVIS, onde fica "Permitir configurações restritas" (menu ⋮). */
    fun abrirInfoDoApp(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Android 13+ bloqueia a acessibilidade de apps instalados fora da loja até liberar a configuração restrita. */
    val temConfiguracaoRestrita: Boolean get() = Build.VERSION.SDK_INT >= 33
}

@Composable
fun FotoScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val camOk = env.granted(Manifest.permission.CAMERA)
    val precisaGravar = Build.VERSION.SDK_INT < 29 && !env.granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    val frente = FotoJarvis.frente.value
    val pedido = FotoJarvis.pedido.intValue
    var captura by remember { mutableStateOf<ImageCapture?>(null) }
    var contagem by remember { mutableIntStateOf(0) }
    var aviso by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }

    fun fotografar() {
        val ic = captura ?: run { aviso = "A câmera ainda está abrindo…"; return }
        if (ocupado) return
        ocupado = true
        val nome = "JARVIS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val valores = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nome)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/JARVIS")
        }
        val saida = ImageCapture.OutputFileOptions.Builder(context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, valores).build()
        flash = true
        ic.takePicture(saida, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                ocupado = false
                FotoJarvis.ultima.value = r.savedUri
                aviso = "✓ Foto salva na galeria (Imagens › JARVIS)."
                JarvisSession.record("Foto salva na galeria", true)
                JarvisAssistant.result.value = "✓ Foto salva na galeria."
                JarvisSpeaker.speak(context, "Foto salva na galeria, senhor.")
            }
            override fun onError(e: ImageCaptureException) {
                ocupado = false
                aviso = "✕ Não consegui tirar a foto: ${e.message ?: "erro da câmera"}"
                JarvisSession.record("Erro ao tirar foto: ${e.message}", false)
            }
        })
    }

    LaunchedEffect(flash) { if (flash) { delay(180); flash = false } }

    // Pedido por voz: conta 3, 2, 1 e tira a foto quando a câmera estiver pronta.
    LaunchedEffect(pedido, captura) {
        if (pedido == 0 || captura == null || !FotoJarvis.automatica.value) return@LaunchedEffect
        FotoJarvis.automatica.value = false
        delay(600)
        for (n in 3 downTo 1) { contagem = n; delay(1000) }
        contagem = 0
        fotografar()
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!camOk || precisaGravar) {
            JCard {
                BodyText(if (!camOk) "Para tirar fotos, o JARVIS precisa da permissão da câmera." else "Para salvar a foto na galeria, autorize o armazenamento.")
                BigButton("Autorizar", "btn_foto_permissao") {
                    env.request(if (!camOk) Manifest.permission.CAMERA else Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
            return@Column
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
            val previewView = remember {
                PreviewView(context).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
            }
            AndroidView({ previewView }, Modifier.fillMaxSize().testTag("foto_previa"))
            DisposableEffect(lifecycleOwner, frente) {
                var provider: ProcessCameraProvider? = null
                var fim = false
                val futuro = ProcessCameraProvider.getInstance(context)
                futuro.addListener({
                    if (fim) return@addListener
                    try {
                        val pr = futuro.get(); provider = pr
                        val quer = if (frente) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                        val outra = if (frente) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                        val sel = when { pr.hasCamera(quer) -> quer; pr.hasCamera(outra) -> outra; else -> null }
                        if (sel == null) { aviso = "✕ Nenhuma câmera neste aparelho."; return@addListener }
                        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                        pr.unbindAll()
                        pr.bindToLifecycle(lifecycleOwner, sel, preview, ic)
                        captura = ic
                    } catch (e: Exception) {
                        aviso = "✕ Não consegui abrir a câmera: ${e.message ?: e.javaClass.simpleName}"
                    }
                }, ContextCompat.getMainExecutor(context))
                onDispose { fim = true; captura = null; runCatching { provider?.unbindAll() } }
            }
            if (contagem > 0) {
                Text("$contagem", Modifier.align(Alignment.Center).testTag("foto_contagem"), color = Color.White,
                    fontSize = 120.sp, fontWeight = FontWeight.Bold)
            }
            if (flash) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.7f)))
        }
        if (aviso.isNotBlank()) Text(aviso, Modifier.testTag("foto_aviso"), color = if (aviso.startsWith("✕")) p.warn else p.ok, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) {
                BigButton(if (ocupado) "Salvando…" else "Tirar foto", "btn_foto_tirar", enabled = !ocupado && contagem == 0) { fotografar() }
            }
            Box(Modifier.weight(1f)) {
                BigButton(if (frente) "Câmera de trás" else "Câmera da frente", "btn_foto_trocar", outlined = true) {
                    FotoJarvis.frente.value = !frente
                }
            }
        }
        if (FotoJarvis.ultima.value != null) {
            BigButton("Ver a foto", "btn_foto_ver", outlined = true) { FotoJarvis.abrirGaleria(context) }
        }
        BodyText("Por voz: \"Jarvis, tira uma foto\" ou \"tira uma selfie\". A foto fica na galeria, em Imagens › JARVIS.")
    }
}
