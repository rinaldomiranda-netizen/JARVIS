package br.com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.jarvis.assistant.core.Alertas
import br.com.jarvis.assistant.core.ArGeo
import br.com.jarvis.assistant.core.Navegacao
import br.com.jarvis.assistant.core.Seta
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.floor

/** Mapa gratuito, sem chave (OpenFreeMap, dados do OpenStreetMap), no tema escuro. */
private const val ESTILO_MAPA = "https://tiles.openfreemap.org/styles/dark"

private val VERMELHO = Color(0xFFFF4D5E)
private val AMBAR = Color(0xFFFFC447)

/** Barra de baixo: uma linha só, para sobrar tela para o mapa ou a câmera. */
@Composable
private fun BarraRota(tempo: Double, falta: Double, camera: Boolean, chegou: Boolean, onModo: () -> Unit, onEncerrar: () -> Unit, empilhada: Boolean = false) {
    var confirmar by remember { mutableStateOf(false) }
    LaunchedEffect(confirmar) { if (confirmar) { delay(3500); confirmar = false } }
    val chegada = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(System.currentTimeMillis() + (tempo * 1000).toLong()))
    if (empilhada) {
        // Deitado: o tempo numa linha inteira (nada espremido), e os botões embaixo dele.
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xE6020A14))
            .border(1.dp, CIANO.copy(alpha = .35f), RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (confirmar) Text("Toque de novo no X para encerrar", color = Color(0xFFFFB3BC), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(Navegacao.textoTempo(tempo), color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp, maxLines = 1)
                Text("${Navegacao.textoDistancia(falta).replace("agora", "0 m")} · chega $chegada", color = SUAVE, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 2.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                BotaoRedondo(CIANO, "nav_modo", if (camera) "Ver mapa" else "Modo câmera", onModo) { cor -> if (camera) iconeMapa(cor) else iconeCamera(cor) }
                Text(if (camera) "mapa" else "câmera", color = SUAVE, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                BotaoRedondo(VERMELHO, "nav_encerrar", if (chegou) "Fechar" else "Encerrar rota", { if (confirmar || chegou) onEncerrar() else confirmar = true }) { cor -> iconeX(cor) }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Color(0xE6020A14))
        .border(1.dp, CIANO.copy(alpha = .35f), RoundedCornerShape(30.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            if (confirmar) Text("Toque de novo no X para encerrar", color = Color(0xFFFFB3BC), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            else {
                Text(Navegacao.textoTempo(tempo), color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp, maxLines = 1)
                Text("${Navegacao.textoDistancia(falta).replace("agora", "0 m")} · chega ${chegada}", color = SUAVE, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        BotaoRedondo(CIANO, "nav_modo", if (camera) "Ver mapa" else "Modo câmera", onModo) { cor -> if (camera) iconeMapa(cor) else iconeCamera(cor) }
        BotaoRedondo(VERMELHO, "nav_encerrar", if (chegou) "Fechar" else "Encerrar rota", { if (confirmar || chegou) onEncerrar() else confirmar = true }) { cor -> iconeX(cor) }
    }
}

@Composable
private fun BotaoRedondo(cor: Color, tag: String, descricao: String, onClick: () -> Unit, icone: DrawScope.(Color) -> Unit) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(cor.copy(alpha = .18f)).border(1.5.dp, cor, CircleShape)
        .clickable(onClick = onClick).testTag(tag).semantics { contentDescription = descricao }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(26.dp)) { icone(cor) }
    }
}

private fun DrawScope.iconeX(c: Color) {
    val s = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
    drawLine(c, Offset(size.width * .18f, size.height * .18f), Offset(size.width * .82f, size.height * .82f), s.width, StrokeCap.Round)
    drawLine(c, Offset(size.width * .82f, size.height * .18f), Offset(size.width * .18f, size.height * .82f), s.width, StrokeCap.Round)
}

private fun DrawScope.iconeCamera(c: Color) {
    val w = size.width; val h = size.height; val s = Stroke(2.4.dp.toPx(), join = StrokeJoin.Round)
    drawRoundRect(c, Offset(0f, h * .25f), androidx.compose.ui.geometry.Size(w, h * .65f), androidx.compose.ui.geometry.CornerRadius(w * .12f), style = s)
    drawRect(c, Offset(w * .32f, h * .1f), androidx.compose.ui.geometry.Size(w * .36f, h * .15f))
    drawCircle(c, w * .18f, Offset(w / 2, h * .57f), style = s)
}

private fun DrawScope.iconeMapa(c: Color) {
    val w = size.width; val h = size.height; val s = Stroke(2.4.dp.toPx(), join = StrokeJoin.Round)
    val p = Path().apply { moveTo(0f, h * .2f); lineTo(w * .33f, h * .05f); lineTo(w * .67f, h * .2f); lineTo(w, h * .05f); lineTo(w, h * .8f)
        lineTo(w * .67f, h * .95f); lineTo(w * .33f, h * .8f); lineTo(0f, h * .95f); close() }
    drawPath(p, c, style = s)
    drawLine(c, Offset(w * .33f, h * .05f), Offset(w * .33f, h * .8f), s.width)
    drawLine(c, Offset(w * .67f, h * .2f), Offset(w * .67f, h * .95f), s.width)
}

@Composable
internal fun Dirigindo(onEncerrar: () -> Unit) {
    val pr = NavegacaoGps.progresso.value
    val m = pr?.proxima
    val chegou = NavegacaoGps.fase.value == NavegacaoGps.Fase.CHEGOU
    val camera = NavegacaoGps.modoCamera.value
    val context = LocalContext.current
    val temCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    val deitado = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val trocarModo: () -> Unit = { NavegacaoGps.modoCamera.value = !camera; if (camera) VisaoEstrada.fechar() }

    Box(Modifier.fillMaxSize().background(Color(0xFF02070C))) {
        if (camera && temCamera) CameraAr(Modifier.fillMaxSize()) else MapaNavegacao(Modifier.fillMaxSize(), painelEsquerdo = if (deitado) LARGURA_PAINEL_DEITADO else 0.dp)
        if (!deitado) {
            Box(Modifier.fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color(0xCC020A14), Color(0x00020A14)))))
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
                CartaoManobra(m, pr?.ateManobra ?: 0.0, chegou)
                Depois(pr?.depois)
                if (camera) AvisoDaCamera()
                if (NavegacaoGps.mensagem.value.isNotBlank()) Text(NavegacaoGps.mensagem.value, Modifier.padding(top = 8.dp), color = AMBAR, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        VisaoEstrada.limite.value?.let { PlacaVelocidade(it) }
                        Velocimetro(NavegacaoGps.velocidadeKmh.value)
                    }
                    Spacer(Modifier.weight(1f))
                    if (camera) Minimapa(Modifier.size(96.dp))
                }
                Spacer(Modifier.height(8.dp))
                // Barra de baixo compacta: tempo · falta · chegada, e dois botões redondos (mapa/câmera e encerrar).
                BarraRota(pr?.tempoRestante ?: 0.0, pr?.restante ?: 0.0, camera, chegou, onModo = trocarModo, onEncerrar = onEncerrar)
            }
        } else {
            // Deitado: tudo numa coluna estreita à esquerda; o resto da tela fica livre para o mapa ou a pista.
            Box(Modifier.fillMaxHeight().width(LARGURA_PAINEL_DEITADO + 40.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xCC020A14), Color(0x00020A14)))))
            // safeDrawing: também foge do recorte da câmera frontal, que deitado fica na lateral da tela
            Row(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp)) {
                Column(Modifier.width(LARGURA_PAINEL_DEITADO).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CartaoManobra(m, pr?.ateManobra ?: 0.0, chegou)
                    if (camera) AvisoDaCamera()
                    if (NavegacaoGps.mensagem.value.isNotBlank()) Text(NavegacaoGps.mensagem.value, color = AMBAR, fontSize = 13.sp, maxLines = 2)
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Velocimetro(NavegacaoGps.velocidadeKmh.value)
                        VisaoEstrada.limite.value?.let { PlacaVelocidade(it) }
                    }
                    BarraRota(pr?.tempoRestante ?: 0.0, pr?.restante ?: 0.0, camera, chegou, onModo = trocarModo, onEncerrar = onEncerrar, empilhada = true)
                }
                Spacer(Modifier.weight(1f))
                if (camera) Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom) { Minimapa(Modifier.size(96.dp)) }
            }
        }
    }
}

private val LARGURA_PAINEL_DEITADO = 300.dp

@Composable
private fun Depois(d: br.com.jarvis.assistant.core.Manobra?) {
    d ?: return
    Text("Depois: ${Navegacao.titulo(d).replaceFirstChar { it.lowercase() }}${d.rua.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}",
        Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color(0x99041624))
            .border(1.dp, CIANO.copy(alpha = .35f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
        color = Color(0xFFBDF6FF), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun AvisoDaCamera() {
    val aviso = VisaoEstrada.aviso.value
    val sem = VisaoEstrada.semaforo.value
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (aviso != null) {
            val cor = if (aviso.first == Alertas.Nivel.PERIGO) VERMELHO else AMBAR
            Text(aviso.second, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cor.copy(alpha = .9f)).padding(12.dp).testTag("nav_alerta"),
                color = Color(0xFF14060A), fontWeight = FontWeight.Black, fontSize = 18.sp)
        }
        if (sem != null) Text("Semáforo: $sem", Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC041624)).padding(horizontal = 12.dp, vertical = 6.dp),
            color = when (sem) { "vermelho" -> VERMELHO; "amarelo" -> AMBAR; else -> Color(0xFF5CFF9D) }, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        if (!SensorRumo.calibrado) Text("Ajustando a câmera…", Modifier.clip(RoundedCornerShape(50))
            .background(Color(0xCC041624)).padding(horizontal = 10.dp, vertical = 4.dp), color = SUAVE, fontSize = 12.sp)
        VisaoEstrada.estado.value.takeIf { it.isNotBlank() }?.let { Text(it, color = AMBAR, fontSize = 12.sp) }
    }
}

@Composable
private fun PlacaVelocidade(limite: Int) {
    val acima = NavegacaoGps.velocidadeKmh.value > limite + 7
    Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White).border(7.dp, Color(0xFFE0182D), CircleShape).testTag("nav_limite"),
        contentAlignment = Alignment.Center) {
        Text("$limite", color = if (acima) Color(0xFFE0182D) else Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 22.sp)
    }
}

// ---------------- mapa de navegação ----------------

@Composable
private fun MapaNavegacao(modifier: Modifier, painelEsquerdo: androidx.compose.ui.unit.Dp = 0.dp) {
    val context = LocalContext.current
    val dono = LocalLifecycleOwner.current
    val mapView = remember { MapLibre.getInstance(context); MapView(context).also { it.onCreate(null) } }
    var mapa by remember { mutableStateOf<MapLibreMap?>(null) }
    var estilo by remember { mutableStateOf<Style?>(null) }

    DisposableEffect(dono) {
        var iniciado = false; var ativo = false
        fun ligar() { if (!iniciado) { mapView.onStart(); iniciado = true }; if (!ativo) { mapView.onResume(); ativo = true } }
        fun pausar() { if (ativo) { mapView.onPause(); ativo = false } }
        fun parar() { pausar(); if (iniciado) { mapView.onStop(); iniciado = false } }
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> ligar()
                Lifecycle.Event.ON_PAUSE -> pausar()
                Lifecycle.Event.ON_STOP -> parar()
                else -> {}
            }
        }
        dono.lifecycle.addObserver(obs)
        onDispose { dono.lifecycle.removeObserver(obs); parar(); runCatching { mapView.onDestroy() } }
    }
    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isRotateGesturesEnabled = false
            m.setStyle(Style.Builder().fromUri(ESTILO_MAPA)) { st ->
                st.addSource(GeoJsonSource("jarvis-rota", FeatureCollection.fromFeatures(listOf<Feature>())))
                st.addSource(GeoJsonSource("jarvis-manobra", FeatureCollection.fromFeatures(listOf<Feature>())))
                st.addLayer(LineLayer("jarvis-rota-borda", "jarvis-rota").withProperties(
                    PropertyFactory.lineColor(android.graphics.Color.parseColor("#00303F")), PropertyFactory.lineWidth(15f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
                st.addLayer(LineLayer("jarvis-rota-linha", "jarvis-rota").withProperties(
                    PropertyFactory.lineColor(android.graphics.Color.parseColor("#00E5FF")), PropertyFactory.lineWidth(9f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
                st.addLayer(CircleLayer("jarvis-manobra-ponto", "jarvis-manobra").withProperties(
                    PropertyFactory.circleRadius(9f), PropertyFactory.circleColor(android.graphics.Color.WHITE),
                    PropertyFactory.circleStrokeColor(android.graphics.Color.parseColor("#00E5FF")), PropertyFactory.circleStrokeWidth(4f)))
                realcarMapa(st)
                estilo = st
            }
            mapa = m
        }
    }
    val rota = NavegacaoGps.rota.value
    LaunchedEffect(estilo, rota) {
        val st = estilo ?: return@LaunchedEffect
        val r = rota ?: return@LaunchedEffect
        st.getSourceAs<GeoJsonSource>("jarvis-rota")?.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(r.pontos.map { Point.fromLngLat(it.lon, it.lat) })))
    }
    val proxima = NavegacaoGps.progresso.value?.proxima
    LaunchedEffect(estilo, rota, proxima) {
        val st = estilo ?: return@LaunchedEffect
        val r = rota ?: return@LaunchedEffect
        val p = proxima?.let { r.pontos.getOrNull(it.inicio) }
        st.getSourceAs<GeoJsonSource>("jarvis-manobra")?.setGeoJson(
            if (p == null) FeatureCollection.fromFeatures(listOf<Feature>()) else FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)))))
    }
    val densidade = LocalDensity.current
    BoxWithConstraints(modifier) {
        val alturaPx = with(densidade) { maxHeight.toPx() }
        val esquerdaPx = with(densidade) { painelEsquerdo.toPx() }.toDouble()
        val deitadoMapa = maxWidth > maxHeight
        // o carro fica na parte de baixo da tela, para ver mais da rua à frente (deitado: à direita do painel)
        val topo = alturaPx * (if (deitadoMapa) 0.30 else 0.42)
        LaunchedEffect(mapa) {
            val m = mapa ?: return@LaunchedEffect
            var primeiro = true
            while (true) {
                val r = NavegacaoGps.rota.value
                val acc = NavegacaoGps.acumuladoAtual()
                val s = NavegacaoGps.percorridoAgora(System.currentTimeMillis() + 1000)
                val (alvo, rumo) = if (r != null && acc != null && s != null) {
                    val (p, _) = ArGeo.pontoNaRota(r, acc, s.coerceAtMost(acc.last()))
                    p to ArGeo.rumoSuave(r, acc, s, 30.0)
                } else (NavegacaoGps.posicao.value ?: r?.pontos?.firstOrNull()) to NavegacaoGps.rumoCarro.value
                if (alvo != null) {
                    val kmh = NavegacaoGps.velocidadeKmh.value
                    val zoom = when { kmh > 80 -> 15.6; kmh > 50 -> 16.3; else -> 17.0 }
                    val pos = CameraPosition.Builder().target(LatLng(alvo.lat, alvo.lon)).zoom(zoom).tilt(55.0).bearing(rumo)
                        .padding(esquerdaPx, topo, 0.0, 0.0).build()
                    if (primeiro) { m.moveCamera(CameraUpdateFactory.newCameraPosition(pos)); primeiro = false }
                    else m.easeCamera(CameraUpdateFactory.newCameraPosition(pos), 1000, false)
                }
                delay(1000)
            }
        }
        AndroidView({ mapView }, Modifier.fillMaxSize().testTag("nav_mapa"))
        // o carro (seta) no ponto de foco do mapa
        Canvas(Modifier.fillMaxSize()) {
            val cx = (esquerdaPx + (size.width - esquerdaPx) / 2).toFloat(); val cy = (topo + (size.height - topo) / 2).toFloat()
            val t = 16.dp.toPx()
            drawCircle(CIANO.copy(alpha = .25f), t * 1.9f, Offset(cx, cy))
            drawPath(Path().apply { moveTo(cx, cy - t); lineTo(cx - t * .8f, cy + t * .8f); lineTo(cx, cy + t * .35f); lineTo(cx + t * .8f, cy + t * .8f); close() }, Color.White)
            drawPath(Path().apply { moveTo(cx, cy - t); lineTo(cx - t * .8f, cy + t * .8f); lineTo(cx, cy + t * .35f); lineTo(cx + t * .8f, cy + t * .8f); close() }, CIANO, style = Stroke(2.dp.toPx()))
        }
        Text("© OpenStreetMap · OpenFreeMap", Modifier.align(Alignment.BottomEnd).padding(4.dp), color = Color(0x99FFFFFF), fontSize = 9.sp)
    }
}

/**
 * O estilo escuro do OpenFreeMap pinta as ruas quase da cor do fundo (#181818 sobre #0C0C0C): no sol,
 * dentro do carro, só a linha da rota aparecia. Aqui as ruas, nomes, água e quadras ganham cor visível,
 * mantendo o visual escuro e tecnológico.
 */
private fun realcarMapa(st: Style) {
    fun cor(s: String) = android.graphics.Color.parseColor(s)
    val z = org.maplibre.android.style.expressions.Expression.zoom()
    fun larg(vararg p: Pair<Double, Double>) = org.maplibre.android.style.expressions.Expression.interpolate(
        org.maplibre.android.style.expressions.Expression.exponential(1.4), z,
        *p.map { org.maplibre.android.style.expressions.Expression.stop(it.first, it.second) }.toTypedArray())
    runCatching {
        (st.getLayer("background") as? org.maplibre.android.style.layers.BackgroundLayer)?.setProperties(PropertyFactory.backgroundColor(cor("#06121C")))
        for (l in st.layers) {
            val id = l.id
            when {
                l is org.maplibre.android.style.layers.FillLayer && (id == "water") -> l.setProperties(PropertyFactory.fillColor(cor("#0B3550")))
                l is org.maplibre.android.style.layers.FillLayer && (id.startsWith("landuse") || id.startsWith("landcover")) -> l.setProperties(PropertyFactory.fillColor(cor("#0A1C28")))
                l is org.maplibre.android.style.layers.FillLayer && id == "building" -> l.setProperties(PropertyFactory.fillColor(cor("#10283A")), PropertyFactory.fillOutlineColor(cor("#1D4A66")))
                l is LineLayer && id == "waterway" -> l.setProperties(PropertyFactory.lineColor(cor("#0E4A6E")))
                l is LineLayer && id == "highway_path" -> l.setProperties(PropertyFactory.lineColor(cor("#2C5266")))
                l is LineLayer && (id == "highway_minor" || id.endsWith("_subtle")) ->
                    l.setProperties(PropertyFactory.lineColor(cor("#3F6E86")), PropertyFactory.lineWidth(larg(12.0 to 1.0, 15.0 to 4.0, 17.0 to 11.0, 19.0 to 26.0)))
                l is LineLayer && id.endsWith("_casing") && id.startsWith("highway") ->
                    l.setProperties(PropertyFactory.lineColor(cor("#1B3B4E")))
                l is LineLayer && (id == "highway_major_inner") ->
                    l.setProperties(PropertyFactory.lineColor(cor("#5A8FAB")))
                l is LineLayer && (id == "highway_motorway_inner") ->
                    l.setProperties(PropertyFactory.lineColor(cor("#7DB6D1")))
                l is LineLayer && id.startsWith("railway") && !id.endsWith("dashline") -> l.setProperties(PropertyFactory.lineColor(cor("#24465A")))
                l is org.maplibre.android.style.layers.SymbolLayer && id.startsWith("highway_name") ->
                    l.setProperties(PropertyFactory.textColor(cor("#D6F1FF")), PropertyFactory.textHaloColor(cor("#03101A")), PropertyFactory.textHaloWidth(1.6f))
                l is org.maplibre.android.style.layers.SymbolLayer && (id.startsWith("place") || id == "water_name") ->
                    l.setProperties(PropertyFactory.textColor(cor("#9CC9DE")), PropertyFactory.textHaloColor(cor("#03101A")), PropertyFactory.textHaloWidth(1.4f))
            }
        }
    }
}

// ---------------- câmera com a faixa na pista ----------------

/** Campo de visão vertical (retrato) da câmera de trás, lido do próprio aparelho. */
private fun fovDaCamera(c: Context): Double = runCatching {
    val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
    val ch = cm.getCameraCharacteristics(id)
    val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first().toDouble()
    val tam = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!
    ArGeo.fovDoSensor(maxOf(tam.width, tam.height).toDouble(), focal)
}.getOrDefault(66.0).coerceIn(40.0, 100.0)

@Composable
private fun CameraAr(modifier: Modifier) {
    val context = LocalContext.current
    val dono = LocalLifecycleOwner.current
    val vista = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val fov = remember { fovDaCamera(context) }
    val analise = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(dono) {
        var provedor: ProcessCameraProvider? = null
        var fim = false
        val futuro = ProcessCameraProvider.getInstance(context)
        futuro.addListener({
            if (fim) return@addListener
            runCatching {
                val p = futuro.get(); provedor = p
                val prev = Preview.Builder().build().also { it.surfaceProvider = vista.surfaceProvider }
                val ia = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                ia.setAnalyzer(analise) { img -> VisaoEstrada.analisar(context.applicationContext, img) }
                p.unbindAll(); p.bindToLifecycle(dono, CameraSelector.DEFAULT_BACK_CAMERA, prev, ia)
            }.onFailure { VisaoEstrada.estado.value = "Não consegui abrir a câmera: ${it.message}" }
        }, ContextCompat.getMainExecutor(context))
        onDispose { fim = true; runCatching { provedor?.unbindAll() }; analise.shutdown() }
    }
    Box(modifier) {
        AndroidView({ vista }, Modifier.fillMaxSize().testTag("nav_camera"))
        FaixaNaPista(Modifier.fillMaxSize(), fov)
        CaixasDetectadas(Modifier.fillMaxSize())
    }
}

/** Ponto de uma lista de pontos da faixa numa posição fracionária (interpolação). */
private fun interp(l: List<ArGeo.Enu>, i: Double): ArGeo.Enu? {
    if (i < 0 || l.isEmpty()) return null
    val a = floor(i).toInt(); if (a >= l.size - 1) return null
    val t = i - a; val p = l[a]; val q = l[a + 1]
    return ArGeo.Enu(p.e + (q.e - p.e) * t, p.n + (q.n - p.n) * t, p.u + (q.u - p.u) * t)
}

@Composable
private fun FaixaNaPista(modifier: Modifier, fov: Double) {
    val vistaAndroid = androidx.compose.ui.platform.LocalView.current
    // Rotação da tela (0 em pé; 1/3 deitado). Lida de novo quando a tela gira (a tela é recriada).
    val rotacao = remember(androidx.compose.ui.platform.LocalConfiguration.current.orientation) {
        runCatching { vistaAndroid.display?.rotation }.getOrNull() ?: 0
    }
    var agora by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { agora = it } }
    Canvas(modifier) {
        if (agora < 0L) return@Canvas // lê o relógio para redesenhar a cada quadro
        val r = NavegacaoGps.rota.value ?: return@Canvas
        val acc = NavegacaoGps.acumuladoAtual() ?: return@Canvas
        val s = NavegacaoGps.percorridoAgora() ?: return@Canvas
        // Traçado estável: "cima" filtrado e rumo da rua (não balança com a trepidação do carro).
        val rumoRua = ArGeo.rumoSuave(r, acc, (s - 4.0).coerceAtLeast(0.0), 10.0)
        val andando = NavegacaoGps.velocidadeKmh.value >= 8
        val mat = SensorRumo.matrizEstavel(agora, rumoRua, andando) ?: return@Canvas
        val corr = 0.0
        // o campo de visão do sensor vale para o lado maior da tela (em pé = altura, deitado = largura)
        val f = ArGeo.focalPixels(maxOf(size.height, size.width).toInt(), fov)
        val cx = size.width / 2.0; val cy = size.height / 2.0
        val faixa = ArGeo.faixaAdiante(r, acc, s, alcance = 150.0, passo = 2.5)
        fun pr(p: ArGeo.Enu) = ArGeo.projetar(p, mat, corr, f, cx, cy, rotacaoTela = rotacao)

        // tapete da faixa (só a parte contínua visível à frente)
        val esq = faixa.esquerda.map { pr(it) }; val dir = faixa.direita.map { pr(it) }
        var ini = 0
        while (ini < esq.size && (esq[ini] == null || dir[ini] == null)) ini++
        var fim = ini
        while (fim < esq.size && esq[fim] != null && dir[fim] != null) fim++
        if (fim - ini >= 2) {
            val tapete = Path()
            tapete.moveTo(esq[ini]!!.x, esq[ini]!!.y)
            for (i in ini + 1 until fim) tapete.lineTo(esq[i]!!.x, esq[i]!!.y)
            for (i in fim - 1 downTo ini) tapete.lineTo(dir[i]!!.x, dir[i]!!.y)
            tapete.close()
            val topo = minOf(esq[fim - 1]!!.y, dir[fim - 1]!!.y)
            drawPath(tapete, Brush.verticalGradient(listOf(CIANO.copy(alpha = .08f), CIANO.copy(alpha = .42f)), startY = topo, endY = size.height))
            val borda = Path(); borda.moveTo(esq[ini]!!.x, esq[ini]!!.y); for (i in ini + 1 until fim) borda.lineTo(esq[i]!!.x, esq[i]!!.y)
            val borda2 = Path(); borda2.moveTo(dir[ini]!!.x, dir[ini]!!.y); for (i in ini + 1 until fim) borda2.lineTo(dir[i]!!.x, dir[i]!!.y)
            drawPath(borda, CIANO.copy(alpha = .8f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(borda2, CIANO.copy(alpha = .8f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // setas (divisas) andando sobre a faixa, a cada 10 m
            val fase = (agora % 1200L) / 1200.0
            var d = 6.0 - fase * 10.0
            while (d < (fim - 1) * 2.5) {
                val i = d / 2.5
                val base = interp(faixa.centro, i); val ponta = interp(faixa.centro, i + 0.9)
                val e = interp(faixa.esquerda, i); val di = interp(faixa.direita, i)
                if (base != null && ponta != null && e != null && di != null && i >= ini) {
                    val l = ArGeo.Enu(base.e + (e.e - base.e) * .7, base.n + (e.n - base.n) * .7, base.u)
                    val rr = ArGeo.Enu(base.e + (di.e - base.e) * .7, base.n + (di.n - base.n) * .7, base.u)
                    val a = pr(l); val b = pr(ponta); val c = pr(rr)
                    if (a != null && b != null && c != null) {
                        val seta = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y) }
                        drawPath(seta, Color.White.copy(alpha = .9f), style = Stroke((5.dp.toPx() * (20.0 / b.frente).coerceIn(.35, 2.2)).toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                d += 10.0
            }
            // centro da pista a ~15 m, para a câmera saber onde é "na frente"
            pr(faixa.centro[minOf(6, faixa.centro.size - 1)])?.let { VisaoEstrada.centroPista = (it.x / size.width).coerceIn(.15f, .85f) }
        }

        // marcador da manobra, flutuando sobre o ponto onde vira
        val p = NavegacaoGps.progresso.value
        val m = p?.proxima
        if (m != null && p.ateManobra in 8.0..148.0) {
            val alto = interp(faixa.centro, p.ateManobra / 2.5)?.let { ArGeo.Enu(it.e, it.n, it.u + 3.2) }
            alto?.let { pr(it) }?.let { t -> marcador(Offset(t.x, t.y), (34.dp.toPx() * (25.0 / t.frente).coerceIn(.6, 1.8)).toFloat(), Navegacao.seta(m.tipo), Navegacao.textoDistancia(p.ateManobra)) }
        }
        VisaoEstrada.velocidadeKmh = NavegacaoGps.velocidadeKmh.value
    }
}

private fun DrawScope.marcador(c: Offset, raio: Float, seta: Seta, texto: String) {
    drawCircle(Color(0xEE02121C), raio, c)
    drawCircle(CIANO, raio, c, style = Stroke(raio * .12f))
    val curva = Navegacao.curva(seta).toFloat()
    val w = raio * .9f
    val fimX = c.x + curva * w * .8f; val fimY = c.y - w * (if (abs(curva) > .1f) .25f else .7f)
    val corpo = Path().apply { moveTo(c.x, c.y + w * .7f); lineTo(c.x, c.y); quadraticTo(c.x, fimY, fimX, fimY) }
    drawPath(corpo, Color.White, style = Stroke(raio * .16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(Color.White, raio * .14f, Offset(fimX, fimY))
    drawContext.canvas.nativeCanvas.drawText(texto, c.x, c.y + raio + raio * .55f, android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE; textSize = raio * .5f; textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true
        setShadowLayer(6f, 0f, 0f, android.graphics.Color.BLACK)
    })
}

/** Caixas em volta do que a câmera reconheceu (pessoas, animais, veículos, semáforos, PARE). */
@Composable
private fun CaixasDetectadas(modifier: Modifier) {
    val vistos = VisaoEstrada.vistos.value
    val (iw, ih) = VisaoEstrada.tamanho.value
    Canvas(modifier) {
        if (iw <= 0 || ih <= 0) return@Canvas
        val esc = maxOf(size.width / iw, size.height / ih)
        val ox = (size.width - iw * esc) / 2; val oy = (size.height - ih * esc) / 2
        val tinta = android.graphics.Paint().apply { textSize = 13.dp.toPx(); isFakeBoldText = true; color = android.graphics.Color.WHITE }
        for (v in vistos) {
            val l = ox + v.caixa.esq * iw * esc; val t = oy + v.caixa.topo * ih * esc
            val r = ox + v.caixa.dir * iw * esc; val b = oy + v.caixa.base * ih * esc
            val cor = when (v.nivel) { Alertas.Nivel.PERIGO -> VERMELHO; Alertas.Nivel.ATENCAO -> AMBAR; else -> CIANO }
            val grossura = if (v.nivel == null) 2.dp.toPx() else 4.dp.toPx()
            drawRect(cor, Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t), style = Stroke(grossura))
            val rotulo = v.nome + (if (v.extra.isNotBlank()) " · ${v.extra}" else "")
            drawRect(cor.copy(alpha = .85f), Offset(l, t - 18.dp.toPx()), androidx.compose.ui.geometry.Size(tinta.measureText(rotulo) + 10.dp.toPx(), 18.dp.toPx()))
            tinta.color = android.graphics.Color.BLACK
            drawContext.canvas.nativeCanvas.drawText(rotulo, l + 5.dp.toPx(), t - 5.dp.toPx(), tinta)
        }
    }
}
