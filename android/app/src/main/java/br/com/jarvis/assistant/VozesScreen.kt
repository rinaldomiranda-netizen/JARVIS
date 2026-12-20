package br.com.jarvis.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import br.com.jarvis.assistant.core.Autorizacao.Papel
import br.com.jarvis.assistant.core.VozDigital

/** Cartão de liberação pela senha do Desenvolvedor (para quando a voz do dono não for reconhecida). */
@Composable
fun LiberarComSenha(titulo: String, texto: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var senha by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    JCard {
        Text(titulo, color = LocalPalette.current.text, fontWeight = FontWeight.Bold)
        BodyText(texto)
        OutlinedTextField(senha, { senha = it.take(40) }, Modifier.fillMaxWidth().testTag("input_voz_senha"),
            label = { Text("Senha do Desenvolvedor") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        BigButton("LIBERAR POR 10 MINUTOS", "btn_voz_liberar", enabled = senha.isNotEmpty()) {
            msg = if (VozesDaCasa.liberarComSenha(context, senha)) "Liberado por 10 minutos." else "Senha incorreta (ou muitas tentativas: aguarde)."
            senha = ""
        }
        if (msg.isNotBlank()) BodyText(msg, Modifier.testTag("txt_voz_liberar"), soft = false)
    }
}

/** Tela de bloqueio do tablet quando a voz não é do proprietário: só as luzes ficam livres. */
@Composable
fun TravadoPelaVoz() {
    SectionLabel("ACESSO RESTRITO")
    LiberarComSenha(
        "Função exclusiva do proprietário",
        "Não reconheci a voz do proprietário nos últimos minutos. Neste aparelho estão liberadas a conversa com o JARVIS e as luzes da casa (menu CASA). " +
            "Para usar o resto, o proprietário fala com o JARVIS ou digita a senha."
    )
    BigButton("IR PARA AS LUZES DA CASA", "btn_voz_ir_casa", outlined = true) { JarvisNav.go(Screen.COMPUTADOR) }
}

private val TRATAMENTOS = listOf("senhor" to "Senhor", "senhora" to "Senhora", "nome" to "Pelo nome")

@Composable
fun VozesScreen(env: JarvisEnv) {
    val p = LocalPalette.current
    val context = env.context
    VozesDaCasa.carregar(context)
    val liberadoAte = VozesDaCasa.liberadoAte.value   // recompõe ao liberar
    if (VozesDaCasa.vozesTravadas(context) && liberadoAte >= 0) {
        LiberarComSenha("Vozes da casa", "Para mudar as vozes cadastradas, o proprietário fala com o JARVIS antes ou digita a senha do Desenvolvedor.")
        return
    }
    val semMic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED

    // Cadastro em andamento.
    var editando by remember { mutableStateOf<String?>(null) }      // id da pessoa ou "" para nova
    var nome by remember { mutableStateOf("") }
    var tratamento by remember { mutableStateOf("senhor") }
    var papel by remember { mutableStateOf(Papel.MORADOR_LUZES) }
    val amostras = remember { mutableStateListOf<VozDigital.Amostra>() }
    var gravando by remember { mutableStateOf(false) }
    var nivel by remember { mutableFloatStateOf(0f) }
    var msg by remember { mutableStateOf("") }
    var teste by remember { mutableStateOf("") }

    fun gravar(depois: (VozDigital.Amostra?) -> Unit) {
        if (semMic) { env.request(Manifest.permission.RECORD_AUDIO); return }
        JarvisListener.stop()
        JarvisSpeaker.stop()
        gravando = true
        VozesDaCasa.gravarFrase(context, 4.5, { nivel = it }) { a ->
            gravando = false; nivel = 0f
            depois(a)
        }
    }

    fun comecar(id: String?, n: String, t: String, pp: Papel) {
        editando = id ?: ""; nome = n; tratamento = t; papel = pp; amostras.clear(); msg = ""
    }

    SectionLabel("VOZES DA CASA")
    JCard {
        BodyText("O JARVIS reconhece pela voz quem está falando: o proprietário tem acesso a tudo; a família, ao que você liberar; " +
            "uma voz desconhecida pode conversar e acender ou apagar as luzes, e o resto fica bloqueado (você recebe um aviso).")
        BodyText("Voz feminina não cadastrada: o JARVIS pergunta com gentileza antes de chamar de “senhora”.")
        BodyText("Importante: o reconhecimento é aproximado (gripe, rouquidão ou barulho atrapalham). Se a sua voz não for reconhecida, use a senha do Desenvolvedor.", soft = false)
        ToggleRow("Identificação pela voz", if (VozesDaCasa.dono() == null) "Grave a sua voz abaixo para ligar." else "Liberações e bloqueios pela voz.",
            VozesDaCasa.ligado.value && VozesDaCasa.dono() != null, "toggle_vozes", enabled = VozesDaCasa.dono() != null) { VozesDaCasa.ligar(context, it) }
        if (VozesDaCasa.falando.value.isNotBlank()) Text("Última voz: " + VozesDaCasa.falando.value, Modifier.testTag("txt_voz_ultima"),
            color = p.text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        val suporte = when {
            Build.VERSION.SDK_INT < 33 -> "Este aparelho (Android ${Build.VERSION.RELEASE}) não deixa o JARVIS ouvir o áudio da escuta: a identificação fica desligada aqui."
            VozesDaCasa.escutaComAudio.value == true -> "Escuta com identificação: FUNCIONANDO neste aparelho."
            VozesDaCasa.escutaComAudio.value == false -> "O reconhecimento de voz deste aparelho não aceitou o áudio do JARVIS: a identificação fica desligada aqui."
            else -> "Escuta com identificação: será confirmada na primeira frase."
        }
        BodyText(suporte, Modifier.testTag("txt_voz_suporte"), soft = false)
        if (VozesDaCasa.escutaComAudio.value == false) BigButton("TENTAR DE NOVO", "btn_voz_retentar", outlined = true) { VozesDaCasa.tentarDeNovoComAudio(context) }
        if (VozesDaCasa.liberado()) BigButton("TRAVAR AGORA", "btn_voz_travar", outlined = true) { VozesDaCasa.travar() }
    }

    if (editando == null) {
        SectionLabel("PESSOAS CADASTRADAS")
        JCard {
            if (VozesDaCasa.pessoas.isEmpty()) BodyText("Ninguém cadastrado ainda. Comece pela sua voz (proprietário).")
            VozesDaCasa.pessoas.forEach { pe ->
                Column(Modifier.fillMaxWidth()) {
                    Text(pe.nome.ifBlank { "Sem nome" } + " · " + pe.papel.rotulo, color = p.text, fontWeight = FontWeight.SemiBold)
                    BodyText("Tratamento: " + (TRATAMENTOS.firstOrNull { it.first == pe.tratamento }?.second ?: "Senhor") + if (pe.perfil.isBlank()) " · sem voz gravada" else " · voz gravada")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { BigButton("REGRAVAR / EDITAR", "btn_voz_editar_${pe.id}", outlined = true) { comecar(pe.id, pe.nome, pe.tratamento, pe.papel) } }
                        Box(Modifier.weight(1f)) { BigButton("APAGAR", "btn_voz_apagar_${pe.id}", outlined = true) { VozesDaCasa.apagarPessoa(context, pe.id) } }
                    }
                }
            }
            if (VozesDaCasa.dono() == null) BigButton("GRAVAR A MINHA VOZ (PROPRIETÁRIO)", "btn_voz_dono") { comecar(null, "Rinaldo", "senhor", Papel.PROPRIETARIO) }
            else BigButton("GRAVAR VOZ DE ALGUÉM DA FAMÍLIA", "btn_voz_familia") { comecar(null, "", "senhora", Papel.MORADOR_LUZES) }
        }
        if (VozesDaCasa.pessoas.any { it.perfil.isNotBlank() }) {
            SectionLabel("TESTAR")
            JCard {
                BodyText("Toque e fale uma frase: o JARVIS diz se reconheceu a voz.")
                BigButton(if (gravando) "OUVINDO…" else "TESTAR RECONHECIMENTO", "btn_voz_testar", enabled = !gravando) {
                    teste = ""
                    gravar { a -> teste = VozesDaCasa.testar(a); JarvisListener.start(context) }
                }
                if (gravando) Nivel(nivel)
                if (teste.isNotBlank()) BodyText(teste, Modifier.testTag("txt_voz_teste"), soft = false)
            }
        }
        return
    }

    // ------------------------------------------------------------ cadastro de uma pessoa
    SectionLabel(if (papel == Papel.PROPRIETARIO) "GRAVAR A VOZ DO PROPRIETÁRIO" else "GRAVAR VOZ DA FAMÍLIA")
    JCard {
        OutlinedTextField(nome, { nome = it.take(30) }, Modifier.fillMaxWidth().testTag("input_voz_nome"), label = { Text("Nome") }, singleLine = true)
        Text("Como o JARVIS chama essa pessoa", color = p.text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        TRATAMENTOS.forEach { (id, rot) ->
            BigButton((if (tratamento == id) "● " else "○ ") + rot.uppercase(), "btn_voz_trat_$id", outlined = tratamento != id) { tratamento = id }
        }
        if (papel != Papel.PROPRIETARIO) {
            Text("O que pode fazer", color = p.text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            listOf(Papel.MORADOR_LUZES, Papel.MORADOR_TUDO).forEach { pp ->
                BigButton((if (papel == pp) "● " else "○ ") + pp.rotulo.uppercase(), "btn_voz_papel_${pp.id}", outlined = papel != pp) { papel = pp }
            }
        }
    }
    JCard {
        val i = amostras.size
        if (i < VozesDaCasa.FRASES.size) {
            Text("Frase ${i + 1} de ${VozesDaCasa.FRASES.size}", color = p.primary, fontWeight = FontWeight.Bold)
            Text("“${VozesDaCasa.FRASES[i]}”", Modifier.testTag("txt_voz_frase"), color = p.text, style = MaterialTheme.typography.titleMedium)
            BodyText("Toque em GRAVAR e leia a frase em voz normal, perto do aparelho, num lugar sem barulho.")
            BigButton(if (gravando) "GRAVANDO… FALE AGORA" else "GRAVAR", "btn_voz_gravar", enabled = !gravando) {
                msg = ""
                gravar { a ->
                    if (a == null || !a.valida) msg = "Não ouvi voz suficiente. Toque em GRAVAR e leia de novo, um pouco mais alto."
                    else { amostras.add(a); msg = "Frase ${amostras.size} gravada." }
                }
            }
            if (gravando) Nivel(nivel)
        } else {
            Text("As 5 frases foram gravadas.", color = p.ok, fontWeight = FontWeight.Bold)
        }
        if (msg.isNotBlank()) BodyText(msg, Modifier.testTag("txt_voz_msg"), soft = false)
        val editandoId = editando?.takeIf { it.isNotEmpty() }
        BigButton("SALVAR", "btn_voz_salvar", enabled = !gravando && nome.isNotBlank() && (amostras.size >= 3 || (editandoId != null && amostras.isEmpty()))) {
            if (amostras.isEmpty() && editandoId != null) {
                VozesDaCasa.mudarPessoa(context, editandoId, nome, tratamento, papel)
                editando = null; JarvisListener.start(context)
            } else {
                val erro = VozesDaCasa.salvarPessoa(context, nome, tratamento, papel, amostras.toList(), editandoId)
                if (erro != null) { msg = erro; amostras.clear() } else { editando = null; JarvisListener.start(context) }
            }
        }
        BodyText("Precisa de pelo menos 3 frases boas (5 é o ideal). Para só mudar nome ou permissão, salve sem gravar.")
        BigButton("CANCELAR", "btn_voz_cancelar", outlined = true) { editando = null; amostras.clear(); JarvisListener.start(context) }
    }
}

@Composable
private fun Nivel(v: Float) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(p.cardBorder.copy(alpha = 0.4f))) {
        Box(Modifier.fillMaxWidth(v.coerceIn(0.02f, 1f)).height(10.dp).background(p.ok))
    }
}
