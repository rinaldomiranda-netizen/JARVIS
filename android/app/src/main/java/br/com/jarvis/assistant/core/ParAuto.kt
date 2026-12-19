package br.com.jarvis.assistant.core

import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Emparelhamento automático com o computador (mesmo protocolo do pareamento.py do JARVIS Desktop).
 *
 * Aparelho e computador na mesma rede saem pelo mesmo endereço público e se encontram num canal do ntfy
 * derivado dele. Trocam chaves ECDH P-256, mostram o mesmo código de 6 dígitos e, só depois que a pessoa
 * toca em PERMITIR no computador, a chave da ponte chega cifrada com AES-256-GCM.
 */
object ParAuto {
    private val AAD = "jarvis-par".toByteArray()
    private val random = SecureRandom()

    fun canal(ip: String): String = "jarvis-par-" + hex(sha256("jarvis-rmd|${ip.trim()}".toByteArray())).take(24)

    fun codigo(pubPc: ByteArray, pubAparelho: ByteArray): String {
        val d = sha256(pubPc + pubAparelho)
        val n = ((d[0].toLong() and 0xff) shl 24) or ((d[1].toLong() and 0xff) shl 16) or ((d[2].toLong() and 0xff) shl 8) or (d[3].toLong() and 0xff)
        return "%06d".format(n % 1_000_000)
    }

    fun novaChave(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    fun novoRid(): String = ByteArray(8).also { random.nextBytes(it) }.let(::hex)

    fun pedido(rid: String, pub: ByteArray, nome: String): String = JSONObject().put("j", "par").put("tipo", "pedido").put("rid", rid)
        .put("pub", Base64.getEncoder().encodeToString(pub)).put("nome", nome.take(40)).toString()

    fun segredo(privada: PrivateKey, pubPc: ByteArray): ByteArray {
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubPc))
        val ka = KeyAgreement.getInstance("ECDH").apply { init(privada); doPhase(pub, true) }
        return sha256(ka.generateSecret() + AAD)
    }

    fun abrir(chave: ByteArray, texto: String): JSONObject {
        val b = Base64.getDecoder().decode(texto.trim())
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(chave, "AES"), GCMParameterSpec(128, b, 0, 12))
        c.updateAAD(AAD)
        return JSONObject(String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8))
    }

    /** A chave da ponte entregue pelo computador vira o mesmo pareamento que o QR Code daria. */
    fun pareamento(carga: JSONObject): Ponte.Pareamento? = runCatching {
        val k = Base64.getDecoder().decode(carga.getString("k"))
        val t = carga.getString("t")
        if (k.size != 32 || !t.matches(Regex("jarvis-[0-9a-f]{24}"))) null
        else Ponte.Pareamento(k, t, carga.optString("id"), carga.optString("n", "Computador"))
    }.getOrNull()

    /** Uma linha do ntfy (formato json) com mensagem do emparelhamento para este pedido; null se não for. */
    fun ler(linha: String, rid: String): JSONObject? = runCatching {
        val o = JSONObject(linha)
        if (o.optString("event") != "message") return@runCatching null
        val m = JSONObject(o.optString("message"))
        if (m.optString("j") != "par" || m.optString("rid") != rid || m.optString("tipo") == "pedido") null else m
    }.getOrNull()

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
