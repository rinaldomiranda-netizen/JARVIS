package br.com.jarvis.assistant

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat

/**
 * Tela Diagnóstico: mostra, sem nunca exibir a chave, se a inteligência e a voz estão
 * funcionando de verdade, e qual foi o último erro técnico.
 */
@Composable
fun DiagnosticScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    var refresh by remember { mutableIntStateOf(0) }
    var chatTest by remember { mutableStateOf("") }
    var contextTest by remember { mutableStateOf("") }

    @Composable
    fun Line(title: String, value: String, tag: String, level: JarvisDiagnostics.Level) {
        val color: Color = when (level) {
            JarvisDiagnostics.Level.OK -> p.ok
            JarvisDiagnostics.Level.WARN -> p.warn
            JarvisDiagnostics.Level.BAD -> p.bad
            JarvisDiagnostics.Level.UNKNOWN -> p.soft
        }
        Text(title, color = p.text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(value, Modifier.testTag(tag), color = color, style = MaterialTheme.typography.bodyMedium)
    }

    refresh.let { _ ->
        val configured = JarvisSettings.geminiConfigured.value
        // Só confere se o cofre abre a chave; o valor nunca sai desta função.
        val vaultOk = configured && SecretStore.canOpen(context, JarvisSettings.GEMINI_SECRET)
        val brain = JarvisSettings.brain.value
        val voice = JarvisSettings.voice.value
        val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val sttOk = JarvisVoice.isAvailable(context)

        SectionLabel("INTELIGÊNCIA")
        JCard {
            Line("Inteligência configurada",
                if (configured) "Sim: há uma chave do Gemini guardada." else "Não: falta a chave do Gemini (Desenvolvedor RMD). Sem ela não há conversa livre nem voz do Gemini.",
                "diag_ai", if (configured) JarvisDiagnostics.Level.OK else JarvisDiagnostics.Level.BAD)
            Line("Chave reconhecida pelo cofre seguro",
                when {
                    !configured -> "Nenhuma chave no cofre."
                    vaultOk -> "Sim: o cofre do Android abriu a chave (ela não é mostrada)."
                    else -> "Não: a chave existe, mas o cofre não conseguiu abri-la. Guarde a chave de novo."
                }, "diag_vault", if (vaultOk) JarvisDiagnostics.Level.OK else JarvisDiagnostics.Level.BAD)
            val chat = JarvisDiagnostics.chat.value
            Line("Conectividade com o Gemini", chat.text, "diag_chat", chat.level)
            Line("Modelo de conversação", brain.model, "diag_model", JarvisDiagnostics.Level.UNKNOWN)
            BigButton("Testar conversa", "btn_diag_test_chat", enabled = configured) {
                chatTest = "Testando…"; JarvisBrain.test(context) { chatTest = it }
            }
            if (chatTest.isNotEmpty()) Text(chatTest, Modifier.testTag("txt_diag_chat_test"), color = if (chatTest.startsWith("✓")) p.ok else p.soft)
            BigButton("Testar memória da conversa", "btn_diag_test_context", enabled = configured, outlined = true) {
                contextTest = "Testando…"; JarvisBrain.contextTest(context) { contextTest = it }
            }
            if (contextTest.isNotEmpty()) Text(contextTest, Modifier.testTag("txt_diag_context_test"), color = if (contextTest.startsWith("✓")) p.ok else p.soft)
        }

        SectionLabel("VOZ")
        JCard {
            Line("Modelo de voz", brain.ttsModel, "diag_tts_model", JarvisDiagnostics.Level.UNKNOWN)
            Line("Voz selecionada",
                if (voice.startsWith("gemini:")) "Gemini · ${voice.removePrefix("gemini:")} (masculina)" else "Voz do Android (${voice.removePrefix("sistema").removePrefix(":").ifEmpty { "padrão" }}), escolhida nos Ajustes",
                "diag_voice", if (voice.startsWith("gemini:")) JarvisDiagnostics.Level.OK else JarvisDiagnostics.Level.WARN)
            val v = JarvisDiagnostics.voice.value
            Line("Síntese de voz principal (Gemini)", v.text, "diag_tts", v.level)
            Line("Última voz que falou", JarvisSpeaker.lastEngine.value, "diag_tts_engine", JarvisDiagnostics.Level.UNKNOWN)
            Line("Voz do Android (reserva)",
                (if (JarvisSettings.systemVoiceFallback.value) "Reserva ligada. " else "Reserva desligada: se o Gemini falhar, o JARVIS avisa e não troca de voz. ") + JarvisSpeaker.status.value,
                "diag_tts_system", JarvisDiagnostics.Level.UNKNOWN)
            BigButton("Testar voz", "btn_diag_test_voice", outlined = true) {
                JarvisSpeaker.speak(context, "Teste de voz do JARVIS. Esta é a voz selecionada.", force = true)
            }
        }

        SectionLabel("RECONHECIMENTO DE FALA")
        JCard {
            Line("Microfone",
                if (micOk) "Permissão concedida." else "Sem permissão de microfone.",
                "diag_mic", if (micOk) JarvisDiagnostics.Level.OK else JarvisDiagnostics.Level.BAD)
            Line("Serviço de reconhecimento",
                if (sttOk) "Disponível. Escuta contínua: ${JarvisListener.state.value.label}. Botão falar: ${JarvisVoice.state.value.label}." else "Este aparelho não informou serviço de reconhecimento de voz.",
                "diag_stt", if (sttOk) JarvisDiagnostics.Level.OK else JarvisDiagnostics.Level.BAD)
            val heard = JarvisListener.heard.value
            if (heard.isNotBlank()) BodyText("Última frase ouvida: $heard")
        }

        SectionLabel("ÚLTIMO ERRO TÉCNICO")
        JCard {
            Text(JarvisDiagnostics.lastError.value, Modifier.testTag("diag_error"), color = p.soft, style = MaterialTheme.typography.bodySmall)
            BodyText("A chave nunca aparece aqui nem nos registros do aparelho.")
            BigButton("Atualizar", "btn_diag_refresh", outlined = true) { refresh++ }
        }
    }
}
