package br.com.jarvis.assistant.core

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Protocolo da ponte celular ↔ computador, sem nada de Android (testável no computador).
 *
 * - O QR Code do computador traz a chave secreta (256 bits), o canal de avisos e o nome do PC.
 * - O endereço do computador chega cifrado (AES-256-GCM) pelo canal; só quem tem a chave lê.
 * - Cada pedido leva hora, número único e assinatura HMAC-SHA256, conferidos no computador.
 */
object Ponte {
    const val PREFIXO = "JARVIS-PONTE:"
    private val AAD = "jarvis-ponte".toByteArray()
    private val random = SecureRandom()

    data class Pareamento(val chave: ByteArray, val canal: String, val id: String, val nome: String) {
        fun guardar(): String = JSONObject().put("k", Base64.getEncoder().encodeToString(chave)).put("t", canal)
            .put("id", id).put("n", nome).toString()

        override fun equals(other: Any?) = other is Pareamento && other.canal == canal && other.chave.contentEquals(chave)
        override fun hashCode() = canal.hashCode()

        companion object {
            fun ler(json: String?): Pareamento? = runCatching {
                val o = JSONObject(json ?: return null)
                val k = Base64.getDecoder().decode(o.getString("k"))
                if (k.size != 32) null else Pareamento(k, o.getString("t"), o.optString("id"), o.optString("n", "Computador"))
            }.getOrNull()
        }
    }

    /** Lê o texto do QR Code. Devolve null se não for um QR do JARVIS do computador. */
    fun lerQr(texto: String): Pareamento? {
        val t = texto.trim()
        if (!t.startsWith(PREFIXO)) return null
        return runCatching {
            var b64 = t.removePrefix(PREFIXO)
            while (b64.length % 4 != 0) b64 += "="
            val o = JSONObject(String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8))
            val k = Base64.getDecoder().decode(o.getString("k"))
            val canal = o.getString("t")
            if (k.size != 32 || !canal.matches(Regex("jarvis-[0-9a-f]{24}"))) null
            else Pareamento(k, canal, o.optString("id"), o.optString("n", "Computador"))
        }.getOrNull()
    }

    data class Cabecalhos(val ts: String, val nonce: String, val sig: String)

    fun sha256Hex(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun assinatura(chave: ByteArray, metodo: String, caminho: String, ts: String, nonce: String, corpo: ByteArray): String {
        val base = listOf(metodo.uppercase(), caminho, ts, nonce, sha256Hex(corpo)).joinToString("\n")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(chave, "HmacSHA256"))
        return mac.doFinal(base.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun assinar(chave: ByteArray, metodo: String, caminho: String, corpo: ByteArray, agoraMs: Long = System.currentTimeMillis()): Cabecalhos {
        val n = ByteArray(16).also { random.nextBytes(it) }
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(n)
        val ts = agoraMs.toString()
        return Cabecalhos(ts, nonce, assinatura(chave, metodo, caminho, ts, nonce, corpo))
    }

    fun decifrar(chave: ByteArray, texto: String): JSONObject? = runCatching {
        val bruto = Base64.getDecoder().decode(texto.trim())
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(chave, "AES"), GCMParameterSpec(128, bruto, 0, 12))
        c.updateAAD(AAD)
        JSONObject(String(c.doFinal(bruto, 12, bruto.size - 12), Charsets.UTF_8))
    }.getOrNull()

    fun cifrar(chave: ByteArray, dados: JSONObject): String {
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(chave, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(AAD)
        return Base64.getEncoder().encodeToString(nonce + c.doFinal(dados.toString().toByteArray(Charsets.UTF_8)))
    }

    data class Mensagem(val id: String, val tempo: Long, val tipo: String, val dados: JSONObject)

    /** Lê as linhas do canal (formato JSON do ntfy: uma mensagem por linha) e devolve só as que abrem com a chave. */
    fun lerCanal(chave: ByteArray, linhas: String): List<Mensagem> = linhas.lineSequence().mapNotNull { linha ->
        runCatching {
            val o = JSONObject(linha)
            if (o.optString("event") != "message") return@runCatching null
            val d = decifrar(chave, o.optString("message")) ?: return@runCatching null
            Mensagem(o.optString("id"), o.optLong("time"), d.optString("tipo"), d)
        }.getOrNull()
    }.toList()

    /** Todos os endereços publicados, do mais novo para o mais antigo (sem repetir). */
    fun enderecos(msgs: List<Mensagem>): List<String> = msgs.filter { it.tipo == "endereco" }.sortedByDescending { it.tempo }
        .mapNotNull { it.dados.optString("url").takeIf { u -> u.matches(Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")) } }.distinct()

    /** Endereço mais recente do computador (o túnel muda quando o PC reinicia). */
    fun ultimoEndereco(msgs: List<Mensagem>): String? = msgs.filter { it.tipo == "endereco" }
        .maxByOrNull { it.tempo }?.dados?.optString("url")?.takeIf { it.matches(Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")) }

    private val ORDEM = Regex("^(?:jarvis[,!.]?\\s+)?(?:no|pro|para o|ao)\\s+(?:meu\\s+)?(?:computador|pc|notebook)[,:]?\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val ORDEM_FIM = Regex("^(?:jarvis[,!.]?\\s+)?(.+?)\\s+(?:no|do)\\s+(?:meu\\s+)?(?:computador|pc|notebook)$", RegexOption.IGNORE_CASE)

    /** "Jarvis, no computador abre o RMD Móveis" → "abre o RMD Móveis". Null se não é para o computador. */
    fun ordemParaComputador(fala: String): String? {
        val t = fala.trim().trimEnd('.', '!', '?')
        ORDEM.find(t)?.let { return it.groupValues[1].trim().takeIf { s -> s.length >= 2 } }
        ORDEM_FIM.find(t)?.let { return it.groupValues[1].trim().takeIf { s -> s.length >= 2 } }
        return null
    }

    private val CASA_VERBO = Regex("\\b(acend\\w*|apag\\w*|lig(a|ar|ue|uem)|deslig\\w*)\\b")
    private val CASA_COISA = Regex("\\b(luz|luzes|l[aâ]mpadas?|abajur|tomadas?|ventilador(es)?)\\b")
    private val CASA_CONSULTA = Regex("\\b(o que|quais|qual|tem|ficou|alguma|algum|ainda)\\b.*\\bacess?[ao]s?\\b")

    /** "Apaga as luzes", "acende a luz da sala", "o que está aceso?" → vai para a casa (pelo computador). */
    fun falaDeCasa(fala: String): Boolean {
        val t = java.text.Normalizer.normalize(fala.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        if (Regex("\\b(lanterna|flash|tela|celular|telefone|wi-?fi|bluetooth)\\b").containsMatchIn(t)) return false
        if (CASA_CONSULTA.containsMatchIn(t) && Regex("\\bacess?[ao]s?\\b").containsMatchIn(t)) return true
        return CASA_VERBO.containsMatchIn(t) && (CASA_COISA.containsMatchIn(t) || Regex("\\b(casa toda|toda a casa|da casa)\\b").containsMatchIn(t))
    }
}
