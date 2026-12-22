package br.com.jarvis.assistant

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.AppMatcher
import br.com.jarvis.assistant.core.RouteBuilder
import br.com.jarvis.assistant.core.SessionState

data class CommandResult(val success: Boolean, val message: String)

/**
 * Executa comandos falados ou digitados usando somente ações reais do Android:
 * serviço de acessibilidade, intents de aplicativos, GPS e OCR local.
 */
class CommandExecutor(context: Context) {
    private val context: Context = context.applicationContext

    companion object {
        val lastCommand = mutableStateOf("Nenhum comando executado.")
        val lastResponse = mutableStateOf("")
    }

    /** Recebe as alternativas do reconhecimento de voz e usa a primeira que for um comando conhecido. */
    fun executeSpoken(alternatives: List<String>, speak: Boolean, onResult: (CommandResult) -> Unit) {
        val chosen = alternatives.firstOrNull { VoiceCommandParser.parse(it).command != VoiceCommand.UNKNOWN }
            ?: alternatives.firstOrNull().orEmpty()
        executeText(chosen, speak, onResult)
    }

    fun executeText(text: String, speak: Boolean, onResult: (CommandResult) -> Unit) {
        lastCommand.value = text
        execute(VoiceCommandParser.parse(text), speak, spokenText = text, onResult = onResult)
    }

    fun execute(parsed: ParsedCommand, speak: Boolean = false, spokenText: String? = null, onResult: (CommandResult) -> Unit) {
        val finish: (CommandResult) -> Unit = { result ->
            lastResponse.value = result.message
            JarvisVoice.message.value = result.message
            if (speak) JarvisSpeaker.speak(context, result.message)
            onResult(result)
        }
        val alwaysAllowed = parsed.command in setOf(VoiceCommand.HELP, VoiceCommand.RESUME_SESSION, VoiceCommand.END_SESSION, VoiceCommand.UNKNOWN)
        // Pedido feito pelo dono, falando ou digitando no JARVIS: a sessão começa sozinha.
        // Pausada continua pausada até ele dizer "retomar" (foi ele quem pausou).
        if (!alwaysAllowed && JarvisSession.state.value == SessionState.INACTIVE) JarvisSession.start()
        if (!alwaysAllowed && JarvisSession.state.value == SessionState.PAUSED) {
            finish(CommandResult(false, "A sessão está pausada. Diga \"retomar\" ou toque em Retomar."))
            return
        }
        val service = JarvisAccessibilityService.instance
        if (service == null && parsed.command in ControleCelular.precisamDoServico) ControleCelular.mostrarGuia()
        val needsService = "Para isso eu preciso do controle do celular ligado. Abri a tela Controle do celular: toque em LIGAR CONTROLE DO CELULAR e siga os passos."

        when (parsed.command) {
            VoiceCommand.UNKNOWN -> {
                val heard = spokenText?.takeIf { it.isNotBlank() }?.let { " \"$it\"" } ?: ""
                JarvisSession.record("Comando não reconhecido$heard", false)
                finish(CommandResult(false, "Não reconheci o comando$heard. Diga \"ajuda\" para ouvir os comandos disponíveis."))
            }
            VoiceCommand.HELP -> finish(CommandResult(true, "Comandos disponíveis: " + VoiceCommandParser.supportedPhrases.joinToString("; ") + "."))
            VoiceCommand.PAUSE_SESSION -> { JarvisSession.pause(); finish(CommandResult(true, "Sessão pausada.")) }
            VoiceCommand.RESUME_SESSION -> {
                if (JarvisSession.state.value == SessionState.INACTIVE) { JarvisSession.start(); finish(CommandResult(true, "Sessão iniciada. Pode mandar, senhor.")) }
                else if (JarvisSession.state.value == SessionState.PAUSED) { JarvisSession.resume(); finish(CommandResult(true, "Sessão retomada.")) }
                else finish(CommandResult(false, if (JarvisSession.isActive) "A sessão já está ativa." else "Não há sessão pausada para retomar."))
            }
            VoiceCommand.END_SESSION -> { JarvisSession.end(context); finish(CommandResult(true, "Sessão encerrada. Leituras apagadas da memória.")) }

            VoiceCommand.OPEN_SETTINGS -> finish(launch(Intent(Settings.ACTION_SETTINGS), "Abrindo configurações.", "Não consegui abrir as configurações."))
            VoiceCommand.OPEN_BROWSER -> finish(launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")), "Abrindo navegador.", "Não encontrei um navegador disponível."))
            VoiceCommand.OPEN_MAPS -> finish(launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")), "Abrindo mapas.", "Não encontrei um aplicativo de mapas neste aparelho."))
            VoiceCommand.OPEN_CALCULATOR -> {
                val direct = launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR), "Abrindo calculadora.", "")
                finish(if (direct.success) direct else openApp("calculadora"))
            }
            VoiceCommand.OPEN_APP -> finish(openApp(parsed.argument.orEmpty()))
            VoiceCommand.SWITCH_APP -> finish(switchApp())
            VoiceCommand.WHICH_APP -> {
                val pkg = JarvisSession.activeAppPackage.value
                finish(if (pkg == null) CommandResult(false, "Ainda não identifiquei o aplicativo em primeiro plano nesta sessão.")
                else CommandResult(true, "O aplicativo em primeiro plano é ${AppCatalog.label(context, pkg)}."))
            }

            VoiceCommand.BACK -> finish(if (service == null) CommandResult(false, needsService) else result(service.goBack(), "Voltando.", "Não consegui voltar."))
            VoiceCommand.HOME -> finish(if (service == null) CommandResult(false, needsService) else result(service.goHome(), "Indo para a tela inicial.", "Não consegui abrir a tela inicial."))
            VoiceCommand.RECENTS -> finish(if (service == null) CommandResult(false, needsService) else result(service.openRecents(), "Abrindo aplicativos recentes.", "Não consegui abrir os recentes."))
            VoiceCommand.SCROLL_UP, VoiceCommand.SCROLL_DOWN -> {
                if (service == null) finish(CommandResult(false, needsService))
                else {
                    val up = parsed.command == VoiceCommand.SCROLL_UP
                    val ok = service.scrollScreen(up)
                    finish(result(ok, if (up) "Rolando para cima." else "Rolando para baixo.", "Não consegui rolar a tela."))
                }
            }
            VoiceCommand.READ_SCREEN -> {
                if (service == null) finish(CommandResult(false, needsService))
                else {
                    val reading = service.readScreen()
                    val preview = reading.elements.take(6).joinToString("; ") { "${it.role.label} ${it.label}" }
                    finish(CommandResult(!reading.isEmpty, reading.summary() + if (preview.isNotBlank()) " Itens: $preview." else ""))
                }
            }
            VoiceCommand.READ_SCREEN_OCR -> ocr(service, finish)
            VoiceCommand.TAP_TEXT -> {
                val label = parsed.argument.orEmpty()
                finish(if (service == null) CommandResult(false, needsService)
                else result(service.clickByLabel(label), "Tocando em $label.", "Não encontrei \"$label\" na tela atual."))
            }
            VoiceCommand.TYPE_TEXT -> {
                val value = parsed.argument.orEmpty()
                finish(if (service == null) CommandResult(false, needsService)
                else result(service.typeIntoFocusedField(value), "Texto digitado.", "Não consegui digitar. Toque em um campo de texto que não seja de senha."))
            }
            VoiceCommand.MY_LOCATION -> LocationController.request(context) { status ->
                JarvisSession.record("Localização: ${status.kind.label}", status.hasPosition)
                finish(CommandResult(status.hasPosition, status.message))
            }
            VoiceCommand.ROUTE_TO -> finish(parsed.argument.orEmpty().takeIf { it.isNotBlank() }
                ?.let { d -> NavegacaoGps.iniciar(context, d)?.let { CommandResult(true, it) } } ?: openRoute(parsed.argument.orEmpty()))
            VoiceCommand.CAMERA_ON -> {
                JarvisSession.cameraOn.value = true
                finish(CommandResult(true, "Câmera solicitada. A prévia aparece na tela do JARVIS enquanto ele estiver aberto."))
            }
            VoiceCommand.CAMERA_OFF -> {
                JarvisSession.cameraOn.value = false
                finish(CommandResult(true, "Câmera desligada."))
            }
            VoiceCommand.TAKE_PHOTO -> {
                // A câmera do próprio JARVIS: abre, conta 3, 2, 1, tira a foto e salva na galeria.
                FotoJarvis.pedir(context, frente = parsed.argument == "frente")
                finish(CommandResult(true, if (parsed.argument == "frente") "Câmera da frente. Sorria, senhor: foto em três segundos." else "Abrindo a câmera. Foto em três segundos."))
            }
            VoiceCommand.OPEN_CAMERA -> {
                val r = launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "Abrindo a câmera do celular.", "")
                finish(if (r.success) r else { FotoJarvis.pedir(context, frente = false, automatica = false); CommandResult(true, "Abrindo a câmera do JARVIS.") })
            }
            VoiceCommand.FLASH_ON, VoiceCommand.FLASH_OFF -> finish(FuncoesCelular.lanterna(context, parsed.command == VoiceCommand.FLASH_ON))
            VoiceCommand.VOLUME_UP -> finish(FuncoesCelular.volume(context, android.media.AudioManager.ADJUST_RAISE))
            VoiceCommand.VOLUME_DOWN -> finish(FuncoesCelular.volume(context, android.media.AudioManager.ADJUST_LOWER))
            VoiceCommand.VOLUME_MUTE -> finish(FuncoesCelular.volume(context, android.media.AudioManager.ADJUST_MUTE))
            VoiceCommand.OPEN_WIFI -> finish(FuncoesCelular.painel(context, wifi = true))
            VoiceCommand.OPEN_BLUETOOTH -> finish(FuncoesCelular.painel(context, wifi = false))
            VoiceCommand.RECORD_VIDEO -> finish(launch(Intent(android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA),
                "Abrindo a câmera de vídeo. Toque no botão vermelho para gravar.", "Não encontrei a câmera de vídeo neste aparelho."))
        }
    }

    private fun result(ok: Boolean, success: String, failure: String) = CommandResult(ok, if (ok) success else failure)

    private fun launch(intent: Intent, success: String, failure: String): CommandResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            JarvisSession.record(success.removeSuffix("."), true)
            CommandResult(true, success)
        } catch (_: ActivityNotFoundException) {
            if (failure.isNotBlank()) JarvisSession.record(failure.removeSuffix("."), false)
            CommandResult(false, failure)
        } catch (e: Exception) {
            CommandResult(false, "Falha ao abrir: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun openApp(name: String): CommandResult {
        if (name.isBlank()) return CommandResult(false, "Diga o nome do aplicativo que devo abrir.")
        val app = AppMatcher.bestMatch(name, AppCatalog.load(context))
            ?: return CommandResult(false, "Não encontrei o aplicativo \"$name\" instalado neste aparelho.").also {
                JarvisSession.record("Aplicativo \"$name\" não encontrado", false)
            }
        val ok = AppCatalog.launch(context, app.packageName)
        JarvisSession.record(if (ok) "Aplicativo ${app.label} aberto" else "Falha ao abrir ${app.label}", ok)
        return result(ok, "Abrindo ${app.label}.", "Não consegui abrir ${app.label}.")
    }

    fun switchApp(): CommandResult {
        val current = JarvisSession.activeAppPackage.value
        val previous = JarvisSession.recentPackages.firstOrNull { it != current && it != context.packageName }
            ?: JarvisSession.recentPackages.firstOrNull { it != current }
            ?: return CommandResult(false, "Ainda não há outro aplicativo usado nesta sessão para alternar.")
        val ok = AppCatalog.launch(context, previous)
        val label = AppCatalog.label(context, previous)
        JarvisSession.record(if (ok) "Alternado para $label" else "Falha ao alternar para $label", ok)
        return result(ok, "Alternando para $label.", "Não consegui alternar para $label.")
    }

    fun openRoute(destination: String, preferGoogle: Boolean = true): CommandResult {
        if (destination.isBlank()) return CommandResult(false, "Diga ou digite o destino da rota.")
        val tries = mutableListOf<Intent>()
        if (preferGoogle) tries += Intent(Intent.ACTION_VIEW, Uri.parse(RouteBuilder.googleNavigation(destination))).setPackage("com.google.android.apps.maps")
        tries += Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(RouteBuilder.genericGeo(destination))), "Abrir rota com")
        val status = LocationController.status.value
        tries += Intent(Intent.ACTION_VIEW, Uri.parse(RouteBuilder.webDirections(destination,
            if (status.hasPosition) status.latitude else null, if (status.hasPosition) status.longitude else null)))
        for (intent in tries) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                // O seletor do Android só é usado se existir algum app de mapas para geo:.
                if (intent.action == Intent.ACTION_CHOOSER) {
                    val target = Intent(Intent.ACTION_VIEW, Uri.parse(RouteBuilder.genericGeo(destination)))
                    if (target.resolveActivity(context.packageManager) == null) continue
                }
                context.startActivity(intent)
                JarvisSession.record("Rota para \"$destination\" enviada ao aplicativo de mapas", true)
                return CommandResult(true, "Abrindo rota para $destination.")
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: Exception) {
                continue
            }
        }
        JarvisSession.record("Nenhum aplicativo de mapas ou navegador abriu a rota", false)
        return CommandResult(false, "Não encontrei aplicativo de mapas nem navegador para abrir a rota.")
    }

    private fun ocr(service: JarvisAccessibilityService?, finish: (CommandResult) -> Unit) {
        val done: (Boolean, String) -> Unit = { ok, text ->
            service?.setOverlayHidden(false)
            val shown = if (ok && text.isBlank()) "O OCR não encontrou texto legível na tela." else text
            if (ok) JarvisSession.ocrResult.value = shown.take(4000)
            JarvisSession.record(if (ok) "OCR da tela concluído (${text.length} caracteres)" else "OCR falhou: $text", ok && text.isNotBlank())
            finish(CommandResult(ok && text.isNotBlank(), if (ok) "Texto reconhecido: ${shown.take(600)}" else text))
        }
        when {
            ScreenCaptureService.active.value -> {
                service?.setOverlayHidden(true)
                ScreenCaptureService.captureText(onResult = done)
            }
            service != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R -> service.ocrScreen(done)
            else -> finish(CommandResult(false, "Para OCR da tela, autorize a captura de tela no JARVIS ou ative o serviço de acessibilidade (Android 11+)."))
        }
    }
}
