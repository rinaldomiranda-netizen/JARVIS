package br.com.jarvis.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cofre do JARVIS no celular. A chave do Gemini é cifrada com uma chave AES que fica presa no
 * Android Keystore (não sai do aparelho). No arquivo do app só fica o texto cifrado.
 * A chave nunca volta para a tela: o app só sabe dizer se ela existe.
 */
object SecretStore {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "jarvis_cofre_v1"
    private const val PREFS = "jarvis_cofre"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun save(context: Context, name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs(context).edit()
            .putString("$name.iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("$name.data", Base64.encodeToString(data, Base64.NO_WRAP))
            .apply()
    }

    /** Uso interno: só o cliente do Gemini lê a chave, para colocar no cabeçalho do pedido. */
    internal fun read(context: Context, name: String): String? = runCatching {
        val p = prefs(context)
        val iv = Base64.decode(p.getString("$name.iv", null) ?: return null, Base64.NO_WRAP)
        val data = Base64.decode(p.getString("$name.data", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    fun has(context: Context, name: String): Boolean = prefs(context).contains("$name.data")

    /** Para o diagnóstico: diz se o cofre consegue abrir o segredo, sem devolver o valor. */
    fun canOpen(context: Context, name: String): Boolean = (read(context, name)?.length ?: 0) >= 20

    fun delete(context: Context, name: String) {
        prefs(context).edit().remove("$name.iv").remove("$name.data").apply()
    }
}
