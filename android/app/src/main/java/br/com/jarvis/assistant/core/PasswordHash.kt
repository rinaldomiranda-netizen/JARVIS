package br.com.jarvis.assistant.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Senha da área Desenvolvedor RMD. Só o resumo (PBKDF2) é guardado, nunca a senha.
 * Sem senha guardada vale a senha inicial, que nunca aparece na tela.
 */
object PasswordHash {
    const val INITIAL = "1234"
    const val ITERATIONS = 120_000

    data class Stored(val salt: String, val hash: String, val iterations: Int)

    fun create(password: String, iterations: Int = ITERATIONS, random: SecureRandom = SecureRandom()): Stored {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        return Stored(b64(salt), b64(derive(password, salt, iterations)), iterations)
    }

    fun verify(password: String, stored: Stored?): Boolean {
        if (stored == null) return MessageDigest.isEqual(password.toByteArray(), INITIAL.toByteArray())
        val salt = runCatching { Base64.getDecoder().decode(stored.salt) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(stored.hash) }.getOrNull() ?: return false
        return MessageDigest.isEqual(derive(password, salt, stored.iterations), expected)
    }

    /** Regras para a nova senha: de 4 a 64 caracteres. */
    fun problemWith(newPassword: String): String? = when {
        newPassword.length < 4 -> "A nova senha precisa ter pelo menos 4 caracteres."
        newPassword.length > 64 -> "A nova senha pode ter no máximo 64 caracteres."
        else -> null
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}

/** Limita tentativas erradas: 5 erros seguidos bloqueiam por 60 segundos. */
class LoginGuard(private val maxFailures: Int = 5, private val lockMs: Long = 60_000, private val now: () -> Long = { System.currentTimeMillis() }) {
    private var failures = 0
    private var lockedUntil = 0L

    fun secondsLocked(): Long = ((lockedUntil - now()).coerceAtLeast(0) + 999) / 1000

    fun failed() {
        failures++
        if (failures >= maxFailures) { lockedUntil = now() + lockMs; failures = 0 }
    }

    fun succeeded() { failures = 0; lockedUntil = 0 }
}
