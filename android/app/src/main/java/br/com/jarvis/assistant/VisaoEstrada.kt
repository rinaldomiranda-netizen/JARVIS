package br.com.jarvis.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.Rect
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.Alertas
import com.google.android.gms.tasks.Tasks
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * Os "olhos" do GPS: lê a imagem da câmera e procura pessoas, animais, ciclistas, veículos,
 * semáforos, placas de PARE e placas de velocidade. Tudo roda no próprio celular, sem internet.
 *
 * É uma ajuda: não enxerga tudo, erra no escuro e na chuva, e não substitui a atenção de quem dirige.
 */
object VisaoEstrada {
    private const val TAG = "JARVIS-Visao"
    const val MODELO = "visao/efficientdet_lite2.tflite"

    data class Visto(val caixa: Alertas.Caixa, val tipo: Alertas.Tipo, val nome: String, val nivel: Alertas.Nivel?, val extra: String = "")

    val vistos = mutableStateOf<List<Visto>>(emptyList())
    val limite = mutableStateOf<Int?>(null)
    val semaforo = mutableStateOf<String?>(null)
    val aviso = mutableStateOf<Pair<Alertas.Nivel, String>?>(null)
    val estado = mutableStateOf("")
    /** Tamanho da imagem analisada já em pé (para desenhar as caixas na tela). */
    val tamanho = mutableStateOf(640 to 480)

    /** Onde fica o meio da pista na imagem (0..1), vindo da faixa desenhada pelo GPS. */
    @Volatile var centroPista = 0.5f
    @Volatile var velocidadeKmh = 0

    private var detector: ObjectDetector? = null
    private var falhou = false
    private val textos by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private var ultimoTexto = 0L
    private var ultimoQuadro = 0L
    private val anterior = mutableMapOf<Alertas.Tipo, Pair<Float, Long>>()
    private val silencio = Alertas.Silenciador(8000)
    private val confirmaLimite = Alertas.Confirmador(2, 5000)
    private var limiteVistoEm = 0L
    private var tom: ToneGenerator? = null

    private fun abrir(c: Context): ObjectDetector? {
        detector?.let { return it }
        if (falhou) return null
        return runCatching {
            val base = BaseOptions.builder().setModelAssetPath(MODELO).build()
            val op = ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.IMAGE)
                .setMaxResults(20)
                // limite baixo aqui; cada tipo tem o seu limite e a confirmação em quadros seguidos (abaixo)
                .setScoreThreshold(0.25f)
                .build()
            ObjectDetector.createFromOptions(c, op)
        }.onFailure { falhou = true; estado.value = "Reconhecimento indisponível: ${it.message}"; Log.w(TAG, "detector", it) }
            .getOrNull()?.also { detector = it; estado.value = "" }
    }

    /** Carrega o modelo de reconhecimento (usado também pelos testes automáticos). */
    fun prepararDetector(c: Context): Boolean = abrir(c) != null

    /** Reconhece objetos numa imagem pronta (testes automáticos). */
    fun reconhecer(c: Context, bmp: Bitmap): List<String> =
        abrir(c)?.detect(BitmapImageBuilder(bmp).build())?.detections()?.mapNotNull { it.categories().firstOrNull()?.categoryName() } ?: emptyList()

    fun fechar() {
        runCatching { detector?.close() }; detector = null; falhou = false
        runCatching { tom?.release() }; tom = null
        vistos.value = emptyList(); aviso.value = null; semaforo.value = null
    }

    /** Chamado pela câmera a cada quadro (em segundo plano). */
    fun analisar(c: Context, img: ImageProxy) {
        try {
            val agora = SystemClock.elapsedRealtime()
            if (agora - ultimoQuadro < 180) return // até ~5 por segundo, para não esquentar o celular
            ultimoQuadro = agora
            val bruto = img.toBitmap()
            val rot = img.imageInfo.rotationDegrees
            val bmp = if (rot == 0) bruto else Bitmap.createBitmap(bruto, 0, 0, bruto.width, bruto.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
            tamanho.value = bmp.width to bmp.height
            detectar(c, bmp, agora)
            if (agora - ultimoTexto > 1100) { ultimoTexto = agora; lerPlacas(c, bmp, agora) }
            if (limite.value != null && agora - limiteVistoEm > 10 * 60_000) limite.value = null
        } catch (e: Throwable) {
            Log.w(TAG, "quadro", e)
        } finally {
            img.close()
        }
    }

    /** Uma detecção já em frações da imagem inteira (0..1). */
    private data class Achado(val rotulo: String, val score: Float, val l: Float, val t: Float, val r: Float, val b: Float)

    /** Quantas vezes cada objeto apareceu nos últimos quadros (para confirmar os de nota baixa). */
    private val historico = ArrayDeque<List<Achado>>()

    /**
     * Procura em duas passadas: a imagem inteira (o que está perto) e um recorte ampliado no meio da pista,
     * perto do horizonte (o que está longe fica pequeno demais na imagem inteira). À noite, clareia a imagem antes.
     */
    private fun procurar(det: ObjectDetector, bmp0: Bitmap): List<Achado> {
        val bmp = clarearSeEscuro(bmp0)
        val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
        val achados = mutableListOf<Achado>()
        for (d in det.detect(BitmapImageBuilder(bmp).build()).detections()) {
            val cat = d.categories().firstOrNull() ?: continue; val b = d.boundingBox()
            achados += Achado(cat.categoryName(), cat.score(), b.left / w, b.top / h, b.right / w, b.bottom / h)
        }
        // recorte: metade da largura e metade da altura, centrado na pista um pouco acima do meio (onde ficam os carros longe)
        val cw = (bmp.width * 0.5f).toInt(); val ch = (bmp.height * 0.5f).toInt()
        val x0 = ((centroPista * bmp.width) - cw / 2f).toInt().coerceIn(0, bmp.width - cw)
        val y0 = ((bmp.height * 0.42f) - ch / 2f).toInt().coerceIn(0, bmp.height - ch)
        runCatching {
            val recorte = Bitmap.createBitmap(bmp, x0, y0, cw, ch)
            for (d in det.detect(BitmapImageBuilder(recorte).build()).detections()) {
                val cat = d.categories().firstOrNull() ?: continue; val b = d.boundingBox()
                // objetos grandes no recorte já aparecem na imagem inteira; aqui interessam os pequenos (longe)
                achados += Achado(cat.categoryName(), cat.score(), (x0 + b.left) / w, (y0 + b.top) / h, (x0 + b.right) / w, (y0 + b.bottom) / h)
            }
        }
        return juntar(achados.map { it.copy(l = it.l.coerceIn(0f, 1f), t = it.t.coerceIn(0f, 1f), r = it.r.coerceIn(0f, 1f), b = it.b.coerceIn(0f, 1f)) })
    }

    /** Junta caixas repetidas (mesmo objeto visto nas duas passadas): fica a de nota maior. */
    private fun juntar(l: List<Achado>): List<Achado> {
        val fica = mutableListOf<Achado>()
        for (a in l.sortedByDescending { it.score }) {
            if (fica.none { Alertas.tipo(it.rotulo) == Alertas.tipo(a.rotulo) && iou(it, a) > 0.4f }) fica += a
        }
        return fica
    }

    private fun iou(a: Achado, b: Achado): Float {
        val l = maxOf(a.l, b.l); val t = maxOf(a.t, b.t); val r = minOf(a.r, b.r); val bb = minOf(a.b, b.b)
        if (r <= l || bb <= t) return 0f
        val i = (r - l) * (bb - t)
        return i / ((a.r - a.l) * (a.b - a.t) + (b.r - b.l) * (b.b - b.t) - i)
    }

    /** Nota mínima por tipo: pessoas e motos com nota mais baixa (são os mais perigosos de perder). */
    private fun notaMinima(t: Alertas.Tipo): Float = when (t) {
        Alertas.Tipo.PESSOA, Alertas.Tipo.CICLISTA, Alertas.Tipo.MOTO -> 0.30f
        Alertas.Tipo.VEICULO -> 0.32f
        Alertas.Tipo.ANIMAL -> 0.38f
        else -> 0.42f
    }

    /**
     * Confirmação: nota boa passa direto; nota baixa só passa se o mesmo tipo apareceu perto dali
     * em pelo menos 1 dos 2 quadros anteriores (tira os "fantasmas" de um quadro só).
     */
    private fun confirmados(atuais: List<Achado>): List<Achado> {
        val ok = atuais.filter { a ->
            val t = Alertas.tipo(a.rotulo)
            if (t == Alertas.Tipo.OUTRO || a.score < notaMinima(t)) return@filter false
            if (a.score >= 0.5f) return@filter true
            historico.any { q -> q.any { Alertas.tipo(it.rotulo) == t && (iou(it, a) > 0.2f || perto(it, a)) } }
        }
        historico.addLast(atuais); while (historico.size > 2) historico.removeFirst()
        return ok
    }

    private fun perto(a: Achado, b: Achado): Boolean =
        kotlin.math.abs((a.l + a.r) / 2 - (b.l + b.r) / 2) < 0.06f && kotlin.math.abs((a.t + a.b) / 2 - (b.t + b.b) / 2) < 0.06f

    /** Brilho médio (0..255) de uma amostra da imagem. */
    private fun brilho(bmp: Bitmap): Int {
        var soma = 0L; var n = 0
        val px = maxOf(1, bmp.width / 32); val py = maxOf(1, bmp.height / 24)
        var y = 0
        while (y < bmp.height) { var x = 0; while (x < bmp.width) { val p = bmp.getPixel(x, y); soma += (Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)) / 10; n++; x += px }; y += py }
        return if (n == 0) 128 else (soma / n).toInt()
    }

    /** À noite (imagem escura), clareia e aumenta o contraste para o reconhecimento enxergar melhor. */
    private fun clarearSeEscuro(bmp: Bitmap): Bitmap {
        val b = brilho(bmp)
        noite = b < 70
        if (!noite) return bmp
        val ganho = (110f / maxOf(b, 15)).coerceIn(1.3f, 3.0f)
        val saida = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix(floatArrayOf(ganho, 0f, 0f, 0f, 8f, 0f, ganho, 0f, 0f, 8f, 0f, 0f, ganho, 0f, 8f, 0f, 0f, 0f, 1f, 0f))
        Canvas(saida).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
        return saida
    }

    /** true quando a última imagem estava escura (o reconhecimento fica menos confiável). */
    @Volatile var noite = false; private set

    private fun detectar(c: Context, bmp: Bitmap, agora: Long) {
        val det = abrir(c) ?: return
        val achados = confirmados(procurar(det, bmp))
        val lista = mutableListOf<Visto>()
        var pior: Alertas.Alerta? = null
        var corSemaforo: String? = null
        for (a in achados) {
            val cx = Alertas.Caixa(a.rotulo, a.score, a.l, a.t, a.r, a.b)
            val tipo = Alertas.tipo(cx.rotulo)
            if (tipo == Alertas.Tipo.OUTRO) continue
            val b = android.graphics.RectF(a.l * bmp.width, a.t * bmp.height, a.r * bmp.width, a.b * bmp.height)
            val prev = anterior[tipo]
            val crescendo = prev != null && agora - prev.second < 1200 && cx.altura > prev.first * 1.12f
            val alerta = Alertas.avaliar(cx, velocidadeKmh, crescendo, centroPista)
            var extra = ""
            if (tipo == Alertas.Tipo.SEMAFORO) {
                extra = corDoSemaforo(bmp, b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()) ?: ""
                if (extra.isNotEmpty() && cx.altura > 0.04f) corSemaforo = extra
            }
            lista += Visto(cx, tipo, Alertas.nome(tipo, cx.rotulo), alerta?.nivel, extra)
            if (alerta != null && (pior == null || alerta.nivel.ordinal > pior.nivel.ordinal)) pior = alerta
        }
        // guarda o maior de cada tipo, para saber se está chegando perto
        anterior.clear()
        lista.groupBy { it.tipo }.forEach { (t, v) -> anterior[t] = (v.maxOf { it.caixa.altura }) to agora }
        vistos.value = lista
        aviso.value = pior?.let { it.nivel to it.fala }

        pior?.let { a ->
            val intervalo = if (a.nivel == Alertas.Nivel.PERIGO) 4000L else 10000L
            if (silencio.pode(a.chave, agora, intervalo)) {
                if (a.nivel == Alertas.Nivel.PERIGO) bip()
                JarvisSpeaker.speak(c.applicationContext, a.fala, force = a.nivel == Alertas.Nivel.PERIGO)
            }
        }
        if (corSemaforo != null && corSemaforo != semaforo.value) {
            semaforo.value = corSemaforo
            if (silencio.pode("semaforo-$corSemaforo", agora, 15000) && velocidadeKmh > 5 && corSemaforo != "verde")
                JarvisSpeaker.speak(c.applicationContext, "Semáforo $corSemaforo.")
        } else if (corSemaforo == null && lista.none { it.tipo == Alertas.Tipo.SEMAFORO }) semaforo.value = null
    }

    /** Conta os pixels acesos vermelhos, amarelos e verdes dentro do semáforo. */
    private fun corDoSemaforo(bmp: Bitmap, l: Int, t: Int, r: Int, b: Int): String? {
        val x0 = l.coerceIn(0, bmp.width - 1); val x1 = r.coerceIn(x0 + 1, bmp.width)
        val y0 = t.coerceIn(0, bmp.height - 1); val y1 = b.coerceIn(y0 + 1, bmp.height)
        var vm = 0; var am = 0; var vd = 0
        val passo = maxOf(1, (x1 - x0) / 14)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = bmp.getPixel(x, y)
                val rr = Color.red(p); val gg = Color.green(p); val bb = Color.blue(p)
                if (rr > 190 && gg < 120 && bb < 120) vm++
                else if (rr > 190 && gg > 150 && bb < 110) am++
                else if (gg > 170 && rr < 150 && bb > 90) vd++
                x += passo
            }
            y += passo
        }
        return Alertas.corSemaforo(vm, am, vd)
    }

    /** Lê números de placas de velocidade (com anel vermelho em volta) e a palavra PARE. */
    private fun lerPlacas(c: Context, bmp: Bitmap, agora: Long) {
        val r = runCatching { Tasks.await(textos.process(InputImage.fromBitmap(bmp, 0)), 900, TimeUnit.MILLISECONDS) }.getOrNull() ?: return
        for (bloco in r.textBlocks) for (linha in bloco.lines) for (el in linha.elements) {
            val caixa = el.boundingBox ?: continue
            val txt = el.text
            if (txt.equals("PARE", ignoreCase = true) && fracaoVermelha(bmp, caixa, 1.4f) > 0.25f) {
                if (silencio.pode("pare-texto", agora, 15000)) JarvisSpeaker.speak(c.applicationContext, "Placa de PARE à frente.")
                continue
            }
            val n = Alertas.limiteNoTexto(txt) ?: continue
            if (fracaoVermelha(bmp, caixa, 2.0f, soAnel = true) < 0.12f) continue // placa de velocidade tem anel vermelho
            val ok = confirmaLimite.ver(n, agora) ?: continue
            limiteVistoEm = agora
            if (limite.value != ok) {
                limite.value = ok
                if (silencio.pode("limite-$ok", agora, 60_000)) JarvisSpeaker.speak(c.applicationContext, "Velocidade máxima $ok.")
            }
        }
        val lim = limite.value
        if (lim != null && velocidadeKmh > lim + 7 && silencio.pode("acima", agora, 30_000))
            JarvisSpeaker.speak(c.applicationContext, "Atenção, você está acima do limite de $lim.")
    }

    /** Parte dos pixels em volta (ou dentro) da caixa que são vermelhos. */
    private fun fracaoVermelha(bmp: Bitmap, caixa: Rect, aumento: Float, soAnel: Boolean = false): Float {
        val cx = caixa.exactCenterX(); val cy = caixa.exactCenterY()
        val meio = maxOf(caixa.width(), caixa.height()) * aumento / 2
        val x0 = (cx - meio).toInt().coerceIn(0, bmp.width - 1); val x1 = (cx + meio).toInt().coerceIn(x0 + 1, bmp.width)
        val y0 = (cy - meio).toInt().coerceIn(0, bmp.height - 1); val y1 = (cy + meio).toInt().coerceIn(y0 + 1, bmp.height)
        var vermelhos = 0; var total = 0
        val passo = maxOf(1, (x1 - x0) / 24)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                if (!soAnel || !caixa.contains(x, y)) {
                    val p = bmp.getPixel(x, y)
                    val rr = Color.red(p); val gg = Color.green(p); val bb = Color.blue(p)
                    total++
                    if (rr > 130 && rr > gg * 1.6 && rr > bb * 1.6) vermelhos++
                }
                x += passo
            }
            y += passo
        }
        return if (total == 0) 0f else vermelhos.toFloat() / total
    }

    private fun bip() {
        runCatching {
            val t = tom ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90).also { tom = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
        }
    }
}
