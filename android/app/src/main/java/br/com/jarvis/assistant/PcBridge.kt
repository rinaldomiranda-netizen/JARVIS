package br.com.jarvis.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.com.jarvis.assistant.core.ParAuto
import br.com.jarvis.assistant.core.Ponte
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Ligação do JARVIS do celular com o JARVIS do computador (em casa e fora de casa).
 * O pareamento vem do QR Code do computador; a chave fica no cofre do Android.
 */
object PcBridge {
    private const val SEGREDO = "ponte_pc"
    private const val NTFY = "https://ntfy.sh"
    private const val CANAL_AVISOS = "jarvis_avisos_pc"
    private val io = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    enum class Estado(val label: String) { SEM_PAR("Nenhum computador conectado"), PROCURANDO("Procurando o computador…"),
        ONLINE("Computador online"), OFFLINE("Computador desligado ou sem internet") }

    val estado = mutableStateOf(Estado.SEM_PAR)
    val nome = mutableStateOf("")
    val tela = mutableStateOf<Bitmap?>(null)
    val ultimaResposta = mutableStateOf("")
    val confirmar = mutableStateOf<String?>(null)
    val avisos = mutableStateListOf<String>()
    val erro = mutableStateOf("")
    data class Luz(val id: String, val nome: String, val comodo: String, val ligado: Boolean, val disponivel: Boolean)
    val casa = mutableStateListOf<Luz>()
    val casaEstado = mutableStateOf("")
    @Volatile private var endereco: String? = null
    @Volatile private var par: Ponte.Pareamento? = null

    fun pareamento(context: Context): Ponte.Pareamento? {
        par?.let { return it }
        return Ponte.Pareamento.ler(SecretStore.read(context, SEGREDO))?.also { par = it; nome.value = it.nome }
    }

    fun conectado(context: Context) = pareamento(context) != null

    /** Guarda o pareamento lido do QR Code. */
    fun parear(context: Context, qr: String): Boolean {
        val p = Ponte.lerQr(qr) ?: return false
        salvar(context, p)
        return true
    }

    private fun salvar(context: Context, p: Ponte.Pareamento) {
        SecretStore.save(context, SEGREDO, p.guardar())
        par = p; endereco = null; nome.value = p.nome
        prefs(context).edit().remove("ultimo_aviso").apply()
        JarvisSession.record("Computador conectado: ${p.nome}", true)
        agendarAvisos(context)
        procurar(context)
        VigiaCasa.iniciar(context)
    }

    val autoPar = mutableStateOf("")
    private var autoParEm = 0L
    @Volatile private var autoParRodando = false

    /**
     * Sem pareamento? Pede sozinho ao computador (mesmo Wi-Fi), sem precisar tocar em nada no celular.
     * No computador aparece o pedido com o código: um toque em PERMITIR e fica conectado de vez.
     * Tenta no máximo a cada 4 minutos.
     */
    fun autoParearSeNecessario(context: Context) {
        val app = context.applicationContext
        if (conectado(app) || autoParRodando || System.currentTimeMillis() - autoParEm < 4 * 60_000) return
        autoParEm = System.currentTimeMillis()
        autoParRodando = true
        parearAutomatico(app, passo = { autoPar.value = it }, codigo = { c ->
            autoPar.value = "Conectando ao computador: toque em PERMITIR no JARVIS do computador (código ${c.chunked(3).joinToString(" ")})."
        }) { ok, texto ->
            autoParRodando = false
            autoPar.value = if (ok) "" else "Computador: $texto"
            if (ok) JarvisSession.record("Conectado ao computador automaticamente", true)
        }
    }

    /**
     * Emparelhamento automático (sem QR): o aparelho precisa estar no mesmo Wi-Fi do computador.
     * [passo] recebe mensagens de andamento; [codigo] o código de 6 dígitos para conferir no computador;
     * [fim] true quando conectou.
     */
    fun parearAutomatico(context: Context, passo: (String) -> Unit, codigo: (String) -> Unit, fim: (Boolean, String) -> Unit) {
        val app = context.applicationContext
        val grande = app.resources.configuration.smallestScreenWidthDp >= 600
        val nome = (if (grande) "Tablet " else "Celular ") + listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
            .joinToString(" ").replace(Regex("[^\\w .()-]"), "").trim().take(30)
        emSegundoPlano({
            main.post { passo("Descobrindo a rede…") }
            val ip = String(abrir("https://api.ipify.org", tempo = 10_000).second).trim()
            if (!ip.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) throw IllegalStateException("Sem internet para procurar o computador.")
            val canal = ParAuto.canal(ip)
            val chaves = ParAuto.novaChave()
            val rid = ParAuto.novoRid()
            val desde = System.currentTimeMillis() / 1000 - 5
            val (code, _) = abrir("$NTFY/$canal", "POST", ParAuto.pedido(rid, chaves.public.encoded, nome).toByteArray(), tempo = 15_000)
            if (code !in 200..299) throw IllegalStateException("Não consegui mandar o pedido (erro $code).")
            main.post { passo("Pedido enviado. Esperando o computador responder…") }
            var segredo: ByteArray? = null
            val limite = System.currentTimeMillis() + 190_000
            var resultado: Ponte.Pareamento? = null
            var recusado = false
            while (System.currentTimeMillis() < limite && resultado == null && !recusado) {
                val c = URL("$NTFY/$canal/json?since=$desde").openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 60_000
                c.setRequestProperty("User-Agent", "JARVIS-Android")
                try {
                    c.inputStream.bufferedReader().useLines { linhas ->
                        for (linha in linhas) {
                            val m = ParAuto.ler(linha, rid) ?: continue
                            when (m.optString("tipo")) {
                                "oferta" -> if (segredo == null) {
                                    val pubPc = java.util.Base64.getDecoder().decode(m.getString("pub"))
                                    segredo = ParAuto.segredo(chaves.private, pubPc)
                                    val cod = ParAuto.codigo(pubPc, chaves.public.encoded)
                                    val pc = m.optString("pc", "computador")
                                    main.post { codigo(cod); passo("No computador ($pc) apareceu um pedido. Confira o código $cod e toque em PERMITIR.") }
                                }
                                "chave" -> segredo?.let { k ->
                                    resultado = ParAuto.pareamento(ParAuto.abrir(k, m.getString("c")))
                                }
                                "recusado" -> recusado = true
                            }
                            if (resultado != null || recusado || System.currentTimeMillis() > limite) break
                        }
                    }
                } catch (_: java.net.SocketTimeoutException) {
                } finally { c.disconnect() }
            }
            when {
                resultado != null -> { main.post { salvar(app, resultado!!) }; "Conectado ao computador ${resultado!!.nome}!" }
                recusado -> throw IllegalStateException("O computador recusou o pedido.")
                segredo == null -> throw IllegalStateException("Nenhum computador respondeu. Confira se o JARVIS está aberto no computador e se este aparelho está no mesmo Wi-Fi. Se não der, use o QR Code.")
                else -> throw IllegalStateException("O tempo acabou antes de tocarem em PERMITIR no computador. Tente de novo.")
            }
        }) { r -> r.onSuccess { fim(true, it) }.onFailure { fim(false, motivo(it)) } }
    }

    fun desconectar(context: Context) {
        SecretStore.delete(context, SEGREDO)
        par = null; endereco = null; tela.value = null; nome.value = ""
        estado.value = Estado.SEM_PAR
        WorkManager.getInstance(context).cancelUniqueWork("avisos_pc")
        JarvisSession.record("Computador desconectado", true)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("jarvis_ponte", Context.MODE_PRIVATE)

    // ------------------------------------------------------------ rede
    private fun abrir(url: String, metodo: String = "GET", corpo: ByteArray? = null, cab: Map<String, String> = emptyMap(), tempo: Int = 20_000): Pair<Int, ByteArray> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = metodo
        c.connectTimeout = tempo; c.readTimeout = tempo
        c.setRequestProperty("User-Agent", "JARVIS-Android")
        cab.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (corpo != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(corpo) } }
        val code = c.responseCode
        val dados = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        c.disconnect()
        return code to dados
    }

    private fun lerCanal(p: Ponte.Pareamento, desde: String): List<Ponte.Mensagem> {
        val (code, dados) = abrir("$NTFY/${p.canal}/json?poll=1&since=${URLEncoder.encode(desde, "UTF-8")}")
        if (code !in 200..299) throw IllegalStateException("canal respondeu $code")
        return Ponte.lerCanal(p.chave, String(dados, Charsets.UTF_8))
    }

    /** Pedido assinado ao computador. Se o endereço mudou (PC reiniciou), procura de novo e repete uma vez. */
    private fun pedir(context: Context, metodo: String, caminho: String, corpo: JSONObject? = null, tempo: Int = 30_000): Pair<Int, ByteArray> {
        val p = pareamento(context) ?: throw IllegalStateException("sem pareamento")
        repeat(2) { tentativa ->
            val base = endereco ?: descobrir(p) ?: throw IllegalStateException("computador não encontrado")
            val bytes = corpo?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
            val h = Ponte.assinar(p.chave, metodo, caminho, bytes)
            try {
                val r = abrir(base + caminho, metodo, if (corpo != null) bytes else null,
                    mapOf("X-J-Ts" to h.ts, "X-J-Nonce" to h.nonce, "X-J-Sig" to h.sig), tempo)
                if (r.first == 530 || r.first == 502 || r.first == 404) { endereco = null; if (tentativa == 0) return@repeat }
                main.post { estado.value = Estado.ONLINE }
                return r
            } catch (e: java.io.IOException) {
                endereco = null
                if (tentativa == 1) throw e
            }
        }
        throw IllegalStateException("computador não respondeu")
    }

    /** Procura o endereço que está respondendo agora (do mais novo ao mais antigo). Evita o erro 1033 de túnel já fechado. */
    private fun descobrir(p: Ponte.Pareamento): String? {
        val candidatos = Ponte.enderecos(lerCanal(p, "12h")).take(6)
        val vivo = candidatos.firstOrNull { url -> runCatching { abrir("$url/p/ola", tempo = 8_000).first == 200 }.getOrDefault(false) }
        endereco = vivo
        if (vivo == null && candidatos.isNotEmpty()) throw IllegalStateException("O endereço do computador não respondeu. Confira se o JARVIS está aberto no computador.")
        return vivo
    }

    private fun <T> emSegundoPlano(trabalho: () -> T, pronto: (Result<T>) -> Unit) {
        io.execute {
            val r = runCatching(trabalho)
            main.post { pronto(r) }
        }
    }

    fun procurar(context: Context, depois: (() -> Unit)? = null) {
        val app = context.applicationContext
        if (!conectado(app)) { estado.value = Estado.SEM_PAR; return }
        estado.value = Estado.PROCURANDO
        emSegundoPlano({
            endereco = null
            val (code, dados) = pedir(app, "GET", "/p/estado", tempo = 15_000)
            if (code != 200) throw IllegalStateException(String(dados))
            JSONObject(String(dados))
        }) { r ->
            r.onSuccess { estado.value = Estado.ONLINE; nome.value = it.optString("nome", nome.value); erro.value = "" }
                .onFailure { estado.value = Estado.OFFLINE; erro.value = motivo(it) }
            depois?.invoke()
        }
    }

    private fun motivo(e: Throwable): String = when {
        e.message?.contains("não encontrado") == true -> "O computador ainda não publicou o endereço. Abra o JARVIS no computador."
        e.message?.contains("não respondeu") == true -> e.message!!
        e is java.net.UnknownHostException -> "Sem internet no celular ou o computador está desligado."
        e is java.net.SocketTimeoutException -> "O computador demorou para responder."
        else -> e.message?.take(160) ?: "Falha na ligação."
    }

    /** Pega a imagem da tela do computador. */
    fun atualizarTela(context: Context, largura: Int = 1280, pronto: (() -> Unit)? = null) {
        val app = context.applicationContext
        emSegundoPlano({
            val (code, dados) = pedir(app, "GET", "/p/tela?largura=$largura&qualidade=55")
            if (code != 200) throw IllegalStateException("tela: $code")
            BitmapFactory.decodeByteArray(dados, 0, dados.size)
        }) { r ->
            r.onSuccess { tela.value = it; erro.value = "" }.onFailure { erro.value = motivo(it); estado.value = Estado.OFFLINE }
            pronto?.invoke()
        }
    }

    private fun acao(context: Context, caminho: String, corpo: JSONObject, rotulo: String, depois: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        emSegundoPlano({
            val (code, dados) = pedir(app, "POST", caminho, corpo)
            if (code != 200) throw IllegalStateException(runCatching { JSONObject(String(dados)).optString("detail") }.getOrNull() ?: "erro $code")
        }) { r ->
            r.onSuccess { JarvisAssistant.result.value = "✓ Computador: $rotulo" }
                .onFailure { erro.value = motivo(it); JarvisAssistant.result.value = "✕ Computador: ${motivo(it)}" }
            depois?.invoke(r.isSuccess)
        }
    }

    fun clicar(context: Context, x: Float, y: Float, botao: String = "left", cliques: Int = 1) =
        acao(context, "/p/clique", JSONObject().put("x", x.toDouble()).put("y", y.toDouble()).put("botao", botao).put("cliques", cliques), "clique") {
            if (it) main.postDelayed({ atualizarTela(context) }, 500)
        }

    fun rolar(context: Context, cliques: Int) = acao(context, "/p/rolar", JSONObject().put("cliques", cliques), "rolar") {
        if (it) main.postDelayed({ atualizarTela(context) }, 400)
    }

    fun digitar(context: Context, texto: String) = acao(context, "/p/digitar", JSONObject().put("texto", texto), "texto digitado") {
        if (it) main.postDelayed({ atualizarTela(context) }, 500)
    }

    fun tecla(context: Context, teclas: List<String>, rotulo: String) = acao(context, "/p/tecla", JSONObject().put("teclas", JSONArray(teclas)), rotulo) {
        if (it) main.postDelayed({ atualizarTela(context) }, 500)
    }

    /** Ordem em português para o computador (o JARVIS de lá entende e faz). */
    fun ordem(context: Context, texto: String, resposta: (Result<String>) -> Unit) {
        val app = context.applicationContext
        emSegundoPlano({
            val (code, dados) = pedir(app, "POST", "/p/ordem", JSONObject().put("texto", texto), tempo = 60_000)
            val o = JSONObject(String(dados, Charsets.UTF_8))
            if (code != 200) throw IllegalStateException(o.optString("detail", "erro $code"))
            o
        }) { r ->
            r.onSuccess { o ->
                confirmar.value = o.optString("confirmar").takeIf { it.isNotBlank() }
                ultimaResposta.value = o.optString("resposta")
                resposta(Result.success(o.optString("resposta")))
                if (o.optBoolean("feito")) main.postDelayed({ atualizarTela(app) }, 1200)
            }.onFailure { resposta(Result.failure(IllegalStateException(motivo(it)))) }
        }
    }

    // ------------------------------------------------------------ casa (luzes), pelo computador
    private fun lerCasa(o: JSONObject) {
        casa.clear()
        val arr = o.optJSONArray("dispositivos") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            casa.add(Luz(d.optString("id"), d.optString("nome"), d.optString("comodo"), d.optBoolean("ligado"), d.optBoolean("disponivel", true)))
        }
        casaEstado.value = when {
            !o.optBoolean("ligada") -> "A casa ainda não está ligada ao JARVIS do computador."
            !o.optBoolean("online") -> "A central da casa não respondeu (${o.optString("motivo")})."
            else -> o.optString("resumo")
        }
    }

    fun atualizarCasa(context: Context) {
        val app = context.applicationContext
        emSegundoPlano({
            val (code, dados) = pedir(app, "GET", "/p/casa", tempo = 20_000)
            if (code != 200) throw IllegalStateException("casa: $code")
            JSONObject(String(dados, Charsets.UTF_8))
        }) { r -> r.onSuccess { lerCasa(it) }.onFailure { casaEstado.value = motivo(it) } }
    }

    /** Apaga todas as luzes já (botão da notificação). Chamar fora da linha principal. */
    fun apagarTodasAgora(context: Context): JSONObject {
        val (code, dados) = pedir(context.applicationContext, "POST", "/p/casa/comando", JSONObject().put("id", "todas").put("acao", "desligar"), tempo = 25_000)
        val o = JSONObject(String(dados, Charsets.UTF_8))
        if (code != 200) throw IllegalStateException(o.optString("detail", "erro $code"))
        main.post { lerCasa(o) }
        return o
    }

    /** id de uma luz, ou "todas"; acao = ligar, desligar ou alternar. */
    fun comandarCasa(context: Context, id: String, acao: String) {
        val app = context.applicationContext
        emSegundoPlano({
            val (code, dados) = pedir(app, "POST", "/p/casa/comando", JSONObject().put("id", id).put("acao", acao), tempo = 20_000)
            val o = JSONObject(String(dados, Charsets.UTF_8))
            if (code != 200) throw IllegalStateException(o.optString("detail", "erro $code"))
            o
        }) { r -> r.onSuccess { lerCasa(it) }.onFailure { casaEstado.value = motivo(it) } }
    }

    fun confirmarPendente(context: Context, sim: Boolean, resposta: (String) -> Unit) {
        val id = confirmar.value ?: return
        confirmar.value = null
        if (!sim) { resposta("Cancelado no computador."); return }
        val app = context.applicationContext
        emSegundoPlano({
            val (code, dados) = pedir(app, "POST", "/p/confirmar", JSONObject().put("id", id))
            val o = JSONObject(String(dados, Charsets.UTF_8))
            if (code != 200) throw IllegalStateException(o.optString("detail", "erro $code"))
            o.optString("resposta", "Feito.")
        }) { r -> resposta(r.getOrElse { motivo(it) }) }
    }

    // ------------------------------------------------------------ avisos do computador
    fun agendarAvisos(context: Context) {
        val req = PeriodicWorkRequestBuilder<AvisosWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("avisos_pc", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Busca avisos novos no canal e mostra como notificação. Também atualiza o endereço do PC. */
    fun buscarAvisos(context: Context): Int {
        val app = context.applicationContext
        val p = pareamento(app) ?: return 0
        val desde = prefs(app).getString("ultimo_aviso", null) ?: "1h"
        val n = processarAvisos(app, lerCanal(p, desde))
        informarPresenca(app)
        return n
    }

    /** Mostra os avisos (também os que chegam na hora pelo Vigia da casa) e guarda até onde já leu. */
    @Synchronized
    fun processarAvisos(context: Context, msgs: List<Ponte.Mensagem>): Int {
        val app = context.applicationContext
        val pr = prefs(app)
        val visto = pr.getString("ultimo_aviso", null)
        Ponte.ultimoEndereco(msgs)?.let { endereco = it }
        val ja = pr.getStringSet("avisos_mostrados", emptySet()) ?: emptySet()
        val eu = origem(app)
        val novos = msgs.filter { it.tipo == "aviso" && it.id !in ja && it.dados.optString("origem") != eu }
        novos.forEach { m ->
            val titulo = m.dados.optString("titulo", "JARVIS")
            val texto = m.dados.optString("texto")
            notificar(app, titulo, texto, m.id.hashCode(), m.dados.optString("acao"))
            main.post { avisos.add(0, "$titulo: $texto"); while (avisos.size > 20) avisos.removeAt(avisos.lastIndex) }
        }
        val ed = pr.edit()
        msgs.lastOrNull()?.let { if (it.id != visto) ed.putString("ultimo_aviso", it.id) }
        if (novos.isNotEmpty()) ed.putStringSet("avisos_mostrados", (ja + novos.map { it.id }).toList().takeLast(60).toSet())
        ed.apply()
        return novos.size
    }

    /**
     * Conta ao computador se o celular está em casa: manda o endereço público da internet (o mesmo do
     * computador = Wi-Fi de casa). O tablet fica em casa, então não conta. Roda fora da tela principal.
     */
    fun informarPresenca(context: Context): Boolean {
        val app = context.applicationContext
        if (pareamento(app) == null || app.resources.configuration.smallestScreenWidthDp >= 600) return false
        val ip = runCatching { String(abrir("https://api.ipify.org", tempo = 10_000).second).trim() }.getOrDefault("")
        if (!ip.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) return false
        val (code, dados) = runCatching { pedir(app, "POST", "/p/presenca", JSONObject().put("ip", ip), tempo = 20_000) }.getOrNull() ?: return false
        if (code != 200) return false
        runCatching {
            val o = JSONObject(String(dados, Charsets.UTF_8))
            val emCasa = if (o.isNull("em_casa")) null else o.optBoolean("em_casa")
            main.post { presenca.value = o.optString("texto"); emCasaWifi.value = emCasa; emCasaWifiEm = System.currentTimeMillis(); ModoCasa.verificar(app, forcar = true) }
        }
        return true
    }

    /** Identificação deste aparelho nos avisos (para não mostrar a ele mesmo o aviso que ele mandou). */
    fun origem(context: Context): String {
        val pr = prefs(context.applicationContext)
        return pr.getString("origem", null) ?: java.util.UUID.randomUUID().toString().take(12).also { pr.edit().putString("origem", it).apply() }
    }

    /** Manda ao computador o registro de diagnóstico deste aparelho (escuta, conversa, voz), para achar defeitos. */
    @Volatile private var enviandoDiag = false
    fun enviarDiagnostico(context: Context) {
        val app = context.applicationContext
        if (pareamento(app) == null || enviandoDiag) return
        val linhas = JarvisDiagnostics.novosEventos()
        if (linhas.isEmpty()) return
        enviandoDiag = true
        val aparelho = (if (app.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "celular") +
            " ${android.os.Build.MODEL} · JARVIS ${BuildConfig.VERSION_NAME}"
        io.execute {
            try {
                val arr = org.json.JSONArray(); linhas.forEach { arr.put(it) }
                val (code, _) = pedir(app, "POST", "/p/diagnostico", JSONObject().put("aparelho", aparelho).put("linhas", arr), tempo = 20_000)
                if (code == 200) JarvisDiagnostics.marcarEnviados(linhas.size)
            } catch (_: Exception) {
            } finally { enviandoDiag = false }
        }
    }

    /** Manda um aviso ao proprietário pelo computador (chega no celular dele e aparece no computador). */
    fun avisarDono(context: Context, titulo: String, texto: String) {
        val app = context.applicationContext
        if (pareamento(app) == null) return
        io.execute {
            runCatching { pedir(app, "POST", "/p/avisar", JSONObject().put("titulo", titulo).put("texto", texto).put("origem", origem(app)), tempo = 20_000) }
        }
    }

    fun informarPresencaAgora(context: Context) = io.execute { runCatching { informarPresenca(context) } }

    val presenca = mutableStateOf("")
    /** O computador disse que o celular está no Wi-Fi de casa (null = sem notícia). */
    val emCasaWifi = mutableStateOf<Boolean?>(null)
    /** Quando o computador respondeu por último (a resposta vale só alguns minutos). */
    @Volatile var emCasaWifiEm = 0L

    /** Fluxo do canal ao vivo (Vigia da casa): cada linha que chega vira aviso na hora. */
    fun escutarCanal(context: Context, parar: () -> Boolean) {
        val app = context.applicationContext
        val p = pareamento(app) ?: return
        val desde = prefs(app).getString("ultimo_aviso", null) ?: "10m"
        val c = URL("$NTFY/${p.canal}/json?since=${URLEncoder.encode(desde, "UTF-8")}").openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 90_000
        c.setRequestProperty("User-Agent", "JARVIS-Android")
        try {
            c.inputStream.bufferedReader().useLines { linhas ->
                for (linha in linhas) {
                    if (parar()) break
                    val msgs = runCatching { Ponte.lerCanal(p.chave, linha) }.getOrDefault(emptyList())
                    if (msgs.isNotEmpty()) processarAvisos(app, msgs)
                }
            }
        } finally { c.disconnect() }
    }

    fun buscarAvisosAgora(context: Context) {
        if (!conectado(context)) return
        io.execute { runCatching { buscarAvisos(context) } }
    }

    private fun notificar(context: Context, titulo: String, texto: String, id: Int, acao: String = "") {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CANAL_AVISOS) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL_AVISOS, "Avisos do computador", NotificationManager.IMPORTANCE_HIGH))
        }
        val abrir = PendingIntent.getActivity(context, 7, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CANAL_AVISOS)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(titulo.ifBlank { "JARVIS" }).setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setAutoCancel(true).setContentIntent(abrir)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .apply {
                if (acao == "apagar_luzes") {
                    val apagar = PendingIntent.getBroadcast(context, id, Intent(context, CasaAcaoReceiver::class.java)
                        .putExtra("acao", "apagar_luzes").putExtra("notif", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    addAction(android.R.drawable.ic_lock_power_off, "APAGAR AS LUZES", apagar)
                }
            }.build()
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }
}

/** Trabalho periódico do Android que busca os avisos do computador mesmo com o JARVIS fechado. */
class AvisosWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching { PcBridge.buscarAvisos(applicationContext) }
        .fold({ Result.success() }, { Result.retry() })
}
