package br.com.jarvis.assistant

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.delay

/** Tela "Computador": conectar pelo QR Code, ver a tela do PC, tocar, digitar, dar ordens e receber avisos. */
@Composable
fun ComputerScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    var codigo by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var ordem by remember { mutableStateOf("") }
    var texto by remember { mutableStateOf("") }
    var aoVivo by remember { mutableStateOf(false) }
    var conectado by remember { mutableStateOf(PcBridge.conectado(context)) }
    var autoPasso by remember { mutableStateOf("") }
    var autoCodigo by remember { mutableStateOf("") }
    var autoRodando by remember { mutableStateOf(false) }

    LaunchedEffect(conectado) { if (conectado) { PcBridge.procurar(context); PcBridge.buscarAvisosAgora(context); PcBridge.agendarAvisos(context) } }
    LaunchedEffect(aoVivo) {
        while (aoVivo) { PcBridge.atualizarTela(context); delay(1500) }
    }
    DisposableEffect(Unit) { onDispose { aoVivo = false } }

    val falar = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val dito = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!dito.isNullOrBlank()) {
            ordem = dito
            PcBridge.ordem(context, dito) { res -> msg = res.getOrElse { it.message ?: "Falhou." }; JarvisSpeaker.speak(context, msg) }
        }
    }

    fun lerQr() {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(context, opts).startScan()
            .addOnSuccessListener { b ->
                val ok = PcBridge.parear(context, b.rawValue.orEmpty())
                msg = if (ok) "Conectado! Procurando o computador…" else "Esse QR Code não é do JARVIS do computador."
                conectado = ok
            }
            .addOnFailureListener { msg = "Não consegui abrir o leitor de QR Code: ${it.message}. Use o código abaixo." }
    }

    if (!conectado) {
        JCard {
            Text("Conectar automático", color = p.text, fontWeight = FontWeight.Bold)
            BodyText("Com este aparelho no mesmo Wi-Fi do computador e o JARVIS aberto lá, toque abaixo. No computador aparece um pedido com um código: se for o mesmo daqui, toque em PERMITIR.")
            BigButton(if (autoRodando) "PROCURANDO O COMPUTADOR…" else "CONECTAR AUTOMÁTICO", "btn_pc_auto", enabled = !autoRodando) {
                autoRodando = true; autoCodigo = ""; autoPasso = "Começando…"
                PcBridge.parearAutomatico(context, passo = { autoPasso = it }, codigo = { autoCodigo = it }) { ok, texto ->
                    autoRodando = false; autoPasso = texto
                    if (ok) { conectado = true; JarvisSpeaker.speak(context, "Conectado ao computador, senhor.") }
                }
            }
            if (autoCodigo.isNotBlank()) Text(autoCodigo.chunked(3).joinToString(" "), Modifier.testTag("txt_pc_auto_code"),
                color = p.primary, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            if (autoPasso.isNotBlank()) Text(autoPasso, Modifier.testTag("txt_pc_auto"), color = p.text, style = MaterialTheme.typography.bodySmall)
        }
        SectionLabel("OU PELO QR CODE")
        JCard {
            BodyText("1. No computador, abra o JARVIS › botão CELULAR › MOSTRAR QR CODE.")
            BodyText("2. Aqui, toque em LER QR CODE e aponte para a tela do computador.")
            BodyText("Depois disso funciona em casa e fora de casa, pela internet, com tudo cifrado. Celular e tablet podem ficar conectados juntos.")
            BigButton("LER QR CODE DO COMPUTADOR", "btn_pc_qr") { lerQr() }
            OutlinedTextField(codigo, { codigo = it.trim() }, Modifier.fillMaxWidth().testTag("input_pc_code"),
                label = { Text("Ou cole o código do computador") }, singleLine = true)
            BigButton("CONECTAR COM O CÓDIGO", "btn_pc_code", enabled = codigo.startsWith("JARVIS-PONTE:"), outlined = true) {
                val ok = PcBridge.parear(context, codigo)
                msg = if (ok) "Conectado! Procurando o computador…" else "Código inválido."
                conectado = ok
            }
            if (msg.isNotBlank()) BodyText(msg, soft = false)
        }
        return
    }

    val estado = PcBridge.estado.value
    JCard {
        Text(PcBridge.nome.value.ifBlank { "Computador" }, color = p.text, fontWeight = FontWeight.Bold)
        Text(estado.label, Modifier.testTag("txt_pc_state"), color = if (estado == PcBridge.Estado.ONLINE) p.ok else p.soft,
            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        if (PcBridge.erro.value.isNotBlank() && estado != PcBridge.Estado.ONLINE) BodyText(PcBridge.erro.value)
        BigButton("PROCURAR O COMPUTADOR", "btn_pc_find", outlined = true) { PcBridge.procurar(context) }
    }

    SectionLabel("CASA")
    LaunchedEffect(estado) { if (estado == PcBridge.Estado.ONLINE) PcBridge.atualizarCasa(context) }
    JCard {
        BodyText("Luzes da sua casa, pela central ligada ao computador. Por voz: “apaga as luzes”, “acende a luz da sala”, “o que está aceso?”.")
        if (PcBridge.casaEstado.value.isNotBlank()) Text(PcBridge.casaEstado.value, Modifier.testTag("txt_casa_state"), color = p.text,
            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        PcBridge.casa.forEach { luz ->
            BigButton((if (luz.ligado) "💡 " else "○ ") + luz.nome.uppercase() + if (!luz.disponivel) " · SEM RESPOSTA" else if (luz.ligado) " · ACESA" else " · APAGADA",
                "btn_casa_" + luz.id.substringAfterLast('_'), enabled = luz.disponivel, outlined = !luz.ligado) {
                PcBridge.comandarCasa(context, luz.id, "alternar")
            }
        }
        if (PcBridge.casa.isNotEmpty()) {
            BigButton("ACENDER TODAS", "btn_casa_on", outlined = true) { PcBridge.comandarCasa(context, "todas", "ligar") }
            BigButton("APAGAR TODAS", "btn_casa_off", outlined = true) { PcBridge.comandarCasa(context, "todas", "desligar") }
        }
        BigButton("ATUALIZAR A CASA", "btn_casa_refresh", outlined = true) { PcBridge.atualizarCasa(context) }
    }

    // Tablet com voz não autorizada: daqui para baixo é só do proprietário.
    if (VozesDaCasa.liberadoAte.value >= 0 && VozesDaCasa.travado(context)) {
        SectionLabel("COMPUTADOR")
        LiberarComSenha("Função exclusiva do proprietário", "As luzes acima estão liberadas. O resto do computador é só do proprietário: ele fala com o JARVIS antes ou digita a senha.")
        return
    }

    SectionLabel("ORDEM PARA O COMPUTADOR")
    JCard {
        BodyText("Fale ou escreva. Ex.: “abre o RMD Móveis”, “pesquisa previsão do tempo”, “abre a pasta Downloads”. Na conversa, diga: “Jarvis, no computador …”.")
        OutlinedTextField(ordem, { ordem = it }, Modifier.fillMaxWidth().testTag("input_pc_order"), label = { Text("O que o computador deve fazer?") })
        BigButton("MANDAR ORDEM", "btn_pc_order", enabled = ordem.isNotBlank()) {
            msg = "Enviando…"
            PcBridge.ordem(context, ordem) { res -> msg = res.getOrElse { it.message ?: "Falhou." } }
        }
        BigButton("FALAR A ORDEM", "btn_pc_speak", outlined = true) {
            runCatching {
                falar.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR").putExtra(RecognizerIntent.EXTRA_PROMPT, "Ordem para o computador"))
            }.onFailure { msg = "O reconhecimento de voz não está disponível neste celular." }
        }
        if (msg.isNotBlank()) BodyText(msg, soft = false)
        PcBridge.confirmar.value?.let {
            BigButton("CONFIRMAR NO COMPUTADOR", "btn_pc_yes") { PcBridge.confirmarPendente(context, true) { r -> msg = r } }
            BigButton("CANCELAR", "btn_pc_no", outlined = true) { PcBridge.confirmarPendente(context, false) { r -> msg = r } }
        }
    }

    SectionLabel("MODO CASA")
    JCard {
        var msgCasa by remember { mutableStateOf("") }
        BodyText("Em casa, o painel do JARVIS mostra os botões das luzes. No celular ele liga sozinho quando você chega (até uns 20 metros da casa gravada, ou no Wi-Fi de casa). No tablet fica sempre ligado.")
        ToggleRow("Modo Casa", ModoCasa.situacao.value.ifBlank { null }, ModoCasa.ligado.value, "toggle_modo_casa") { ModoCasa.ligar(context, it) }
        if (!ModoCasa.ehTablet(context)) {
            BodyText(if (ModoCasa.casaGravada.value) "Localização da casa: gravada." else "Localização da casa: ainda não gravada (grava sozinho na primeira vez no Wi-Fi de casa).", soft = false)
            BigButton("GRAVAR ESTA LOCALIZAÇÃO COMO CASA", "btn_casa_gravar") {
                if (!LocationController.hasPermission(context)) env.request(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
                else { msgCasa = "Buscando a posição…"; ModoCasa.gravarAqui(context) { msgCasa = it } }
            }
            if (ModoCasa.casaGravada.value) BigButton("ESQUECER A LOCALIZAÇÃO DA CASA", "btn_casa_esquecer", outlined = true) { ModoCasa.esquecerCasa(context); msgCasa = "Localização esquecida." }
            if (msgCasa.isNotBlank()) BodyText(msgCasa, Modifier.testTag("txt_casa_gravar"), soft = false)
        }
    }

    SectionLabel("VIGIA DA CASA")
    JCard {
        val grande = context.resources.configuration.smallestScreenWidthDp >= 600
        if (grande) {
            BodyText("O vigia roda no celular que sai com você. Este aparelho (tablet) fica em casa e não conta como presença.")
        } else {
            ToggleRow("Vigia da casa", "Avisa na hora se você sair com luz acesa, ou se uma luz acender com você fora, com o botão APAGAR AS LUZES.",
                VigiaCasa.ligado.value, "toggle_vigia_casa") { VigiaCasa.ligar(context, it) }
            Text("Você: " + PcBridge.presenca.value.ifBlank { "ainda sem notícia (o computador precisa estar ligado)" },
                Modifier.testTag("txt_presenca"), color = p.soft, style = MaterialTheme.typography.bodySmall)
            BodyText("Em casa = o celular no Wi-Fi de casa. Só este celular conta: outras pessoas da casa não aparecem.")
        }
    }

    SectionLabel("TELA DO COMPUTADOR")
    JCard {
        ToggleRow("Ver a tela ao vivo", "Atualiza sozinha enquanto esta tela estiver aberta.", aoVivo, "toggle_pc_live") { aoVivo = it }
        BigButton("ATUALIZAR A IMAGEM", "btn_pc_screen", outlined = true) { PcBridge.atualizarTela(context) }
        PcBridge.tela.value?.let { bmp ->
            BodyText("Toque = clique · dois toques = clique duplo · segurar = clique direito")
            Image(bmp.asImageBitmap(), "Tela do computador",
                Modifier.fillMaxWidth().aspectRatio(bmp.width.toFloat() / bmp.height).clip(RoundedCornerShape(10.dp))
                    .border(1.dp, p.primary, RoundedCornerShape(10.dp)).testTag("img_pc_screen")
                    .pointerInput(bmp) {
                        detectTapGestures(
                            onTap = { o -> PcBridge.clicar(context, o.x / size.width, o.y / size.height) },
                            onDoubleTap = { o -> PcBridge.clicar(context, o.x / size.width, o.y / size.height, cliques = 2) },
                            onLongPress = { o -> PcBridge.clicar(context, o.x / size.width, o.y / size.height, botao = "right") })
                    }, contentScale = ContentScale.Fit)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { BigButton("▲ ROLAR", "btn_pc_up", outlined = true) { PcBridge.rolar(context, 5) } }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { BigButton("▼ ROLAR", "btn_pc_down", outlined = true) { PcBridge.rolar(context, -5) } }
        }
    }

    SectionLabel("TECLADO DO COMPUTADOR")
    JCard {
        OutlinedTextField(texto, { texto = it.take(2000) }, Modifier.fillMaxWidth().testTag("input_pc_text"), label = { Text("Texto para digitar no computador") })
        BigButton("DIGITAR NO COMPUTADOR", "btn_pc_type", enabled = texto.isNotEmpty()) { PcBridge.digitar(context, texto); texto = "" }
        ButtonColumn(listOf(
            Triple("Enter", "k_enter", true), Triple("Apagar", "k_backspace", true), Triple("Esc", "k_esc", true),
            Triple("Copiar (Ctrl+C)", "k_copy", true), Triple("Colar (Ctrl+V)", "k_paste", true),
            Triple("Alternar janela (Alt+Tab)", "k_alttab", true), Triple("Mostrar a área de trabalho", "k_desk", true)
        )) { tag ->
            when (tag) {
                "k_enter" -> PcBridge.tecla(context, listOf("enter"), "Enter")
                "k_backspace" -> PcBridge.tecla(context, listOf("backspace"), "Apagar")
                "k_esc" -> PcBridge.tecla(context, listOf("esc"), "Esc")
                "k_copy" -> PcBridge.tecla(context, listOf("ctrl", "c"), "Copiar")
                "k_paste" -> PcBridge.tecla(context, listOf("ctrl", "v"), "Colar")
                "k_alttab" -> PcBridge.tecla(context, listOf("alt", "tab"), "Alternar janela")
                "k_desk" -> PcBridge.tecla(context, listOf("win", "d"), "Área de trabalho")
            }
        }
    }

    SectionLabel("AVISOS DO COMPUTADOR")
    JCard {
        BodyText("Chegam como notificação no celular. Com o JARVIS aberto chegam na hora; com ele fechado, o Android confere a cada 15 minutos.")
        if (!env.granted(android.Manifest.permission.POST_NOTIFICATIONS) && android.os.Build.VERSION.SDK_INT >= 33) {
            BigButton("PERMITIR NOTIFICAÇÕES", "btn_pc_notif", outlined = true) { env.request(android.Manifest.permission.POST_NOTIFICATIONS) }
        }
        BigButton("BUSCAR AVISOS AGORA", "btn_pc_alerts", outlined = true) { PcBridge.buscarAvisosAgora(context) }
        if (PcBridge.avisos.isEmpty()) BodyText("Nenhum aviso ainda.")
        PcBridge.avisos.take(8).forEach { BodyText("• $it", soft = false) }
    }

    SectionLabel("CONEXÃO")
    JCard {
        BodyText("Para trocar de computador: desconecte aqui. Se o aparelho for perdido: no computador, botão CELULAR › TROCAR A CHAVE (a antiga deixa de valer).")
        BigButton("DESCONECTAR DO COMPUTADOR", "btn_pc_unpair", outlined = true) { PcBridge.desconectar(context); conectado = false; aoVivo = false }
    }
}
