package br.com.jarvis.assistant.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Matemática da realidade aumentada do GPS, sem Android (testável no computador).
 *
 * Mundo local: metros em Leste (e), Norte (n) e Cima (u), com o carro na origem.
 * A rotação do aparelho vem do sensor de rotação do Android (matriz 3x3, linha a linha,
 * que leva coordenadas do aparelho para o mundo). A câmera de trás olha para -Z do aparelho.
 */
object ArGeo {
    private const val RAIO = 6_371_000.0

    data class Enu(val e: Double, val n: Double, val u: Double = 0.0)
    data class Tela(val x: Float, val y: Float, val frente: Double)

    /** Diferença em metros (Leste, Norte) de [de] até [para]. Precisa só para distâncias curtas. */
    fun enu(de: Ponto, para: Ponto, u: Double = 0.0): Enu {
        val lat0 = Math.toRadians(de.lat)
        return Enu(Math.toRadians(para.lon - de.lon) * cos(lat0) * RAIO, Math.toRadians(para.lat - de.lat) * RAIO, u)
    }

    /** Rumo (graus, 0 = norte, horário) de um vetor (e, n). */
    fun rumo(e: Double, n: Double): Double = (Math.toDegrees(atan2(e, n)) + 360) % 360

    /** Diferença de ângulos em graus no intervalo -180..180. */
    fun dif(a: Double, b: Double): Double { var d = (a - b) % 360; if (d > 180) d -= 360; if (d < -180) d += 360; return d }

    /** Para onde a câmera de trás aponta (graus), pela matriz de rotação do aparelho. */
    fun rumoDaCamera(r: FloatArray): Double = rumo(-r[2].toDouble(), -r[5].toDouble())

    /**
     * Projeta um ponto do mundo na tela. [correcao] = quanto o rumo real difere do rumo do sensor
     * (bússola atrapalhada pelo carro), estimado pelo GPS/rota. [f] = distância focal em pixels.
     */
    fun projetar(p: Enu, r: FloatArray, correcao: Double, f: Double, cx: Double, cy: Double, minFrente: Double = 1.5, rotacaoTela: Int = 0): Tela? {
        val d = Math.toRadians(correcao)
        val e = p.e * cos(d) - p.n * sin(d)
        val n = p.e * sin(d) + p.n * cos(d)
        // aparelho = Rᵀ · mundo
        val x = r[0] * e + r[3] * n + r[6] * p.u
        val y = r[1] * e + r[4] * n + r[7] * p.u
        val z = r[2] * e + r[5] * n + r[8] * p.u
        val frente = -z
        if (frente < minFrente) return null
        // Tela girada (celular deitado): troca os eixos do aparelho pelos da tela (mesma regra do
        // SensorManager.remapCoordinateSystem para Surface.ROTATION_90/180/270).
        val (sx, sy) = when (rotacaoTela) { 1 -> y to -x; 2 -> -x to -y; 3 -> -y to x; else -> x to y }
        return Tela((cx + f * sx / frente).toFloat(), (cy - f * sy / frente).toFloat(), frente)
    }

    /** Distância focal em pixels para a altura da tela, a partir do campo de visão vertical da câmera. */
    fun focalPixels(alturaTela: Int, fovVerticalGraus: Double): Double = (alturaTela / 2.0) / tan(Math.toRadians(fovVerticalGraus) / 2)

    /** Campo de visão (graus) do lado maior do sensor: retrato com a câmera de trás → altura da tela. */
    fun fovDoSensor(ladoMaiorMm: Double, focalMm: Double): Double = Math.toDegrees(2 * atan(ladoMaiorMm / (2 * focalMm)))

    // ---------------- caminho sobre a rota ----------------

    /** Ponto e rumo da rota a [s] metros do início. */
    fun pontoNaRota(rota: Rota, acc: DoubleArray, s: Double): Pair<Ponto, Double> {
        val n = rota.pontos.size
        if (s <= 0) return rota.pontos[0] to Navegacao.rumo(rota.pontos[0], rota.pontos[1])
        var i = 0
        while (i < n - 2 && acc[i + 1] < s) i++
        val a = rota.pontos[i]; val b = rota.pontos[i + 1]
        val l = acc[i + 1] - acc[i]
        val t = if (l <= 0) 0.0 else ((s - acc[i]) / l).coerceIn(0.0, 1.0)
        val p = Ponto(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
        return p to Navegacao.rumo(a, b)
    }

    /** Rumo suavizado da rota em [s] (média de alguns metros para frente), bom para corrigir a bússola. */
    fun rumoSuave(rota: Rota, acc: DoubleArray, s: Double, adiante: Double = 25.0): Double {
        val (a, _) = pontoNaRota(rota, acc, s)
        val (b, rb) = pontoNaRota(rota, acc, (s + adiante).coerceAtMost(acc.last()))
        return if (Navegacao.distancia(a, b) < 3) rb else Navegacao.rumo(a, b)
    }

    data class Faixa(val centro: List<Enu>, val esquerda: List<Enu>, val direita: List<Enu>, val distancias: List<Double>)

    /**
     * Faixa a percorrer, de [s] até [s] + [alcance], em metros relativos ao carro (que está em [s]).
     * [deslocamento] empurra para a direita do sentido (mão brasileira); [largura] = largura do tapete.
     * [alturaCamera] = altura do celular acima do asfalto.
     */
    fun faixaAdiante(rota: Rota, acc: DoubleArray, s: Double, alcance: Double = 140.0, passo: Double = 2.5,
                     deslocamento: Double = 1.6, largura: Double = 2.4, alturaCamera: Double = 1.25): Faixa {
        val (origem, rumoOrigem) = pontoNaRota(rota, acc, s)
        val desl0 = lado(rumoOrigem, deslocamento)
        val c = mutableListOf<Enu>(); val esq = mutableListOf<Enu>(); val dir = mutableListOf<Enu>(); val ds = mutableListOf<Double>()
        var d = 0.0
        val fim = (acc.last() - s).coerceAtMost(alcance)
        while (d <= fim + 0.01) {
            val (p, r) = pontoNaRota(rota, acc, s + d)
            val base = enu(origem, p)
            val off = lado(r, deslocamento)
            val e = base.e + off.first - desl0.first
            val n = base.n + off.second - desl0.second
            val m = lado(r, largura / 2)
            c += Enu(e, n, -alturaCamera)
            esq += Enu(e - m.first, n - m.second, -alturaCamera)
            dir += Enu(e + m.first, n + m.second, -alturaCamera)
            ds += d
            d += passo
        }
        return Faixa(c, esq, dir, ds)
    }

    /** Vetor (e, n) para a direita de quem segue o rumo [r], com tamanho [m]. */
    fun lado(r: Double, m: Double): Pair<Double, Double> { val a = Math.toRadians(r); return m * cos(a) to -m * sin(a) }

    /** Correção da bússola: aproxima aos poucos a diferença entre o rumo real e o do sensor. */
    fun corrigir(atual: Double?, rumoReal: Double, rumoSensor: Double, peso: Double = 0.12): Double {
        val alvo = dif(rumoReal, rumoSensor)
        if (atual == null) return alvo
        return atual + peso * dif(alvo, atual)
    }

    // ---------------- traçado estável (sem tremer com o carro) ----------------

    /**
     * Monta a orientação da câmera a partir de só duas coisas lentas e estáveis:
     * [cima] = para onde é "cima" no aparelho (média de ~1 s do sensor; tira a trepidação)
     * e [rumo] = para onde a câmera aponta no mundo (graus, vindo da rota e suavizado).
     * Devolve a matriz no mesmo formato do sensor do Android (aparelho → mundo, linha a linha).
     * null se o celular estiver deitado demais (câmera olhando para o chão ou para o céu).
     */
    fun matrizEstavel(cima: DoubleArray, rumo: Double): FloatArray? {
        val nu = kotlin.math.sqrt(cima[0] * cima[0] + cima[1] * cima[1] + cima[2] * cima[2])
        if (nu < 1e-6) return null
        val u = doubleArrayOf(cima[0] / nu, cima[1] / nu, cima[2] / nu)
        // frente da câmera (-Z do aparelho) sem a parte vertical
        val fu = -u[2]
        var f = doubleArrayOf(0.0 - fu * u[0], 0.0 - fu * u[1], -1.0 - fu * u[2])
        val nf = kotlin.math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2])
        if (nf < 0.15) return null
        f = doubleArrayOf(f[0] / nf, f[1] / nf, f[2] / nf)
        // direita = frente × cima
        val d = doubleArrayOf(f[1] * u[2] - f[2] * u[1], f[2] * u[0] - f[0] * u[2], f[0] * u[1] - f[1] * u[0])
        val h = Math.toRadians(rumo); val sh = sin(h); val ch = cos(h)
        val leste = DoubleArray(3) { sh * f[it] + ch * d[it] }
        val norte = DoubleArray(3) { ch * f[it] - sh * d[it] }
        return floatArrayOf(leste[0].toFloat(), leste[1].toFloat(), leste[2].toFloat(),
            norte[0].toFloat(), norte[1].toFloat(), norte[2].toFloat(),
            u[0].toFloat(), u[1].toFloat(), u[2].toFloat())
    }

    /** Fator de suavização para um passo de [dtMs] com constante de tempo [tauMs] (0..1). */
    fun alfa(dtMs: Double, tauMs: Double): Double = (1 - kotlin.math.exp(-dtMs.coerceIn(0.0, 500.0) / tauMs)).coerceIn(0.0, 1.0)

    /** Aproxima o ângulo [atual] de [alvo] (graus) pelo fator [a], pelo caminho mais curto. */
    fun suavizarAngulo(atual: Double, alvo: Double, a: Double): Double = (atual + a * dif(alvo, atual) + 360) % 360

    fun graus(rad: Double) = rad * 180 / PI
    fun perto(a: Double, b: Double, tol: Double) = abs(a - b) <= tol
}
