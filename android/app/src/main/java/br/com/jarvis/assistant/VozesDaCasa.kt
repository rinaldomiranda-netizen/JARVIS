package br.com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.Autorizacao
import br.com.jarvis.assistant.core.Autorizacao.Papel
import br.com.jarvis.assistant.core.Autorizacao.Pessoa
import br.com.jarvis.assistant.core.VozDigital
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Vozes da casa: quem está falando com o JARVIS.
 *
 * - Cadastro: o proprietário grava 5 frases; depois pode cadastrar a família (cada um com tratamento e permissão).
 * - Na escuta, o JARVIS guarda o áudio da frase, compara com as vozes cadastradas e decide o tratamento
 *   ("senhor", "senhora", o nome) e o que essa pessoa pode fazer.
 * - Voz desconhecida: conversa e luzes da casa; o resto fica bloqueado, com aviso ao proprietário.
 * - Liberação manual: a senha do Desenvolvedor libera tudo por 10 minutos (para quando a voz do dono não for reconhecida).
 *
 * A identificação é aproximada (não é biometria de segurança).
 */
object VozesDaCasa {
    private const val PREFS = "jarvis_vozes"
    private const val LIBERACAO_MS = 10 * 60_000L
    private const val VISITA_MS = 5 * 60_000L
    private const val MESMA_PESSOA_MS = 2 * 60_000L

    val pessoas = mutableStateListOf<Pessoa>()
    val ligado = mutableStateOf(false)
    /** O que o painel mostra: "Rinaldo (proprietário)", "Voz não reconhecida (senhora)"… */
    val falando = mutableStateOf("")
    val liberadoAte = mutableStateOf(0L)
    /** Este aparelho consegue entregar o áudio da escuta para a identificação? null = ainda não sabemos. */
    val escutaComAudio = mutableStateOf<Boolean?>(null)

    private var carregado = false

    // Quem falou por último (para respostas curtas como "sim").
    private var ultimaPessoa: Pessoa? = null
    private var ultimaVez = 0L
    // Visitante desconhecido em andamento.
    private var visitaTratamento: String? = null
    private var visitaGenero = VozDigital.Genero.INCERTA
    private var visitaVez = 0L
    /** Frase guardada enquanto o JARVIS pergunta "a senhora é mulher ou homem?". */
    var aguardandoTratamento: String? = null
        private set
    private var ultimoAvisoDono = 0L

    fun carregar(context: Context) {
        if (carregado) return
        val p = prefs(context)
        pessoas.clear()
        pessoas.addAll(Autorizacao.deJson(p.getString("pessoas", "[]")))
        ligado.value = p.getBoolean("ligado", true)
        escutaComAudio.value = if (p.contains("escuta_audio")) p.getBoolean("escuta_audio", false) else null
        carregado = true
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun salvar(context: Context) {
        prefs(context).edit().putString("pessoas", Autorizacao.paraJson(pessoas)).putBoolean("ligado", ligado.value).apply()
    }

    fun dono(): Pessoa? = pessoas.firstOrNull { it.papel == Papel.PROPRIETARIO && it.perfil.isNotBlank() }
    fun nomeDono(): String = dono()?.nome?.ifBlank { null } ?: "Rinaldo"

    /** A trava só vale depois que o proprietário gravou a voz dele e com a chave ligada. */
    fun ativo(context: Context): Boolean { carregar(context); return ligado.value && dono() != null }

    fun ligar(context: Context, on: Boolean) { carregar(context); ligado.value = on; salvar(context) }

    fun liberado(): Boolean = System.currentTimeMillis() < liberadoAte.value

    /** Senha do Desenvolvedor (a mesma da área Desenvolvedor RMD) libera tudo por 10 minutos. */
    fun liberarComSenha(context: Context, senha: String): Boolean {
        if (!JarvisSettings.checkPassword(context, senha)) return false
        liberadoAte.value = System.currentTimeMillis() + LIBERACAO_MS
        ultimaPessoa = dono(); ultimaVez = System.currentTimeMillis()
        falando.value = "${nomeDono()} (liberado pela senha)"
        return true
    }

    /** O proprietário (ou morador com acesso completo) falou há menos de 10 minutos. */
    fun donoRecente(): Boolean = ultimaPessoa?.let { it.papel == Papel.PROPRIETARIO || it.papel == Papel.MORADOR_TUDO } == true &&
        System.currentTimeMillis() - ultimaVez < 10 * 60_000L

    /** Tablet travado: só a casa (luzes) e a conversa ficam livres. */
    fun travado(context: Context): Boolean =
        ativo(context) && context.resources.configuration.smallestScreenWidthDp >= 600 && !liberado() && !donoRecente()

    /** Mexer nas vozes cadastradas pede o dono (voz reconhecida há pouco ou a senha), depois do primeiro cadastro. */
    fun vozesTravadas(context: Context): Boolean { carregar(context); return dono() != null && !liberado() && !donoRecente() }

    fun travar() { liberadoAte.value = 0L; ultimaPessoa = null; ultimaVez = 0L }

    // ------------------------------------------------------------------ cadastro
    fun salvarPessoa(context: Context, nome: String, tratamento: String, papel: Papel, amostras: List<VozDigital.Amostra>, id: String? = null): String? {
        carregar(context)
        val perfil = VozDigital.perfil(amostras) ?: return "Não consegui ouvir bem a voz. Grave de novo, num lugar mais silencioso, falando perto do aparelho."
        if (papel == Papel.PROPRIETARIO) rebaixarOutrosDonos(id)
        val nova = Pessoa(id ?: UUID.randomUUID().toString().take(8), nome.trim(), tratamento, papel, VozDigital.guardar(perfil))
        val i = pessoas.indexOfFirst { it.id == nova.id }
        if (i >= 0) pessoas[i] = nova else pessoas.add(nova)
        salvar(context)
        return null
    }

    fun mudarPessoa(context: Context, id: String, nome: String, tratamento: String, papel: Papel) {
        carregar(context)
        if (papel == Papel.PROPRIETARIO) rebaixarOutrosDonos(id)
        val i = pessoas.indexOfFirst { it.id == id }
        if (i >= 0) pessoas[i] = pessoas[i].copy(nome = nome.trim(), tratamento = tratamento, papel = papel)
        salvar(context)
    }

    /** Só existe um proprietário: o anterior passa a morador com acesso completo. */
    private fun rebaixarOutrosDonos(id: String?) {
        for (i in pessoas.indices) if (pessoas[i].papel == Papel.PROPRIETARIO && pessoas[i].id != id) pessoas[i] = pessoas[i].copy(papel = Papel.MORADOR_TUDO)
    }

    fun apagarPessoa(context: Context, id: String) {
        carregar(context)
        pessoas.removeAll { it.id == id }
        salvar(context)
    }

    // ------------------------------------------------------------------ quem falou
    sealed class Quem {
        abstract val tratamento: String
        abstract val papel: Papel?
        data class Conhecido(val pessoa: Pessoa) : Quem() {
            override val tratamento get() = pessoa.comoChamar()
            override val papel: Papel get() = pessoa.papel
        }
        data class Desconhecido(override val tratamento: String, val genero: VozDigital.Genero, val confirmado: Boolean) : Quem() {
            override val papel: Papel? get() = null
        }
        object Livre : Quem() {   // trava desligada, aparelho sem áudio ou liberado pela senha
            override val tratamento get() = JarvisSettings.brain.value.title.ifBlank { "senhor" }
            override val papel get() = Papel.PROPRIETARIO
        }
    }

    /** Última frase ouvida pela escuta (preenchida pelo [JarvisListener]). */
    @Volatile var ultimaAmostra: VozDigital.Amostra? = null

    /**
     * Decide quem disse a frase. [falada] = veio do microfone; digitada no tablet conta como alguém da casa
     * sem voz (só luzes, salvo liberação); digitada no celular conta como o dono (o celular é dele).
     */
    fun quem(context: Context, falada: Boolean): Quem {
        if (!ativo(context) || liberado()) return Quem.Livre
        val agora = System.currentTimeMillis()
        if (!falada) {
            val tablet = context.resources.configuration.smallestScreenWidthDp >= 600
            if (!tablet) return Quem.Livre
            val dono = ultimaPessoa?.takeIf { agora - ultimaVez < 10 * 60_000L && (it.papel == Papel.PROPRIETARIO || it.papel == Papel.MORADOR_TUDO) }
            return dono?.let { Quem.Conhecido(it) } ?: Quem.Desconhecido(visitaTratamento ?: "senhor", visitaGenero, visitaTratamento != null)
        }
        val amostra = ultimaAmostra.also { ultimaAmostra = null }
        if (amostra == null && escutaComAudio.value != true) return Quem.Livre   // aparelho não entrega o áudio
        val perfis = pessoas.map { VozDigital.ler(it.perfil) }
        val validos = perfis.withIndex().filter { it.value != null }
        val idx = amostra?.let { a -> VozDigital.identificar(a, validos.map { it.value!! })?.let { validos[it].index } }
        if (idx != null) {
            val p = pessoas[idx]
            ultimaPessoa = p; ultimaVez = agora
            visitaTratamento = null; visitaVez = 0
            falando.value = "${p.nome.ifBlank { p.comoChamar() }} (${if (p.papel == Papel.PROPRIETARIO) "proprietário" else "família"})"
            return Quem.Conhecido(p)
        }
        // Frase curta demais para reconhecer ("sim", "apaga"): vale quem falou há pouco.
        if (amostra == null || !amostra.valida) {
            ultimaPessoa?.takeIf { agora - ultimaVez < MESMA_PESSOA_MS }?.let { ultimaVez = agora; return Quem.Conhecido(it) }
        }
        if (agora - visitaVez > VISITA_MS) { visitaTratamento = null; visitaGenero = VozDigital.Genero.INCERTA }
        if (amostra != null && amostra.valida) {
            val g = VozDigital.genero(amostra.tom)
            if (g != VozDigital.Genero.INCERTA) visitaGenero = g
        }
        visitaVez = agora
        ultimaPessoa = null
        val trat = visitaTratamento ?: "senhor"
        falando.value = "Voz não reconhecida (${visitaTratamento ?: if (visitaGenero == VozDigital.Genero.FEMININA) "parece feminina" else "senhor"})"
        return Quem.Desconhecido(trat, visitaGenero, visitaTratamento != null)
    }

    fun guardarPergunta(texto: String) { aguardandoTratamento = texto }

    /** Resposta à pergunta do tratamento. Devolve a frase guardada (para seguir com o pedido) ou null se não entendeu. */
    fun responderTratamento(resposta: String): Pair<String, String>? {
        val t = Autorizacao.tratamentoDaResposta(resposta) ?: return null
        visitaTratamento = t
        visitaVez = System.currentTimeMillis()
        val pendente = aguardandoTratamento.orEmpty()
        aguardandoTratamento = null
        falando.value = "Voz não reconhecida ($t)"
        return t to pendente
    }

    fun esquecerPergunta() { aguardandoTratamento = null }

    /** Avisa o proprietário (pelo computador, que manda ao celular dele). No máximo um aviso a cada 2 minutos. */
    fun avisarDono(context: Context, tratamento: String, pedido: String) {
        val agora = System.currentTimeMillis()
        if (agora - ultimoAvisoDono < 2 * 60_000L) return
        ultimoAvisoDono = agora
        val aparelho = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "celular"
        val quem = if (tratamento == "senhora") "Uma senhora" else "Uma pessoa"
        PcBridge.avisarDono(context, "Voz não autorizada no $aparelho", "$quem com voz não reconhecida pediu: “${pedido.take(120)}”. Bloqueei; só as luzes estão liberadas.")
    }

    // ------------------------------------------------------------------ áudio da escuta
    /**
     * Captura do áudio junto com o reconhecimento de voz. No Android 13 ou mais novo, o próprio JARVIS abre o
     * microfone e entrega o som ao reconhecedor (assim os dois usam o mesmo áudio). Se o reconhecedor do
     * aparelho não aceitar, a escuta volta ao modo normal e a identificação fica indisponível neste aparelho.
     */
    class Captura(private val gravador: AudioRecord, private val escrita: ParcelFileDescriptor, val leitura: ParcelFileDescriptor) {
        private val buffer = java.io.ByteArrayOutputStream()
        @Volatile private var parar = false
        private val thread = Thread {
            val bloco = ShortArray(800)
            val bytes = ByteArray(1600)
            FileOutputStream(escrita.fileDescriptor).use { out ->
                try {
                    gravador.startRecording()
                    while (!parar) {
                        val n = gravador.read(bloco, 0, bloco.size)
                        if (n <= 0) continue
                        for (i in 0 until n) { bytes[2 * i] = (bloco[i].toInt() and 0xff).toByte(); bytes[2 * i + 1] = (bloco[i].toInt() shr 8).toByte() }
                        synchronized(buffer) { if (buffer.size() < VozDigital.TAXA * 2 * 12) buffer.write(bytes, 0, 2 * n) }
                        runCatching { out.write(bytes, 0, 2 * n) }.onFailure { parar = true }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { gravador.stop() }
                    runCatching { gravador.release() }
                    runCatching { escrita.close() }
                }
            }
        }.apply { isDaemon = true; name = "jarvis-voz"; start() }

        /** Para a captura e devolve a análise da frase. */
        fun terminar(): VozDigital.Amostra? {
            parar = true
            runCatching { thread.join(600) }
            runCatching { leitura.close() }
            val b = synchronized(buffer) { buffer.toByteArray() }
            if (b.size < 3200) return null
            val pcm = ShortArray(b.size / 2) { ((b[2 * it + 1].toInt() shl 8) or (b[2 * it].toInt() and 0xff)).toShort() }
            if (pcm.all { it.toInt() == 0 }) return null
            return VozDigital.analisar(pcm)
        }

        fun cancelar() { parar = true; runCatching { leitura.close() } }
    }

    /** Liga a captura junto da escuta, se o aparelho e a trava permitirem. Coloca o áudio no [intent]. */
    @SuppressLint("MissingPermission")
    fun iniciarCaptura(context: Context, intent: Intent): Captura? {
        if (!ativo(context) || Build.VERSION.SDK_INT < 33 || escutaComAudio.value == false) return null
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            val min = AudioRecord.getMinBufferSize(VozDigital.TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VozDigital.TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16_000))
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return null }
            val (ler, escrever) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ler)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VozDigital.TAXA)
            Captura(rec, escrever, ler)
        }.getOrNull()
    }

    private var falhasComAudio = 0
    private var sucessosComAudio = 0

    /** A escuta com áudio próprio deu resultado: este aparelho aceita a identificação. */
    fun escutaFuncionou(context: Context) {
        sucessosComAudio++
        falhasComAudio = 0
        if (escutaComAudio.value != true) { escutaComAudio.value = true; prefs(context).edit().putBoolean("escuta_audio", true).apply() }
    }

    /** A escuta com áudio próprio falhou sem ouvir nada. Depois de 3 falhas seguidas sem nenhum sucesso, desiste. */
    fun escutaFalhou(context: Context) {
        if (sucessosComAudio > 0 || escutaComAudio.value == true) return
        falhasComAudio++
        if (falhasComAudio >= 2) { escutaComAudio.value = false; prefs(context).edit().putBoolean("escuta_audio", false).apply() }
    }

    fun tentarDeNovoComAudio(context: Context) {
        falhasComAudio = 0; sucessosComAudio = 0
        escutaComAudio.value = null
        prefs(context).edit().remove("escuta_audio").apply()
    }

    // ------------------------------------------------------------------ gravação do cadastro
    private val gravacao = Executors.newSingleThreadExecutor()

    /** Grava [segundos] do microfone (o JARVIS solta o microfone antes) e devolve a análise da frase. */
    @SuppressLint("MissingPermission")
    fun gravarFrase(context: Context, segundos: Double = 4.0, nivel: (Float) -> Unit = {}, fim: (VozDigital.Amostra?) -> Unit) {
        val app = context.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { main.post { fim(null) }; return }
        gravacao.execute {
            val r = runCatching {
                val min = AudioRecord.getMinBufferSize(VozDigital.TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VozDigital.TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16_000))
                if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); null } else {
                    val total = (VozDigital.TAXA * segundos).toInt()
                    val pcm = ShortArray(total)
                    var lidos = 0
                    rec.startRecording()
                    while (lidos < total) {
                        val n = rec.read(pcm, lidos, minOf(800, total - lidos))
                        if (n <= 0) break
                        var pico = 0
                        for (i in lidos until lidos + n) pico = maxOf(pico, kotlin.math.abs(pcm[i].toInt()))
                        val v = (pico / 12000f).coerceIn(0f, 1f)
                        main.post { nivel(v) }
                        lidos += n
                    }
                    rec.stop(); rec.release()
                    VozDigital.analisar(pcm, lidos)
                }
            }.getOrNull()
            main.post { fim(r) }
        }
    }

    /** Testa uma frase gravada contra as vozes cadastradas (botão "Testar reconhecimento"). */
    fun testar(amostra: VozDigital.Amostra?): String {
        if (amostra == null || !amostra.valida) return "Não ouvi voz suficiente. Fale uma frase completa, perto do aparelho."
        val validos = pessoas.mapNotNull { p -> VozDigital.ler(p.perfil)?.let { p to it } }
        val idx = VozDigital.identificar(amostra, validos.map { it.second })
        val g = when (VozDigital.genero(amostra.tom)) {
            VozDigital.Genero.MASCULINA -> "voz masculina"
            VozDigital.Genero.FEMININA -> "voz feminina"
            VozDigital.Genero.INCERTA -> "voz de tom intermediário"
        }
        return if (idx != null) "Reconheci: ${validos[idx].first.nome.ifBlank { validos[idx].first.comoChamar() }} ($g, tom ${amostra.tom.toInt()} Hz)."
        else "Não reconheci essa voz ($g, tom ${amostra.tom.toInt()} Hz)."
    }

    val FRASES = listOf(
        "Jarvis, acende a luz da sala, por favor.",
        "Bom dia, Jarvis. Como está o tempo hoje em Aracaju?",
        "Abre o computador e mostra a minha agenda.",
        "Jarvis, desliga todas as luzes da casa.",
        "Um, dois, três, quatro, cinco, seis, sete, oito, nove, dez."
    )
}
