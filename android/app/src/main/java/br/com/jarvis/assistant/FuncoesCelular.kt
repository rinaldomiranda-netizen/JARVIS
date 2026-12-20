package br.com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf

/**
 * Funções do próprio celular que o JARVIS liga e desliga por voz, sem precisar da acessibilidade:
 * lanterna, volume e os painéis de Wi-Fi e Bluetooth (o Android não deixa app nenhum ligar o Wi-Fi sozinho
 * desde o Android 10: abre o painel para um toque).
 */
object FuncoesCelular {
    val lanternaLigada = mutableStateOf(false)
    private var callbackRegistrado = false

    private fun cameraComFlash(cm: CameraManager): String? = cm.cameraIdList.firstOrNull { id ->
        val c = cm.getCameraCharacteristics(id)
        c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
            c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    } ?: cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }

    fun temLanterna(context: Context): Boolean = runCatching {
        cameraComFlash(context.getSystemService(CameraManager::class.java)) != null
    }.getOrDefault(false)

    fun lanterna(context: Context, ligar: Boolean): CommandResult {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return CommandResult(false, "Não encontrei a câmera deste celular.")
        return try {
            val id = cameraComFlash(cm) ?: return CommandResult(false, "Este aparelho não tem lanterna (flash).")
            if (!callbackRegistrado) {
                cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == id) lanternaLigada.value = enabled }
                }, null)
                callbackRegistrado = true
            }
            cm.setTorchMode(id, ligar)
            lanternaLigada.value = ligar
            JarvisSession.record(if (ligar) "Lanterna ligada" else "Lanterna desligada", true)
            CommandResult(true, if (ligar) "Lanterna ligada." else "Lanterna desligada.")
        } catch (e: Exception) {
            // Câmera em uso por outro app (ou pela câmera do JARVIS) bloqueia a lanterna.
            JarvisSession.record("Lanterna: ${e.message}", false)
            CommandResult(false, "Não consegui ${if (ligar) "ligar" else "desligar"} a lanterna: a câmera está em uso por outro aplicativo. Feche a câmera e peça de novo.")
        }
    }

    fun volume(context: Context, direcao: Int): CommandResult {
        val am = context.getSystemService(AudioManager::class.java) ?: return CommandResult(false, "Não consegui mexer no volume.")
        return try {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direcao, AudioManager.FLAG_SHOW_UI)
            val atual = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val pct = atual * 100 / max
            val msg = when (direcao) {
                AudioManager.ADJUST_MUTE -> "Som silenciado."
                AudioManager.ADJUST_RAISE -> "Volume em $pct por cento."
                else -> "Volume em $pct por cento."
            }
            JarvisSession.record(msg.removeSuffix("."), true)
            CommandResult(true, msg)
        } catch (e: SecurityException) {
            CommandResult(false, "O modo Não perturbe não deixa mudar o volume agora.")
        }
    }

    fun painel(context: Context, wifi: Boolean): CommandResult {
        val acao = when {
            wifi && Build.VERSION.SDK_INT >= 29 -> Settings.Panel.ACTION_WIFI
            wifi -> Settings.ACTION_WIFI_SETTINGS
            else -> Settings.ACTION_BLUETOOTH_SETTINGS
        }
        return try {
            context.startActivity(Intent(acao).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            JarvisSession.record(if (wifi) "Painel do Wi-Fi aberto" else "Bluetooth aberto", true)
            CommandResult(true, if (wifi) "Abri o Wi-Fi: toque na chave para ligar ou desligar. O Android não deixa nenhum aplicativo fazer isso sozinho."
                else "Abri o Bluetooth: toque na chave para ligar ou desligar.")
        } catch (e: Exception) {
            CommandResult(false, "Não consegui abrir as configurações de ${if (wifi) "Wi-Fi" else "Bluetooth"}.")
        }
    }
}
