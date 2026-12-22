package br.com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import br.com.jarvis.assistant.core.Manobra
import br.com.jarvis.assistant.core.Navegacao
import br.com.jarvis.assistant.core.Ponto
import br.com.jarvis.assistant.core.Seta
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private val CIANO = Color(0xFF00E5FF)
private val CIANO_CLARO = Color(0xFF7FF6FF)
private val FUNDO = Color(0xE6041624)
private val TEXTO = Color(0xFFE8FBFF)
private val SUAVE = Color(0xFF9FE3EE)

/** Tela do GPS realístico: câmera de trás em tela cheia com a seta desenhada sobre a pista. */
class NavegacaoActivity : ComponentActivity() {
    companion object {
        private var atual: WeakReference<NavegacaoActivity>? = null
        fun fechar() { atual?.get()?.finish() }
    }

    private val gps by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val callback = object : LocationCallback() {
        override fun onLocationResult(r: LocationResult) {
            val l = r.lastLocation ?: return
            NavegacaoGps.atualizar(this@NavegacaoActivity, Ponto(l.latitude, l.longitude),
                if (l.hasSpeed()) l.speed else null, if (l.hasBearing()) l.bearing else null)
        }
    }
    private val permissoes = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { iniciarGps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        atual = WeakReference(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val faltam = listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (faltam.isNotEmpty()) permissoes.launch(faltam.toTypedArray())
        setContent { TelaNavegacao(onEncerrar = { NavegacaoGps.encerrar(this) }) }
    }

    @SuppressLint("MissingPermission")
    private fun iniciarGps() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).setMinUpdateIntervalMillis(500).build()
        runCatching { gps.requestLocationUpdates(req, callback, Looper.getMainLooper()) }
    }

    override fun onResume() {
        super.onResume()
        iniciarGps()
        // A escuta do JARVIS continua com o GPS aberto ("Jarvis, encerrar rota", "primeiro", "quanto falta").
        if (JarvisSettings.continuousListening.value) JarvisListener.start(this)
    }

    override fun onPause() {
        super.onPause()
        runCatching { gps.removeLocationUpdates(callback) }
        JarvisListener.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (atual?.get() === this) atual = null
        if (isFinishing && NavegacaoGps.ativo()) NavegacaoGps.encerrar(this)
    }
}

@Composable
private fun TelaNavegacao(onEncerrar: () -> Unit) {
    val fase = NavegacaoGps.fase.value
    Box(Modifier.fillMaxSize().background(Color(0xFF02070C))) {
        when (fase) {
            NavegacaoGps.Fase.NAVEGANDO, NavegacaoGps.Fase.CHEGOU -> Dirigindo(onEncerrar)
            else -> Escolhendo(onEncerrar)
        }
    }
}

// ---------------- destino: procurando / escolhendo ----------------

@Composable
private fun Escolhendo(onEncerrar: () -> Unit) {
    val context = LocalContext.current
    val fase = NavegacaoGps.fase.value
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("J.A.R.V.I.S", color = CIANO_CLARO, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 4.sp)
            Spacer(Modifier.weight(1f))
            Text("NAVEGAÇÃO", Modifier.border(1.dp, CIANO.copy(alpha = .45f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                color = Color(0xFFBDF6FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Holograma(Modifier.fillMaxWidth().height(240.dp))
        Text("VOCÊ PEDIU", Modifier.fillMaxWidth(), color = CIANO_CLARO, fontSize = 14.sp, textAlign = TextAlign.Center, letterSpacing = 1.sp)
        Text("\"${NavegacaoGps.pedido.value}\"", Modifier.fillMaxWidth().testTag("nav_pedido"), color = Color.White, fontSize = 22.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        val msg = NavegacaoGps.mensagem.value
        if (msg.isNotBlank()) Text(msg, Modifier.fillMaxWidth().testTag("nav_mensagem"),
            color = if (fase == NavegacaoGps.Fase.ERRO) Color(0xFFFF8A99) else Color(0xFFBDF6FF), fontSize = 16.sp, textAlign = TextAlign.Center)
        NavegacaoGps.opcoes.value.forEachIndexed { i, l ->
            val sel = i == 0
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(if (sel) CIANO.copy(alpha = .12f) else FUNDO)
                .border(if (sel) 1.5.dp else 1.dp, if (sel) CIANO else CIANO.copy(alpha = .35f), RoundedCornerShape(18.dp))
                .clickable { NavegacaoGps.escolher(context, i) }.padding(14.dp).testTag("nav_opcao_$i"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (sel) CIANO else Color.Transparent)
                    .border(1.5.dp, CIANO, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = if (sel) Color(0xFF02121C) else CIANO_CLARO, fontWeight = FontWeight.Black, fontSize = 18.sp)
                }
                Column(Modifier.weight(1f)) {
                    Text(l.nome, color = TEXTO, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (l.detalhe.isNotBlank()) Text(l.detalhe, color = SUAVE, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                l.distanciaM?.let { Text(Navegacao.textoDistancia(it), color = CIANO_CLARO, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (fase == NavegacaoGps.Fase.ESCOLHENDO) "Diga \"primeiro\", \"segundo\"… ou toque na opção." else "Aguarde…",
                Modifier.weight(1f), color = Color(0xFFCFEFF5), fontSize = 15.sp)
            Botao("Cancelar", Color(0xFFFF5A6E), "nav_cancelar", onEncerrar)
        }
    }
}

@Composable
private fun Holograma(modifier: Modifier) {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { t.floatValue = (it / 1_000_000_000.0 % 60).toFloat() } }
    Canvas(modifier.semantics { contentDescription = "Holograma do JARVIS" }) {
        val c = center; val r = size.minDimension * .42f
        rotate(t.floatValue * 25f, c) {
            drawCircle(CIANO.copy(alpha = .25f), r, c, style = Stroke(1.dp.toPx()))
            drawArc(CIANO.copy(alpha = .5f), 0f, 300f, false, Offset(c.x - r * .85f, c.y - r * .85f),
                androidx.compose.ui.geometry.Size(r * 1.7f, r * 1.7f), style = Stroke(2.dp.toPx()))
        }
        for (i in 0 until 14) {
            val a = i * 0.9 + t.floatValue * .6
            val d = r * (.15f + (i % 5) * .12f)
            drawCircle(CIANO.copy(alpha = .4f + (i % 3) * .2f), (2 + i % 3).dp.toPx(), Offset(c.x + (cos(a) * d).toFloat(), c.y + (sin(a) * d).toFloat()))
        }
    }
}

// ---------------- dirigindo: câmera + seta na pista ----------------

@Composable
private fun Dirigindo(onEncerrar: () -> Unit) {
    val pr = NavegacaoGps.progresso.value
    val m = pr?.proxima
    val chegou = NavegacaoGps.fase.value == NavegacaoGps.Fase.CHEGOU
    Box(Modifier.fillMaxSize()) {
        Camera(Modifier.fillMaxSize())
        Box(Modifier.fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color(0xDD020A14), Color(0x00020A14)))))
        if (m != null && pr != null && !chegou) SetaNaPista(Modifier.fillMaxSize(), Navegacao.seta(m.tipo), pr.ateManobra)

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
            CartaoManobra(m, pr?.ateManobra ?: 0.0, chegou)
            pr?.depois?.let { d ->
                Text("Depois: ${Navegacao.titulo(d).replaceFirstChar { it.lowercase() }}${d.rua.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}",
                    Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color(0x99041624))
                        .border(1.dp, CIANO.copy(alpha = .35f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
                    color = Color(0xFFBDF6FF), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (NavegacaoGps.mensagem.value.isNotBlank()) Text(NavegacaoGps.mensagem.value, Modifier.padding(top = 8.dp), color = Color(0xFFFFE08A), fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Minimapa(Modifier.size(96.dp))
                Velocimetro(NavegacaoGps.velocidadeKmh.value)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xEE020A14)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val chegada = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(System.currentTimeMillis() + ((pr?.tempoRestante ?: 0.0) * 1000).toLong()))
                    Info(Modifier.weight(1f), Navegacao.textoTempo(pr?.tempoRestante ?: 0.0), "tempo")
                    Info(Modifier.weight(1f), Navegacao.textoDistancia(pr?.restante ?: 0.0).replace("agora", "0 m"), "falta")
                    Info(Modifier.weight(1f), chegada, "chegada")
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(NavegacaoGps.destino.value?.nome ?: "", color = Color(0xFFCFEFF5), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("\"Jarvis, encerrar rota\"", color = CIANO_CLARO, fontSize = 14.sp)
                    }
                    Botao(if (chegou) "Fechar" else "Encerrar", Color(0xFFFF5A6E), "nav_encerrar", onEncerrar)
                }
            }
        }
    }
}

@Composable
private fun Camera(modifier: Modifier) {
    val context = LocalContext.current
    val dono = LocalLifecycleOwner.current
    val temCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    if (!temCamera) {
        Box(modifier.background(Color(0xFF0A0F16)), contentAlignment = Alignment.Center) {
            Text("Sem permissão da câmera: a seta aparece sem a imagem da rua.", Modifier.padding(32.dp), color = SUAVE, textAlign = TextAlign.Center)
        }
        return
    }
    val vista = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    AndroidView({ vista }, modifier.testTag("nav_camera"))
    DisposableEffect(dono) {
        var provedor: ProcessCameraProvider? = null
        var fim = false
        val futuro = ProcessCameraProvider.getInstance(context)
        futuro.addListener({
            if (fim) return@addListener
            runCatching {
                val p = futuro.get(); provedor = p
                val prev = Preview.Builder().build().also { it.surfaceProvider = vista.surfaceProvider }
                p.unbindAll(); p.bindToLifecycle(dono, CameraSelector.DEFAULT_BACK_CAMERA, prev)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { fim = true; runCatching { provedor?.unbindAll() } }
    }
}

/**
 * Seta "deitada" na faixa: começa embaixo, no meio da pista, sobe em perspectiva e dobra para o lado da manobra.
 * Quanto mais perto da manobra, mais cedo (mais embaixo na tela) a seta dobra.
 */
@Composable
private fun SetaNaPista(modifier: Modifier, seta: Seta, ateManobra: Double) {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { t.floatValue = ((it / 1_000_000L) % 1400L) / 1400f } }
    val curva = Navegacao.curva(seta).toFloat()
    // 0 = longe (dobra perto do horizonte), 1 = em cima (dobra logo à frente)
    val perto = (1f - (ateManobra.toFloat() / 250f)).coerceIn(0f, 1f)
    Canvas(modifier.semantics { contentDescription = "Seta: ${seta.name.lowercase().replace('_', ' ')}" }) {
        val w = size.width; val h = size.height
        val base = Offset(w * .56f, h * 1.0f)
        val horizonte = h * .42f
        val dobraY = horizonte + (h * .5f - horizonte) * perto + 40f
        val dobra = Offset(w * .55f, dobraY)
        val fimX = (w * .55f + curva * w * .42f).coerceIn(w * .05f, w * .95f)
        val fim = Offset(fimX, dobraY - h * .07f * (1f - kotlin.math.abs(curva) * .5f))
        val caminho = Path().apply {
            moveTo(base.x, base.y)
            quadraticTo(w * .55f, (base.y + dobra.y) / 2, dobra.x, dobra.y)
            quadraticTo(dobra.x + (fim.x - dobra.x) * .3f, fim.y, fim.x, fim.y)
        }
        drawPath(caminho, Brush.verticalGradient(listOf(CIANO.copy(alpha = .15f), CIANO.copy(alpha = .55f)), startY = horizonte, endY = h),
            style = Stroke(width = w * .13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // divisas pulsando ao longo do caminho, menores perto do horizonte
        val medida = android.graphics.PathMeasure(caminho.asAndroidPath(), false)
        val comp = medida.length
        val pos = FloatArray(2); val tan = FloatArray(2)
        for (i in 0 until 6) {
            val f = ((i + t.floatValue) / 6f).coerceIn(0f, 1f)
            medida.getPosTan(comp * (1f - f), pos, tan)
            val escala = (0.35f + 0.65f * ((pos[1] - horizonte) / (h - horizonte)).coerceIn(0f, 1f))
            val ang = Math.toDegrees(kotlin.math.atan2(tan[1].toDouble(), tan[0].toDouble())).toFloat() + 180f
            chevron(Offset(pos[0], pos[1]), w * .09f * escala, ang, alpha = .5f + .5f * (1f - f))
        }
    }
}

private fun DrawScope.chevron(c: Offset, tam: Float, anguloGraus: Float, alpha: Float) {
    rotate(anguloGraus + 90f, c) {
        val p = Path().apply {
            moveTo(c.x - tam, c.y + tam * .55f); lineTo(c.x, c.y - tam * .55f); lineTo(c.x + tam, c.y + tam * .55f)
        }
        drawPath(p, CIANO.copy(alpha = alpha * .35f), style = Stroke(tam * .6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, CIANO.copy(alpha = alpha), style = Stroke(tam * .32f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun CartaoManobra(m: Manobra?, ate: Double, chegou: Boolean) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xB8041624))
        .border(1.dp, CIANO.copy(alpha = .55f), RoundedCornerShape(20.dp)).padding(14.dp).testTag("nav_manobra"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(CIANO, Color(0xFF0077B6)))),
            contentAlignment = Alignment.Center) {
            IconeSeta(if (chegou || m == null) Seta.CHEGADA else Navegacao.seta(m.tipo), Modifier.size(40.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(if (chegou) "Chegou" else Navegacao.textoDistancia(ate), color = Color.White, fontWeight = FontWeight.Black, fontSize = 30.sp)
            Text(if (chegou) "Você chegou ao destino" else m?.let { Navegacao.titulo(it) } ?: "Siga pela rota", color = Color(0xFFBDF6FF), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            val rua = if (chegou) NavegacaoGps.destino.value?.nome.orEmpty() else m?.rua.orEmpty()
            if (rua.isNotBlank()) Text(rua, color = TEXTO, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun IconeSeta(seta: Seta, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height; val cor = Color(0xFF02121C); val s = Stroke(w * .12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val curva = Navegacao.curva(seta).toFloat()
        when (seta) {
            Seta.CHEGADA -> { drawCircle(cor, w * .3f, center, style = s); drawCircle(cor, w * .1f, center) }
            Seta.RETORNO -> {
                val p = Path().apply { moveTo(w * .7f, h * .9f); lineTo(w * .7f, h * .4f); quadraticTo(w * .7f, h * .1f, w * .45f, h * .1f); quadraticTo(w * .2f, h * .1f, w * .2f, h * .4f); lineTo(w * .2f, h * .7f) }
                drawPath(p, cor, style = s)
                drawPath(Path().apply { moveTo(w * .05f, h * .55f); lineTo(w * .2f, h * .75f); lineTo(w * .35f, h * .55f) }, cor, style = s)
            }
            else -> {
                val fimX = w * (.5f + curva * .4f); val fimY = if (curva == 0f) h * .1f else h * (.3f - kotlin.math.abs(curva) * .05f)
                val p = Path().apply { moveTo(w * .5f, h * .92f); lineTo(w * .5f, h * .55f); quadraticTo(w * .5f, fimY, fimX, fimY) }
                drawPath(p, cor, style = s)
                val ang = if (curva == 0f) -90f else if (curva > 0) 0f else 180f
                rotate(ang + 90f, Offset(fimX, fimY)) {
                    drawPath(Path().apply { moveTo(fimX - w * .16f, fimY + w * .14f); lineTo(fimX, fimY - w * .02f); lineTo(fimX + w * .16f, fimY + w * .14f) }, cor, style = s)
                }
            }
        }
    }
}

@Composable
private fun Velocimetro(kmh: Int) {
    Box(Modifier.size(96.dp).clip(CircleShape).background(Color(0xEB041624)).border(2.dp, CIANO, CircleShape).testTag("nav_velocidade"),
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$kmh", color = Color.White, fontWeight = FontWeight.Black, fontSize = 34.sp)
            Text("km/h", color = CIANO_CLARO, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

/** Mapinha com a rota à frente, girado para o lado em que o carro anda. */
@Composable
private fun Minimapa(modifier: Modifier) {
    val rota = NavegacaoGps.rota.value ?: return
    val aqui = NavegacaoGps.posicao.value ?: return
    val rumo = NavegacaoGps.rumoCarro.value
    Canvas(modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF06131F)).border(1.dp, CIANO.copy(alpha = .55f), RoundedCornerShape(18.dp))
        .semantics { contentDescription = "Mapinha da rota" }) {
        val escala = size.width / 700f   // ~700 m de largura
        val cx = size.width / 2; val cy = size.height * .7f
        val cosLat = cos(Math.toRadians(aqui.lat))
        fun xy(p: Ponto): Offset {
            val dx = (p.lon - aqui.lon) * 111_320.0 * cosLat; val dy = (p.lat - aqui.lat) * 110_540.0
            val r = Math.toRadians(-rumo)
            val rx = dx * cos(r) - dy * sin(r); val ry = dx * sin(r) + dy * cos(r)
            return Offset(cx + (rx * escala).toFloat(), cy - (ry * escala).toFloat())
        }
        val perto = rota.pontos.filter { Navegacao.distancia(it, aqui) < 900 }
        if (perto.size >= 2) {
            val p = Path().apply { moveTo(xy(perto[0]).x, xy(perto[0]).y); perto.drop(1).forEach { val o = xy(it); lineTo(o.x, o.y) } }
            drawPath(p, CIANO, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawPath(Path().apply { moveTo(cx, cy - 9.dp.toPx()); lineTo(cx - 7.dp.toPx(), cy + 7.dp.toPx()); lineTo(cx, cy + 3.dp.toPx()); lineTo(cx + 7.dp.toPx(), cy + 7.dp.toPx()); close() }, Color.White)
    }
}

@Composable
private fun Info(modifier: Modifier, valor: String, rotulo: String) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xCC041624)).border(1.dp, CIANO.copy(alpha = .3f), RoundedCornerShape(14.dp))
        .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(valor, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1)
        Text(rotulo, color = SUAVE, fontSize = 12.sp)
    }
}

@Composable
private fun Botao(texto: String, cor: Color, tag: String, onClick: () -> Unit) {
    Text(texto, Modifier.clip(RoundedCornerShape(14.dp)).background(cor.copy(alpha = .2f)).border(1.dp, cor, RoundedCornerShape(14.dp))
        .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp).testTag(tag), color = Color(0xFFFFD0D6), fontWeight = FontWeight.Bold, fontSize = 16.sp)
}
