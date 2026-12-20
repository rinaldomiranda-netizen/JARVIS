package br.com.jarvis.assistant.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * "Impressão" simples da voz, calculada no próprio celular (nada sai do aparelho):
 * - tom da voz (frequência fundamental) → voz masculina, feminina ou incerta;
 * - timbre (MFCC: média e variação) → comparar com as vozes cadastradas da casa.
 *
 * É um reconhecimento de conveniência, para tratar cada pessoa do jeito certo e liberar ou não funções.
 * Não é biometria de segurança: uma gravação ou uma voz muito parecida pode enganar.
 */
object VozDigital {
    const val TAXA = 16_000
    private const val QUADRO = 400        // 25 ms
    private const val PASSO = 160         // 10 ms
    private const val FILTROS = 26
    const val COEFS = 12                  // c1..c12

    enum class Genero { MASCULINA, FEMININA, INCERTA }

    /** Características de uma fala. [tom] = mediana do tom em Hz (0 = sem voz). */
    data class Amostra(val media: DoubleArray, val desvio: DoubleArray, val tom: Double, val quadrosComVoz: Int) {
        val valida get() = quadrosComVoz >= 40   // ~0,4 s de voz
    }

    /** Perfil de uma pessoa (média das amostras do cadastro) e o quanto as falas dela se parecem entre si. */
    data class Perfil(val vetor: DoubleArray, val tom: Double, val limiar: Double)

    fun genero(tom: Double): Genero = when {
        tom <= 0 -> Genero.INCERTA
        tom < 158 -> Genero.MASCULINA
        tom > 172 -> Genero.FEMININA
        else -> Genero.INCERTA
    }

    // ------------------------------------------------------------------ análise
    fun analisar(pcm: ShortArray, n: Int = pcm.size): Amostra {
        val janela = DoubleArray(QUADRO) { 0.54 - 0.46 * cos(2 * PI * it / (QUADRO - 1)) }
        val banco = bancoMel()
        val energias = ArrayList<Double>()
        var i = 0
        while (i + QUADRO <= n) {
            var e = 0.0
            for (k in 0 until QUADRO) { val v = pcm[i + k] / 32768.0; e += v * v }
            energias.add(e / QUADRO)
            i += PASSO
        }
        if (energias.isEmpty()) return Amostra(DoubleArray(COEFS), DoubleArray(COEFS), 0.0, 0)
        val ordenadas = energias.sorted()
        val ruido = ordenadas[ordenadas.size / 10]
        val mediana = ordenadas[ordenadas.size / 2]
        val corte = max(min(ruido * 6, mediana * 0.5), 2e-6)
        val mfccs = ArrayList<DoubleArray>()
        val tons = ArrayList<Double>()
        val quadro = DoubleArray(QUADRO)
        for ((idx, e) in energias.withIndex()) {
            if (e < corte) continue
            val ini = idx * PASSO
            for (k in 0 until QUADRO) quadro[k] = pcm[ini + k] / 32768.0
            val t = tomDoQuadro(quadro)
            if (t <= 0) continue          // só quadros com voz (sons sonoros)
            tons.add(t)
            val pre = DoubleArray(QUADRO) { k -> (quadro[k] - if (k > 0) 0.97 * quadro[k - 1] else 0.0) * janela[k] }
            mfccs.add(mfcc(pre, banco))
        }
        if (mfccs.isEmpty()) return Amostra(DoubleArray(COEFS), DoubleArray(COEFS), 0.0, 0)
        val media = DoubleArray(COEFS) { c -> mfccs.sumOf { it[c] } / mfccs.size }
        val desvio = DoubleArray(COEFS) { c -> sqrt(mfccs.sumOf { (it[c] - media[c]).let { d -> d * d } } / mfccs.size) }
        return Amostra(media, desvio, tons.sorted()[tons.size / 2], mfccs.size)
    }

    /** Tom do quadro por autocorrelação normalizada (70–400 Hz). 0 = sem voz clara. */
    fun tomDoQuadro(x: DoubleArray): Double {
        val minLag = TAXA / 400
        val maxLag = TAXA / 70
        var energia = 0.0
        for (v in x) energia += v * v
        if (energia <= 1e-9) return 0.0
        var melhor = 0.0
        var lagMelhor = 0
        for (lag in minLag..min(maxLag, x.size - 1)) {
            var s = 0.0; var e1 = 0.0; var e2 = 0.0
            for (k in 0 until x.size - lag) { s += x[k] * x[k + lag]; e1 += x[k] * x[k]; e2 += x[k + lag] * x[k + lag] }
            val r = s / sqrt(e1 * e2 + 1e-12)
            if (r > melhor) { melhor = r; lagMelhor = lag }
        }
        if (melhor < 0.45 || lagMelhor == 0) return 0.0
        // Evita pegar o dobro do período (subharmônico): prefere o menor atraso quase tão bom.
        for (div in intArrayOf(3, 2)) {
            val cand = lagMelhor / div
            if (cand < minLag) continue
            var s = 0.0; var e1 = 0.0; var e2 = 0.0
            for (k in 0 until x.size - cand) { s += x[k] * x[k + cand]; e1 += x[k] * x[k]; e2 += x[k + cand] * x[k + cand] }
            if (s / sqrt(e1 * e2 + 1e-12) > melhor * 0.9) return TAXA.toDouble() / cand
        }
        return TAXA.toDouble() / lagMelhor
    }

    private fun bancoMel(): Array<DoubleArray> {
        val nfft = 512
        fun mel(f: Double) = 2595 * log10(1 + f / 700)
        fun hz(m: Double) = 700 * (Math.pow(10.0, m / 2595) - 1)
        val pontos = DoubleArray(FILTROS + 2) { hz(mel(60.0) + (mel(7600.0) - mel(60.0)) * it / (FILTROS + 1)) }
        val bins = pontos.map { (it * nfft / TAXA).toInt() }
        return Array(FILTROS) { f ->
            DoubleArray(nfft / 2 + 1) { b ->
                val a = bins[f]; val c = bins[f + 1]; val d = bins[f + 2]
                when {
                    b in a until c && c > a -> (b - a).toDouble() / (c - a)
                    b in c..d && d > c -> (d - b).toDouble() / (d - c)
                    else -> 0.0
                }
            }
        }
    }

    private fun mfcc(x: DoubleArray, banco: Array<DoubleArray>): DoubleArray {
        val nfft = 512
        val re = DoubleArray(nfft); val im = DoubleArray(nfft)
        for (k in x.indices) re[k] = x[k]
        fft(re, im)
        val pot = DoubleArray(nfft / 2 + 1) { (re[it] * re[it] + im[it] * im[it]) / nfft }
        val logs = DoubleArray(FILTROS) { f -> ln(max(banco[f].indices.sumOf { b -> banco[f][b] * pot[b] }, 1e-10)) }
        return DoubleArray(COEFS) { c ->
            val n = c + 1
            (0 until FILTROS).sumOf { m -> logs[m] * cos(PI * n * (m + 0.5) / FILTROS) }
        }
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { re[i] = re[j].also { re[j] = re[i] }; im[i] = im[j].also { im[j] = im[i] } }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            for (i in 0 until n step len) {
                for (k in 0 until len / 2) {
                    val wr = cos(ang * k); val wi = kotlin.math.sin(ang * k)
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * wr - im[i + k + len / 2] * wi
                    val vi = re[i + k + len / 2] * wi + im[i + k + len / 2] * wr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                }
            }
            len = len shl 1
        }
    }

    // ------------------------------------------------------------------ comparação
    /** Vetor que representa a fala: timbre (média e variação) + tom, em escalas parecidas. */
    fun vetor(a: Amostra): DoubleArray = DoubleArray(COEFS * 2 + 1) { i ->
        when {
            i < COEFS -> a.media[i]
            i < COEFS * 2 -> a.desvio[i - COEFS]
            else -> if (a.tom > 0) ln(a.tom) * 8 else 0.0
        }
    }

    /** Distância entre duas falas (quanto menor, mais parecidas). */
    fun distancia(v1: DoubleArray, v2: DoubleArray): Double {
        var s = 0.0
        for (i in v1.indices) {
            val peso = if (i < COEFS) 1.0 else if (i < COEFS * 2) 0.6 else 1.5
            val d = v1[i] - v2[i]
            s += peso * d * d
        }
        return sqrt(s)
    }

    /** Monta o perfil a partir das falas do cadastro (pede pelo menos 3 boas). */
    fun perfil(amostras: List<Amostra>): Perfil? {
        val boas = amostras.filter { it.valida }
        if (boas.size < 3) return null
        val vs = boas.map(::vetor)
        val media = DoubleArray(vs[0].size) { i -> vs.sumOf { it[i] } / vs.size }
        // Distância de cada fala para a média das OUTRAS (como seria uma fala nova da mesma pessoa).
        val dentro = vs.indices.map { k ->
            val outras = vs.filterIndexed { i, _ -> i != k }
            val m = DoubleArray(media.size) { i -> outras.sumOf { it[i] } / outras.size }
            distancia(vs[k], m)
        }
        val limiar = dentro.maxOrNull()!! * 1.35 + 2.0
        return Perfil(media, boas.map { it.tom }.sorted()[boas.size / 2], limiar)
    }

    /** Quem falou: o índice do perfil mais parecido que ficou dentro do limiar dele, ou null. */
    fun identificar(a: Amostra, perfis: List<Perfil>): Int? {
        if (!a.valida) return null
        val v = vetor(a)
        var melhor: Int? = null
        var melhorRazao = Double.MAX_VALUE
        perfis.forEachIndexed { i, p ->
            val razao = distancia(v, p.vetor) / p.limiar
            if (razao < 1.0 && razao < melhorRazao) { melhorRazao = razao; melhor = i }
        }
        return melhor
    }

    // ------------------------------------------------------------------ guardar
    fun guardar(p: Perfil): String = (p.vetor.toList() + p.tom + p.limiar).joinToString(",") { "%.5f".format(java.util.Locale.US, it) }

    fun ler(texto: String): Perfil? = runCatching {
        val n = texto.split(',').map { it.trim().toDouble() }
        if (n.size != COEFS * 2 + 3) null else Perfil(n.subList(0, COEFS * 2 + 1).toDoubleArray(), n[COEFS * 2 + 1], n[COEFS * 2 + 2])
    }.getOrNull()

    /** Só para testes: gera uma "voz" sintética (pulsos glotais filtrados) com tom e timbre dados. */
    fun vozSintetica(tom: Double, formantes: List<Double>, segundos: Double, semente: Int = 1): ShortArray {
        val n = (TAXA * segundos).toInt()
        val rnd = java.util.Random(semente.toLong())
        val out = DoubleArray(n)
        var fase = 0.0
        for (i in 0 until n) {
            val f0 = tom * (1 + 0.03 * kotlin.math.sin(2 * PI * 3 * i / TAXA))
            fase += f0 / TAXA
            val pulso = if (fase >= 1) { fase -= 1; 1.0 } else 0.0
            out[i] = pulso + rnd.nextGaussian() * 0.002
        }
        var sinal = out
        for (f in formantes) {   // ressonador de 2ª ordem por formante
            val r = exp(-PI * 90.0 / TAXA)
            val th = 2 * PI * f / TAXA
            val a1 = -2 * r * cos(th); val a2 = r * r
            val y = DoubleArray(n)
            for (i in 0 until n) y[i] = sinal[i] - a1 * (if (i > 0) y[i - 1] else 0.0) - a2 * (if (i > 1) y[i - 2] else 0.0)
            sinal = y
        }
        val pico = sinal.maxOf { abs(it) }.coerceAtLeast(1e-9)
        return ShortArray(n) { (sinal[it] / pico * 12000).toInt().toShort() }
    }
}
