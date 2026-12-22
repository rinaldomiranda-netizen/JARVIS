package br.com.jarvis.assistant.core

/**
 * Regras dos alertas da câmera (sem Android, testável).
 * As caixas vêm normalizadas 0..1 na imagem em pé (x para a direita, y para baixo).
 */
object Alertas {
    data class Caixa(val rotulo: String, val confianca: Float, val esq: Float, val topo: Float, val dir: Float, val base: Float) {
        val largura get() = dir - esq
        val altura get() = base - topo
        val centroX get() = (esq + dir) / 2
    }

    enum class Tipo { PESSOA, ANIMAL, CICLISTA, MOTO, VEICULO, SEMAFORO, PARE, OUTRO }
    enum class Nivel { INFO, ATENCAO, PERIGO }

    data class Alerta(val tipo: Tipo, val nivel: Nivel, val fala: String, val chave: String)

    private val animais = setOf("dog", "cat", "horse", "cow", "sheep", "bird", "elephant", "bear", "zebra", "giraffe")
    private val veiculos = setOf("car", "truck", "bus", "train")

    fun tipo(rotulo: String): Tipo = when (rotulo.lowercase()) {
        "person" -> Tipo.PESSOA
        in animais -> Tipo.ANIMAL
        "bicycle" -> Tipo.CICLISTA
        "motorcycle" -> Tipo.MOTO
        in veiculos -> Tipo.VEICULO
        "traffic light" -> Tipo.SEMAFORO
        "stop sign" -> Tipo.PARE
        else -> Tipo.OUTRO
    }

    fun nome(t: Tipo, rotulo: String): String = when (t) {
        Tipo.PESSOA -> "Pessoa"; Tipo.CICLISTA -> "Ciclista"; Tipo.MOTO -> "Moto"; Tipo.SEMAFORO -> "Semáforo"; Tipo.PARE -> "PARE"
        Tipo.VEICULO -> when (rotulo.lowercase()) { "truck" -> "Caminhão"; "bus" -> "Ônibus"; else -> "Carro" }
        Tipo.ANIMAL -> when (rotulo.lowercase()) { "dog" -> "Cachorro"; "cat" -> "Gato"; "horse" -> "Cavalo"; "cow" -> "Vaca"; "bird" -> "Ave"; else -> "Animal" }
        Tipo.OUTRO -> rotulo
    }

    /**
     * Zona da pista à frente: um trapézio no meio da parte de baixo da imagem.
     * [centroPista] permite deslocar a zona quando a rota faz curva (0.5 = meio).
     */
    fun naPista(c: Caixa, centroPista: Float = 0.5f): Boolean {
        if (c.base < 0.45f) return false                       // muito longe / acima do horizonte
        val meia = 0.12f + 0.30f * ((c.base - 0.45f) / 0.55f) // a zona alarga perto do carro
        return c.dir > centroPista - meia && c.esq < centroPista + meia
    }

    /** Quanto a caixa ocupa da altura da imagem: quanto maior, mais perto. */
    fun proximidade(c: Caixa): Float = c.altura

    /**
     * Decide o alerta de uma caixa. [crescendo] = a caixa aumentou desde o quadro anterior (aproximando).
     * Devolve null quando não vale avisar.
     */
    fun avaliar(c: Caixa, velocidadeKmh: Int, crescendo: Boolean, centroPista: Float = 0.5f): Alerta? {
        val t = tipo(c.rotulo)
        val pista = naPista(c, centroPista)
        val perto = proximidade(c)
        return when (t) {
            Tipo.PESSOA, Tipo.ANIMAL, Tipo.CICLISTA -> {
                val nome = nome(t, c.rotulo)
                when {
                    pista && (perto > 0.22f || (crescendo && perto > 0.12f)) ->
                        Alerta(t, Nivel.PERIGO, "Cuidado! $nome na pista!", "perigo-$t")
                    pista && perto > 0.08f -> Alerta(t, Nivel.ATENCAO, "Atenção: ${nome.lowercase()} à frente.", "atencao-$t")
                    !pista && perto > 0.18f && velocidadeKmh > 15 -> Alerta(t, Nivel.ATENCAO, "${nome} perto da pista.", "lado-$t")
                    else -> null
                }
            }
            Tipo.PARE -> if (perto > 0.05f) Alerta(t, Nivel.ATENCAO, "Placa de PARE à frente.", "pare") else null
            Tipo.MOTO, Tipo.VEICULO ->
                if (pista && perto > 0.45f && crescendo && velocidadeKmh > 10) Alerta(t, Nivel.PERIGO, "Atenção, veículo muito perto!", "colisao") else null
            else -> null
        }
    }

    /** Cor do semáforo pela contagem de pixels vermelhos, amarelos e verdes acesos dentro da caixa. */
    fun corSemaforo(vermelho: Int, amarelo: Int, verde: Int): String? {
        val total = vermelho + amarelo + verde
        if (total < 6) return null
        return when {
            vermelho >= amarelo && vermelho >= verde && vermelho > total * 0.5 -> "vermelho"
            verde >= vermelho && verde >= amarelo && verde > total * 0.5 -> "verde"
            amarelo > total * 0.5 -> "amarelo"
            else -> null
        }
    }

    // ---------------- placas de velocidade (texto lido pela câmera) ----------------

    private val limitesValidos = setOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)

    /**
     * Número de placa de velocidade a partir de um texto lido. Só aceita os limites usados no Brasil,
     * escritos sozinhos (ex.: "60", "60 km/h"), para não confundir com números de casas ou ônibus.
     */
    fun limiteNoTexto(texto: String): Int? {
        val t = texto.trim().lowercase().replace("km/h", "").replace("kmh", "").replace("km", "").trim()
        if (!Regex("^\\d{2,3}$").matches(t)) return null
        return t.toInt().takeIf { it in limitesValidos }
    }

    /** Uma leitura só vira "placa" depois de vista algumas vezes seguidas (evita engano). */
    class Confirmador(private val vezes: Int = 2, private val janelaMs: Long = 4000) {
        private var valor: Int? = null; private var conta = 0; private var desde = 0L
        fun ver(v: Int, agora: Long): Int? {
            if (v != valor || agora - desde > janelaMs) { valor = v; conta = 1; desde = agora } else conta++
            return if (conta >= vezes) v else null
        }
    }

    /** Evita repetir o mesmo aviso: cada chave só fala de novo depois de [intervaloMs]. */
    class Silenciador(private val intervaloMs: Long = 8000) {
        private val ultimo = mutableMapOf<String, Long>()
        fun pode(chave: String, agora: Long, intervalo: Long = intervaloMs): Boolean {
            val u = ultimo[chave]
            if (u != null && agora - u < intervalo) return false
            ultimo[chave] = agora; return true
        }
    }
}
