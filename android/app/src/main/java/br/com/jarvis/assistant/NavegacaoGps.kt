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
    private const val BASE = "https://api.openrouteservice.org"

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
            else -> "O serviço de rotas não respondeu (erro ${conn.responseCode})."
        })
        return txt
    }

    /** Teste da chave, para a área Desenvolvedor. */
    fun testar(c: Context, pronto: (String) -> Unit) {
        val k = chave(c) ?: return pronto("✕ Nenhuma chave guardada.")
        worker.execute {
            val r = runCatching {
                val u = URL("$BASE/geocode/search?api_key=${enc(k)}&text=${enc("Aracaju")}&boundary.country=BR&size=1")
                val conn = (u.openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 15000 }
                Navegacao.lerLugares(ler(conn)).isNotEmpty()
            }
            main.post { pronto(r.fold({ if (it) "✓ Chave funcionando. O GPS está pronto." else "✕ A chave respondeu, mas sem resultado." }, { "✕ " + (it.message ?: "Falha ao testar.") })) }
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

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
                    val foco = aqui?.let { "&focus.point.lat=${it.lat}&focus.point.lon=${it.lon}" } ?: ""
                    val u = URL("$BASE/geocode/search?api_key=${enc(k)}&text=${enc(texto)}&boundary.country=BR&size=6&lang=pt$foco")
                    val conn = (u.openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 15000 }
                    val lista = Navegacao.lerLugares(ler(conn), aqui)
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
                    }.onFailure { erro(app, it.message ?: "Falha ao procurar o lugar.") }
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
                val r = runCatching {
                    val conn = (URL("$BASE/v2/directions/driving-car/geojson").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; doOutput = true; connectTimeout = 10000; readTimeout = 20000
                        setRequestProperty("Authorization", k); setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        setRequestProperty("Accept", "application/geo+json")
                    }
                    val corpo = """{"coordinates":[[${de.lon},${de.lat}],[${alvo.ponto.lon},${alvo.ponto.lat}]],"language":"pt","instructions":true,"units":"m"}"""
                    conn.outputStream.use { it.write(corpo.toByteArray()) }
                    Navegacao.lerRota(ler(conn))
                }
                main.post {
                    r.onSuccess { nova ->
                        rota.value = nova; acumulado = Navegacao.acumulado(nova); trechoAtual = 0
                        falados.clear(); manobraFalada = null; ultimoRecalculo = System.currentTimeMillis()
                        fase.value = Fase.NAVEGANDO; mensagem.value = ""
                        atualizar(app, de, null, null)
                        if (falar) JarvisSpeaker.speak(app, "Rota para ${alvo.nome}: ${Navegacao.textoDistancia(nova.distancia)}, cerca de ${Navegacao.textoTempo(nova.duracao)}. Vamos lá.")
                        else JarvisSpeaker.speak(app, "Recalculando. Nova rota pronta.")
                    }.onFailure { erro(app, it.message ?: "Falha ao calcular o caminho.") }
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
        if (fase.value != Fase.NAVEGANDO) return
        if (pr.chegou) {
            fase.value = Fase.CHEGOU
            JarvisSpeaker.speak(c.applicationContext, "Você chegou ao destino, ${destino.value?.nome ?: ""}.")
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

    private fun erro(app: Context, msg: String) {
        fase.value = Fase.ERRO; mensagem.value = msg
        JarvisSpeaker.speak(app, msg)
    }

    fun encerrar(c: Context) {
        fase.value = Fase.PARADO; rota.value = null; progresso.value = null; opcoes.value = emptyList(); destino.value = null
        NavegacaoActivity.fechar()
    }

    fun ativo() = fase.value != Fase.PARADO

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
