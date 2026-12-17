package br.com.jarvis.assistant.core

import org.json.JSONObject
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

/**
 * Arquivo de versão publicado junto com os instaladores:
 * {"versao":"0.3.0","android":{"versionCode":3,"versao":"0.3.0","url":"https://…/JARVIS.apk","sha256":"…"},
 *  "windows":{"url":"https://…/JARVIS-Desktop.zip","sha256":"…"},"notas":"…"}
 */
data class UpdateManifest(val versionCode: Int, val versionName: String, val url: String, val sha256: String, val notes: String) {
    fun isNewerThan(currentVersionCode: Int) = versionCode > currentVersionCode

    companion object {
        private val SHA = Regex("^[0-9a-f]{64}$")

        /** Lê a parte do Android. Devolve null se o arquivo não for confiável (sem https, sem SHA-256…). */
        fun parseAndroid(json: String): UpdateManifest? = runCatching {
            val root = JSONObject(json)
            val android = root.getJSONObject("android")
            val code = android.getInt("versionCode")
            val url = android.getString("url").trim()
            val sha = android.getString("sha256").trim().lowercase()
            if (code <= 0 || !isSafeUrl(url) || !SHA.matches(sha)) return null
            UpdateManifest(code, android.optString("versao", root.optString("versao", "")), url, sha, root.optString("notas", "").take(500))
        }.getOrNull()

        fun isSafeUrl(url: String): Boolean = runCatching {
            val uri = URI(url)
            uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.host.contains('.') && uri.userInfo == null
        }.getOrDefault(false)

        fun sha256(input: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
