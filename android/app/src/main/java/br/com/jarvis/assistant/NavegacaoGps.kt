package br.com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.Lugar
import br.com.jarvis.assistant.core.Navegacao
import br.com.jarvis.assistant.core.Ponto
import br.com.jarvis.assistant.core.Progresso
import br.com.jarvis.assistant.core.Rota
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * GPS realístico do JARVIS: destino por voz, caminho calculado pelo OpenRouteService (gratuito)
 * e tela com a câmera mostrando a seta na pista (NavegacaoActivity).
 * A chave gratuita do OpenRouteService fica cifrada no aparelho (área Desenvolvedor RMD › GPS).
 */
object NavegacaoGps {
    const val SEGREDO = "openrouteservice"
    // api.openrouteservice.org foi desligado em 24/11/2026 (respondia 410). Endereço novo da HeiGIT:
    private const val BASE = "https://api.heigit.org"
    private const val ROTAS = "$BASE/openrouteservice/v2/directions/driving-car/geojson"

    enum class Fase { PARADO, BUSCANDO, ESCOLHENDO, CALCULANDO, NAVEGANDO, CHEGOU, ERRO }

    val fase = mutableStateOf(Fase.PARADO)
    val mensagem = mutableStateOf("")
    val pedido = mutableStateOf("")
    val opcoes = mutableStateOf<List<Lugar>>(emptyList())
    val destino = mutableStateOf<Lugar?>(null)
    val rota = mutableStateOf<Rota?>(null)
    val progresso = mutableStateOf<Progresso?>(null)
    val posicao = mutableStateOf<Ponto?>(null)
    val rumoCarro = mutableStateOf(0.0)
    val velocidadeKmh = mutableStateOf(0)
    val chaveConfigurada = mutableStateOf(false)
    /** Modo da tela: mapa (padrão) ou câmera com a faixa na pista. */
    val modoCamera = mutableStateOf(false)

    // Última posição na rota (para prever onde o carro está entre uma leitura do GPS e outra).
    @Volatile private var sFix = 0.0
    @Volatile private var tFix = 0L
    @Volatile private var velFix = 0.0
    @Volatile private var naLinha = false

    fun acumuladoAtual(): DoubleArray? = acumulado

    /** Metros andados na rota agora, previstos pela velocidade desde a última leitura do GPS. */
    fun percorridoAgora(agora: Long = System.currentTimeMillis()): Double? {
        if (!naLinha || rota.value == null) return null
        val dt = ((agora - tFix) / 1000.0).coerceIn(0.0, 2.5)
        return sFix + velFix * dt
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var acumulado: DoubleArray? = null
    private var trechoAtual = 0
    private var falados = mutableSetOf<Int>()
    private var manobraFalada: Any? = null
    private var ultimoRecalculo = 0L

    fun carregar(c: Context) { chaveConfigurada.value = SecretStore.has(c, SEGREDO) }

    fun guardarChave(c: Context, chave: String): String? {
        val k = chave.trim()
        if (k.length !in 20..400 || !Regex("^[A-Za-z0-9_\\-.=]+$").matches(k)) return "Essa chave não parece do OpenRouteService. Copie de novo no painel deles."
        SecretStore.save(c, SEGREDO, k); chaveConfigurada.value = true
        return null
    }

    fun apagarChave(c: Context) { SecretStore.delete(c, SEGREDO); chaveConfigurada.value = false }

    private fun chave(c: Context): String? = SecretStore.read(c, SEGREDO)?.takeIf { it.isNotBlank() }

    private fun ler(conn: HttpURLConnection): String {
        val ok = conn.responseCode in 200..299
        val txt = (if (ok) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (!ok) throw IllegalStateException(when (conn.responseCode) {
            401, 403 -> "A chave do OpenRouteService foi recusada. Confira a chave na área Desenvolvedor."
            404 -> "Não encontrei caminho de carro até esse lugar."
            429 -> "O limite gratuito de rotas de hoje acabou. Amanhã volta."
            410 -> "O endereço do serviço de rotas mudou. Atualize o JARVIS."
            else -> "O serviço de rotas não respondeu (erro ${conn.responseCode})."
        })
        return txt
    }

    /** Teste da chave, para a área Desenvolvedor. */
    fun testar(c: Context, pronto: (String) -> Unit) {
        val k = chave(c) ?: return pronto("✕ Nenhuma chave guardada.")
        worker.execute {
            val r = runCatching {
                buscarLugares(k, "Aracaju", null, 1).isNotEmpty()
            }
            main.post { pronto(r.fold({ if (it) "✓ Chave funcionando. O GPS está pronto." else "✕ A chave respondeu, mas sem resultado." }, { "✕ " + traduzir(it, "Falha ao testar.") })) }
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Busca de lugares: Photon (serviço novo da HeiGIT); se falhar, o Pelias (sai do ar em 31/03/2027). */
    private fun buscarLugares(k: String, texto: String, aqui: Ponto?, limite: Int): List<Lugar> {
        fun get(url: String): String {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000; readTimeout = 15000; setRequestProperty("Authorization", k)
            }
            return ler(conn)
        }
        fun get2(url: String) = comNovaTentativa { get(url) }
        val foco = aqui?.let { "&lat=${it.lat}&lon=${it.lon}" } ?: ""
        val photon = runCatching {
            Navegacao.lerLugares(get2("$BASE/photon/v1/api?api_key=${enc(k)}&q=${enc(texto)}&countrycode=BR&lang=default&limit=${limite + 2}$foco"), aqui)
        }
        photon.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val focoP = aqui?.let { "&focus.point.lat=${it.lat}&focus.point.lon=${it.lon}" } ?: ""
        val pelias = runCatching {
            Navegacao.lerLugares(get2("$BASE/pelias/v1/search?api_key=${enc(k)}&text=${enc(texto)}&boundary.country=BR&size=$limite$focoP"), aqui)
        }
        return pelias.getOrElse { e -> photon.exceptionOrNull()?.let { throw it } ?: throw e }
    }

    /** "Jarvis, me leva para…": procura o lugar e abre a tela do GPS. Sem chave, devolve null (usa o app de mapas). */
    fun iniciar(c: Context, texto: String): String? {
        val app = c.applicationContext
        val k = chave(app) ?: return null
        pedido.value = texto; opcoes.value = emptyList(); destino.value = null; rota.value = null; progresso.value = null
        fase.value = Fase.BUSCANDO; mensagem.value = "Procurando \"$texto\"…"
        abrirTela(app)
        LocationController.request(app) { st ->
            val aqui = if (st.hasPosition) Ponto(st.latitude!!, st.longitude!!) else null
            if (aqui != null) posicao.value = aqui
            worker.execute {
                val r = runCatching {
                    val lista = buscarLugares(k, texto, aqui, 6)
                    if (aqui != null) lista.sortedBy { it.distanciaM ?: Double.MAX_VALUE } else lista
                }
                main.post {
                    r.onSuccess { lista ->
                        when {
                            lista.isEmpty() -> erro(app, "Não encontrei \"$texto\". Tente dizer o nome com o bairro ou a cidade.")
                            lista.size == 1 -> { opcoes.value = lista; escolher(app, 0) }
                            else -> {
                                opcoes.value = lista.take(4); fase.value = Fase.ESCOLHENDO
                                mensagem.value = "Encontrei ${opcoes.value.size} lugares. Qual deles, senhor?"
                                JarvisSpeaker.speak(app, mensagem.value + " Diga primeiro, segundo, ou toque na opção.")
                            }
                        }
                    }.onFailure { erro(app, traduzir(it, "Falha ao procurar o lugar.")) }
                }
            }
        }
        return "Procurando $texto, senhor."
    }

    fun escolher(c: Context, i: Int) {
        val lugar = opcoes.value.getOrNull(i) ?: return
        destino.value = lugar
        calcular(c.applicationContext, falar = true)
    }

    private fun calcular(app: Context, falar: Boolean) {
        val k = chave(app) ?: return erro(app, "Falta a chave do OpenRouteService.")
        val alvo = destino.value ?: opcoes.value.firstOrNull()?.also { destino.value = it } ?: return
        fase.value = if (rota.value == null) Fase.CALCULANDO else fase.value
        mensagem.value = "Calculando o caminho até ${alvo.nome}…"
        LocationController.request(app) { st ->
            val de = posicao.value ?: if (st.hasPosition) Ponto(st.latitude!!, st.longitude!!) else null
            if (de == null) return@request erro(app, "Sem sinal de GPS. Ligue a localização e tente de novo.")
            worker.execute {
                val r = runCatching { comNovaTentativa {
                    val conn = (URL(ROTAS).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; doOutput = true; connectTimeout = 10000; readTimeout = 20000
                        setRequestProperty("Authorization", k); setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        setRequestProperty("Accept", "application/geo+json")
                    }
                    val corpo = """{"coordinates":[[${de.lon},${de.lat}],[${alvo.ponto.lon},${alvo.ponto.lat}]],"language":"pt","instructions":true,"units":"m"}"""
                    conn.outputStream.use { it.write(corpo.toByteArray()) }
                    Navegacao.lerRota(ler(conn))
                } }
                main.post {
                    r.onSuccess { nova ->
                        rota.value = nova; acumulado = Navegacao.acumulado(nova); trechoAtual = 0
                        falados.clear(); manobraFalada = null; ultimoRecalculo = System.currentTimeMillis()
                        fase.value = Fase.NAVEGANDO; mensagem.value = ""
                        atualizar(app, de, null, null)
                        if (falar) JarvisSpeaker.speak(app, "Rota para ${alvo.nome}: ${Navegacao.textoDistancia(nova.distancia)}, cerca de ${Navegacao.textoTempo(nova.duracao)}. Vamos lá.", fixa = false)
                        else JarvisSpeaker.speak(app, "Recalculando. Nova rota pronta.")
                    }.onFailure { erro(app, traduzir(it, "Falha ao calcular o caminho.")) }
                }
            }
        }
    }

    /** Nova posição do GPS (chamado pela tela de navegação). */
    fun atualizar(c: Context, p: Ponto, velocidadeMs: Float?, rumo: Float?) {
        posicao.value = p
        velocidadeMs?.let { velocidadeKmh.value = (it * 3.6).toInt() }
        rumo?.let { if ((velocidadeMs ?: 0f) > 1.5f) rumoCarro.value = it.toDouble() }
        val r = rota.value ?: return
        val acc = acumulado ?: Navegacao.acumulado(r).also { acumulado = it }
        val pr = Navegacao.progresso(r, p, acc, (trechoAtual - 3).coerceAtLeast(0))
        progresso.value = pr
        sFix = pr.percorrido; tFix = System.currentTimeMillis(); velFix = (velocidadeMs ?: 0f).toDouble().coerceAtLeast(0.0)
        naLinha = !pr.foraDaRota
        // Corrige a direção da câmera com a rota (o celular fica preso olhando para a frente do carro).
        val v = (velocidadeMs ?: 0f).toDouble()
        if (v > 3.5 && !pr.foraDaRota && pr.distanciaDaRota < 15) SensorRumo.rumoReal(br.com.jarvis.assistant.core.ArGeo.rumoSuave(r, acc, pr.percorrido, 20.0), 0.25)
        else if (v > 5 && rumo != null) SensorRumo.rumoReal(rumo.toDouble(), 0.15)
        if (fase.value != Fase.NAVEGANDO) return
        if (pr.chegou) {
            fase.value = Fase.CHEGOU
            JarvisSpeaker.speak(c.applicationContext, "Você chegou ao destino, ${destino.value?.nome ?: ""}.", fixa = false)
            return
        }
        if (pr.foraDaRota && System.currentTimeMillis() - ultimoRecalculo > 15_000) {
            ultimoRecalculo = System.currentTimeMillis()
            calcular(c.applicationContext, falar = false)
            return
        }
        val m = pr.proxima ?: return
        if (manobraFalada != m) { manobraFalada = m; falados.clear() }
        Navegacao.nivelDeAviso(pr.ateManobra, (velocidadeMs ?: 0f).toDouble(), falados)?.let { nivel ->
            falados += nivel
            JarvisSpeaker.speak(c.applicationContext, Navegacao.fala(m, if (nivel == 0) null else pr.ateManobra))
        }
    }

    /** Mensagem em português para falhas de internet. */
    private fun traduzir(e: Throwable, padrao: String): String = when (e) {
        is java.net.UnknownHostException -> "Sem internet no celular agora. Confira os dados móveis ou o Wi-Fi e tente de novo."
        is java.net.SocketTimeoutException -> "A internet está lenta e o serviço de rotas não respondeu a tempo. Tente de novo."
        is java.io.IOException -> e.message?.takeIf { it.any { c -> c in "ãçéêóõí" } } ?: "Falha de conexão com o serviço de rotas. Tente de novo."
        else -> e.message ?: padrao
    }

    /** Tenta de novo uma vez quando a internet falha (comum no celular em movimento). */
    private fun <T> comNovaTentativa(bloco: () -> T): T = try { bloco() } catch (e: java.io.IOException) {
        if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.net.ConnectException) { Thread.sleep(1500); bloco() } else throw e
    }

    private fun erro(app: Context, msg: String) {
        fase.value = Fase.ERRO; mensagem.value = msg
        JarvisSpeaker.speak(app, msg)
    }

    fun encerrar(c: Context) {
        fase.value = Fase.PARADO; rota.value = null; progresso.value = null; opcoes.value = emptyList(); destino.value = null
        NavegacaoActivity.fechar()
    }

    fun ativo() = fase.value != Fase.PARADO

    /** Só para os testes automáticos: entra direto na navegação com uma rota pronta. */
    internal fun navegarParaTeste(r: Rota, alvo: Lugar) {
        rota.value = r; acumulado = Navegacao.acumulado(r); destino.value = alvo; pedido.value = alvo.nome
        fase.value = Fase.NAVEGANDO; mensagem.value = ""; falados.clear(); manobraFalada = null
    }

    /** Frases ditas com a tela do GPS aberta: escolha da opção e "encerrar rota". */
    fun interceptar(c: Context, texto: String, spoken: Boolean): Boolean {
        if (!ativo()) return false
        val t = texto.lowercase()
        if (Regex("(encerr|termin|cancel|par[ae]r?)\\w*\\s+(a\\s+)?(rota|navega|gps|viagem)").containsMatchIn(t)) {
            encerrar(c); if (spoken) JarvisSpeaker.speak(c, "Rota encerrada, senhor."); return true
        }
        if (fase.value == Fase.ESCOLHENDO) {
            Navegacao.escolhaFalada(t)?.let { i -> if (i < opcoes.value.size) { escolher(c, i); return true } }
        }
        if (Regex("quanto (falta|tempo)|que horas (eu )?cheg").containsMatchIn(t)) {
            val p = progresso.value ?: return false
            JarvisSpeaker.speak(c, "Faltam ${Navegacao.textoDistancia(p.restante)}, cerca de ${Navegacao.textoTempo(p.tempoRestante)}.")
            return true
        }
        return false
    }

    private fun abrirTela(app: Context) {
        app.startActivity(Intent(app, NavegacaoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}
