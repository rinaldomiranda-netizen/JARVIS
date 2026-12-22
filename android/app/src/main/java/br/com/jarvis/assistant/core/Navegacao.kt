package br.com.jarvis.assistant.core

import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Regras do GPS do JARVIS, sem nada de Android, para poderem ser testadas.
 * O caminho vem do OpenRouteService (gratuito, mapa do OpenStreetMap): rota de carro com as manobras em português.
 * Aqui ficam: leitura da resposta, onde o carro está na rota, quanto falta para a próxima manobra,
 * quando recalcular e o que falar.
 */
data class Ponto(val lat: Double, val lon: Double)

data class Manobra(
    val tipo: Int,          // tipo do OpenRouteService (0 esquerda, 1 direita… 10 chegada, 11 partida)
    val instrucao: String,  // texto em português que o serviço devolve
    val rua: String,
    val distancia: Double,  // metros deste trecho
    val duracao: Double,    // segundos deste trecho
    val inicio: Int,        // índice do ponto da rota onde a manobra acontece
    val saida: Int? = null  // número da saída na rotatória
)

data class Rota(val pontos: List<Ponto>, val manobras: List<Manobra>, val distancia: Double, val duracao: Double)

data class Lugar(val nome: String, val detalhe: String, val ponto: Ponto, val distanciaM: Double? = null)

enum class Seta { ESQUERDA, DIREITA, ESQUERDA_FORTE, DIREITA_FORTE, ESQUERDA_LEVE, DIREITA_LEVE, RETO, ROTATORIA, RETORNO, CHEGADA, PARTIDA }

data class Progresso(
    val distanciaDaRota: Double,     // metros entre o carro e a linha da rota
    val proxima: Manobra?,           // próxima manobra à frente
    val depois: Manobra?,            // a seguinte
    val ateManobra: Double,          // metros até a próxima manobra
    val restante: Double,            // metros até o destino
    val tempoRestante: Double,       // segundos até o destino (proporcional ao tempo do serviço)
    val chegou: Boolean,
    val foraDaRota: Boolean,
    val percorrido: Double = 0.0     // metros já andados na rota (onde o carro está na linha)
)

object Navegacao {
    const val RAIO_TERRA = 6_371_000.0
    const val FORA_DA_ROTA_M = 45.0
    const val CHEGADA_M = 30.0

    fun distancia(a: Ponto, b: Ponto): Double {
        val dLat = rad(b.lat - a.lat); val dLon = rad(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * RAIO_TERRA * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Rumo de a para b em graus (0 = norte, 90 = leste). */
    fun rumo(a: Ponto, b: Ponto): Double {
        val y = sin(rad(b.lon - a.lon)) * cos(rad(b.lat))
        val x = cos(rad(a.lat)) * sin(rad(b.lat)) - sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lon - a.lon))
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    private fun rad(g: Double) = g * PI / 180

    // ---------------- leitura das respostas do OpenRouteService ----------------

    /** Resposta de /v2/directions/driving-car/geojson. */
    fun lerRota(json: String): Rota {
        val f = JSONObject(json).getJSONArray("features").getJSONObject(0)
        val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
        val pontos = (0 until coords.length()).map { val c = coords.getJSONArray(it); Ponto(c.getDouble(1), c.getDouble(0)) }
        val props = f.getJSONObject("properties")
        val resumo = props.optJSONObject("summary")
        val manobras = mutableListOf<Manobra>()
        val segs = props.optJSONArray("segments")
        if (segs != null) for (s in 0 until segs.length()) {
            val steps = segs.getJSONObject(s).optJSONArray("steps") ?: continue
            for (i in 0 until steps.length()) {
                val st = steps.getJSONObject(i)
                val wp = st.optJSONArray("way_points")
                manobras += Manobra(
                    tipo = st.optInt("type", 6),
                    instrucao = st.optString("instruction"),
                    rua = st.optString("name").takeUnless { it == "-" } ?: "",
                    distancia = st.optDouble("distance", 0.0),
                    duracao = st.optDouble("duration", 0.0),
                    inicio = wp?.optInt(0, 0) ?: 0,
                    saida = if (st.has("exit_number")) st.optInt("exit_number") else null
                )
            }
        }
        require(pontos.size >= 2) { "rota sem pontos" }
        return Rota(pontos, manobras, resumo?.optDouble("distance", 0.0) ?: 0.0, resumo?.optDouble("duration", 0.0) ?: 0.0)
    }

    /** Resposta da busca de lugares (Photon ou Pelias): lista de lugares, mais perto primeiro quando há posição. */
    fun lerLugares(json: String, perto: Ponto? = null): List<Lugar> {
        val feats = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val lista = (0 until feats.length()).mapNotNull { i ->
            val f = feats.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: JSONObject()
            val ponto = Ponto(c.getDouble(1), c.getDouble(0))
            // Pelias (label, locality, region) ou Photon (city, district, state)
            val rua = listOf(p.optString("street"), p.optString("housenumber")).filter { it.isNotBlank() }.joinToString(", ")
            val nome = p.optString("name").ifBlank { p.optString("label") }.ifBlank { rua }.ifBlank { p.optString("city") }
            if (nome.isBlank()) return@mapNotNull null
            val partes = listOf(rua, p.optString("neighbourhood").ifBlank { p.optString("district") },
                p.optString("locality").ifBlank { p.optString("city") }, p.optString("region_a").ifBlank { p.optString("region").ifBlank { p.optString("state") } })
                .filter { it.isNotBlank() && !nome.contains(it, ignoreCase = true) }.distinct()
            Lugar(nome, partes.joinToString(" · "), ponto, perto?.let { distancia(it, ponto) })
        }
        // mesmo lugar repetido (nome igual a menos de 150 m) aparece uma vez só
        val unicos = mutableListOf<Lugar>()
        for (l in lista) if (unicos.none { it.nome.equals(l.nome, true) && distancia(it.ponto, l.ponto) < 150 }) unicos += l
        return unicos
    }

    // ---------------- onde estou na rota ----------------

    /** Posição ao longo da rota: índice do trecho mais perto e fração dentro dele. */
    data class NaRota(val trecho: Int, val fracao: Double, val distancia: Double, val percorrido: Double)

    fun acumulado(rota: Rota): DoubleArray {
        val acc = DoubleArray(rota.pontos.size)
        for (i in 1 until rota.pontos.size) acc[i] = acc[i - 1] + distancia(rota.pontos[i - 1], rota.pontos[i])
        return acc
    }

    fun naRota(rota: Rota, pos: Ponto, acc: DoubleArray = acumulado(rota), aPartirDe: Int = 0): NaRota {
        var melhor = NaRota(0, 0.0, Double.MAX_VALUE, 0.0)
        val cosLat = cos(rad(pos.lat))
        for (i in aPartirDe.coerceIn(0, rota.pontos.size - 2) until rota.pontos.size - 1) {
            val a = rota.pontos[i]; val b = rota.pontos[i + 1]
            // projeção plana local (metros), suficiente para trechos de rua
            val ax = rad(a.lon - pos.lon) * cosLat * RAIO_TERRA; val ay = rad(a.lat - pos.lat) * RAIO_TERRA
            val bx = rad(b.lon - pos.lon) * cosLat * RAIO_TERRA; val by = rad(b.lat - pos.lat) * RAIO_TERRA
            val dx = bx - ax; val dy = by - ay
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
            val px = ax + t * dx; val py = ay + t * dy
            val d = sqrt(px * px + py * py)
            if (d < melhor.distancia) melhor = NaRota(i, t, d, acc[i] + t * (acc[i + 1] - acc[i]))
        }
        return melhor
    }

    fun progresso(rota: Rota, pos: Ponto, acc: DoubleArray = acumulado(rota), aPartirDe: Int = 0): Progresso {
        val nr = naRota(rota, pos, acc, aPartirDe)
        val total = acc.last()
        val restante = (total - nr.percorrido).coerceAtLeast(0.0)
        // manobra à frente: a primeira cujo ponto está além do carro (a partida não conta)
        val frente = rota.manobras.filter { it.tipo != 11 && acc[it.inicio.coerceIn(0, acc.size - 1)] > nr.percorrido + 1 }
        val proxima = frente.firstOrNull()
        val ate = proxima?.let { acc[it.inicio.coerceIn(0, acc.size - 1)] - nr.percorrido } ?: restante
        val tempo = if (total > 0) rota.duracao * restante / total else 0.0
        return Progresso(
            distanciaDaRota = nr.distancia,
            proxima = proxima,
            depois = frente.getOrNull(1),
            ateManobra = ate.coerceAtLeast(0.0),
            restante = restante,
            tempoRestante = tempo,
            chegou = restante < CHEGADA_M || distancia(pos, rota.pontos.last()) < CHEGADA_M,
            foraDaRota = nr.distancia > FORA_DA_ROTA_M,
            percorrido = nr.percorrido
        )
    }

    // ---------------- seta e fala ----------------

    fun seta(tipo: Int): Seta = when (tipo) {
        0 -> Seta.ESQUERDA; 1 -> Seta.DIREITA; 2 -> Seta.ESQUERDA_FORTE; 3 -> Seta.DIREITA_FORTE
        4 -> Seta.ESQUERDA_LEVE; 5 -> Seta.DIREITA_LEVE; 7, 8 -> Seta.ROTATORIA; 9 -> Seta.RETORNO
        10 -> Seta.CHEGADA; 11 -> Seta.PARTIDA; 12 -> Seta.ESQUERDA_LEVE; 13 -> Seta.DIREITA_LEVE
        else -> Seta.RETO
    }

    /** Quanto a seta na pista dobra: -1 toda para a esquerda, 1 toda para a direita. */
    fun curva(seta: Seta): Double = when (seta) {
        Seta.ESQUERDA -> -0.8; Seta.DIREITA -> 0.8; Seta.ESQUERDA_FORTE -> -1.0; Seta.DIREITA_FORTE -> 1.0
        Seta.ESQUERDA_LEVE -> -0.4; Seta.DIREITA_LEVE -> 0.4; Seta.RETORNO -> -1.0; Seta.ROTATORIA -> 0.6
        else -> 0.0
    }

    fun textoDistancia(m: Double): String = when {
        m < 20 -> "agora"
        m < 1000 -> "${((m / 10).roundToInt() * 10).coerceAtLeast(10)} m"
        m < 10_000 -> String.format(Locale("pt", "BR"), "%.1f km", m / 1000)
        else -> "${(m / 1000).roundToInt()} km"
    }

    fun textoTempo(s: Double): String {
        val min = (s / 60).roundToInt()
        return if (min < 60) "$min min" else "${min / 60} h ${"%02d".format(min % 60)}"
    }

    /** Título curto da manobra para o cartão de cima. */
    fun titulo(m: Manobra): String = when (seta(m.tipo)) {
        Seta.ESQUERDA -> "Vire à esquerda"; Seta.DIREITA -> "Vire à direita"
        Seta.ESQUERDA_FORTE -> "Curva forte à esquerda"; Seta.DIREITA_FORTE -> "Curva forte à direita"
        Seta.ESQUERDA_LEVE -> if (m.tipo == 12) "Mantenha à esquerda" else "Siga levemente à esquerda"
        Seta.DIREITA_LEVE -> if (m.tipo == 13) "Mantenha à direita" else "Siga levemente à direita"
        Seta.ROTATORIA -> if (m.tipo == 8) "Saia da rotatória" else m.saida?.let { "Na rotatória, ${ordinal(it)} saída" } ?: "Entre na rotatória"
        Seta.RETORNO -> "Faça o retorno"; Seta.CHEGADA -> "Chegada ao destino"; Seta.PARTIDA -> "Siga pela rota"
        Seta.RETO -> "Siga em frente"
    }

    private fun ordinal(n: Int) = when (n) { 1 -> "primeira"; 2 -> "segunda"; 3 -> "terceira"; 4 -> "quarta"; 5 -> "quinta"; else -> "${n}ª" }

    /** Frase falada. distância null = "agora". */
    fun fala(m: Manobra, distanciaM: Double?): String {
        val t = titulo(m)
        val rua = m.rua.takeIf { it.isNotBlank() && m.tipo != 10 }?.let { " na $it" } ?: ""
        if (m.tipo == 10) return if (distanciaM == null || distanciaM < 60) "Você chegou ao destino." else "Em ${falaDistancia(distanciaM)}, você chega ao destino."
        return if (distanciaM == null) "$t$rua agora." else "Em ${falaDistancia(distanciaM)}, ${t.replaceFirstChar { it.lowercase() }}$rua."
    }

    private fun falaDistancia(m: Double): String = when {
        m >= 1000 -> String.format(Locale("pt", "BR"), "%.1f quilômetros", m / 1000).replace(",0 ", " ")
        else -> "${((m / 50).roundToInt() * 50).coerceAtLeast(50)} metros"
    }

    /**
     * Quando avisar por voz: uma vez ao chegar perto de cada distância (1 km em vias rápidas, 400 m, 100 m)
     * e na hora. Devolve o nível do aviso que deve ser falado agora, ou null.
     */
    fun nivelDeAviso(ateManobra: Double, velocidadeMs: Double, jaFalados: Set<Int>): Int? {
        val agoraM = (velocidadeMs * 4).coerceIn(15.0, 60.0)
        val niveis = listOf(3 to 1000.0, 2 to 400.0, 1 to 120.0, 0 to agoraM)
        for ((nivel, limite) in niveis) {
            if (ateManobra <= limite && nivel !in jaFalados) {
                // não fala o de 1 km em rua da cidade, devagar
                if (nivel == 3 && velocidadeMs < 16) continue
                // não repete o aviso mais longe se já passou do mais perto
                if (jaFalados.any { it < nivel }) return null
                return nivel
            }
        }
        return null
    }

    /** "primeiro", "segundo", "terceiro", "1", "2"… → índice (0-based) na lista de opções. */
    fun escolhaFalada(texto: String): Int? {
        val t = texto.lowercase(Locale("pt", "BR")).replace(Regex("[^a-zà-ú0-9 ]"), " ")
        val palavras = mapOf("primeir" to 0, "segund" to 1, "terceir" to 2, "quart" to 3, "quint" to 4,
            "um" to 0, "uma" to 0, "dois" to 1, "duas" to 1, "tres" to 2, "três" to 2, "quatro" to 3, "cinco" to 4)
        for (p in t.split(" ").filter { it.isNotBlank() }) {
            p.toIntOrNull()?.let { if (it in 1..9) return it - 1 }
            palavras.entries.firstOrNull { (k, _) -> if (k.length > 4) p.startsWith(k) else p == k }?.let { return it.value }
        }
        return null
    }
}
