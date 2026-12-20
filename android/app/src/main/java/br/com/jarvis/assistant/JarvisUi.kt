package br.com.jarvis.assistant

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.com.jarvis.assistant.core.ModuleState

/** Cores de cada tema (claro, médio e escuro). */
data class Palette(
    val background: Color, val backgroundTop: Color, val card: Color, val cardBorder: Color,
    val primary: Color, val onPrimary: Color, val text: Color, val soft: Color, val faint: Color,
    val ok: Color, val warn: Color, val bad: Color, val bubbleUser: Color, val bubbleJarvis: Color, val dark: Boolean
) {
    fun scheme(): ColorScheme = if (dark)
        darkColorScheme(primary = primary, onPrimary = onPrimary, background = background, surface = card, surfaceVariant = card, onSurface = text, onBackground = text, secondary = primary)
    else
        lightColorScheme(primary = primary, onPrimary = onPrimary, background = background, surface = card, surfaceVariant = card, onSurface = text, onBackground = text, secondary = primary)

    companion object {
        fun of(theme: JarvisTheme) = when (theme) {
            JarvisTheme.ESCURO -> Palette(
                Color(0xFF040B16), Color(0xFF0A1D33), Color(0xFF0C1B2E), Color(0xFF1B4E68),
                Color(0xFF00DCFF), Color(0xFF04121F), Color(0xFFE6F7FF), Color(0xFF9CC7DA), Color(0xFF5E8398),
                Color(0xFF9FF0E5), Color(0xFFFFC36B), Color(0xFFFF7A7A), Color(0xFF123A57), Color(0xFF0F2438), true)
            JarvisTheme.MEDIO -> Palette(
                Color(0xFF16263A), Color(0xFF22395A), Color(0xFF1F3550), Color(0xFF3B6B8A),
                Color(0xFF52E3FF), Color(0xFF07182A), Color(0xFFF0F8FF), Color(0xFFB8D3E2), Color(0xFF86A6B9),
                Color(0xFFA6F3E8), Color(0xFFFFCF85), Color(0xFFFF9A9A), Color(0xFF2A5579), Color(0xFF253E5B), true)
            JarvisTheme.CLARO -> Palette(
                Color(0xFFEEF4F8), Color(0xFFDCEBF4), Color(0xFFFFFFFF), Color(0xFFB7D3E2),
                Color(0xFF006F8E), Color(0xFFFFFFFF), Color(0xFF0B1D2B), Color(0xFF3F5C6E), Color(0xFF6C8594),
                Color(0xFF00806F), Color(0xFF9A5B00), Color(0xFFC62828), Color(0xFFD5EDF7), Color(0xFFF2F7FA), false)
        }
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.of(JarvisTheme.ESCURO) }

@Composable
fun JCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Card(
        modifier = modifier.fillMaxWidth().border(1.dp, p.cardBorder.copy(alpha = 0.6f), RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = p.card)
    ) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { content() } }
}

@Composable
fun SectionLabel(text: String) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = p.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f).heightIn(min = 1.dp, max = 1.dp).background(Brush.horizontalGradient(listOf(p.primary.copy(alpha = 0.6f), Color.Transparent))))
    }
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier, soft: Boolean = true, maxLines: Int = Int.MAX_VALUE) {
    val p = LocalPalette.current
    Text(text, modifier, color = if (soft) p.soft else p.text, style = MaterialTheme.typography.bodySmall, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/**
 * Botão grande, fácil de tocar no celular. Ao tocar, o celular vibra de leve e o botão acende
 * por um instante: dá para ter certeza de que o toque foi recebido.
 */
@Composable
fun BigButton(label: String, tag: String, enabled: Boolean = true, outlined: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    var aceso by remember { mutableStateOf(false) }
    LaunchedEffect(aceso) { if (aceso) { kotlinx.coroutines.delay(450); aceso = false } }
    val brilho by animateColorAsState(if (aceso) p.ok else p.primary, tween(if (aceso) 60 else 400), label = "toque")
    val clique = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); aceso = true; onClick() }
    val mod = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
    if (outlined) {
        OutlinedButton(onClick = clique, enabled = enabled, modifier = mod.border(if (aceso) 2.dp else 0.dp, brilho, RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = brilho, containerColor = if (aceso) p.ok.copy(alpha = 0.15f) else Color.Transparent)) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
        }
    } else {
        Button(onClick = clique, enabled = enabled, modifier = mod, shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = brilho, contentColor = p.onPrimary)) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
        }
    }
}

/** Botões em coluna única: menus verticais, um embaixo do outro. */
@Composable
fun ButtonColumn(items: List<Triple<String, String, Boolean>>, onClick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, tag, enabled) -> BigButton(label, tag, enabled, outlined = true) { onClick(tag) } }
    }
}

@Composable
fun ToggleRow(title: String, hint: String?, checked: Boolean, tag: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    // Ligado = verde e "LIGADO"; desligado = vermelho e "DESLIGADO". Sem dúvida sobre o estado.
    val cor = when { !enabled -> p.faint; checked -> p.ok; else -> p.bad }
    val estado = when { !enabled -> "INDISPONÍVEL"; checked -> "LIGADO"; else -> "DESLIGADO" }
    val trocar = { v: Boolean -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); onChange(v) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .border(1.5.dp, cor.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .background(cor.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Switch) { trocar(!checked) }
            .semantics { stateDescription = estado }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (hint != null) Text(hint, color = p.faint, style = MaterialTheme.typography.labelSmall)
        }
        Text(estado, Modifier.background(cor.copy(alpha = 0.18f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            color = cor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Switch(checked = checked, onCheckedChange = trocar, enabled = enabled, modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.ok, checkedThumbColor = Color.White, checkedBorderColor = p.ok,
                uncheckedTrackColor = p.bad.copy(alpha = 0.35f), uncheckedThumbColor = p.bad, uncheckedBorderColor = p.bad))
    }
}

/** Opção escolhível (tema, voz, modelo): uma por linha, a marcada fica destacada. */
@Composable
fun ChoiceRow(label: String, hint: String?, selected: Boolean, tag: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp)
            .border(1.dp, if (selected) p.primary else p.cardBorder.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .background(if (selected) p.primary.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(role = Role.RadioButton, onClick = onClick).testTag(tag).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = p.text, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            if (hint != null) Text(hint, color = p.faint, style = MaterialTheme.typography.labelSmall)
        }
        if (selected) Text("✓", color = p.primary, fontWeight = FontWeight.Bold)
    }
}

/** Item do menu vertical: ícone, título e explicação curta. */
@Composable
fun MenuRow(icon: ImageVector, title: String, hint: String, tag: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .border(1.dp, p.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(p.primary.copy(alpha = 0.10f), p.card)), RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick).testTag(tag).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(40.dp).border(1.dp, p.primary.copy(alpha = 0.6f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = p.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(hint, color = p.soft, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("›", color = p.primary, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
fun StateRow(title: String, state: ModuleState) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(1f), color = p.text, style = MaterialTheme.typography.bodyMedium)
        StateChip(state.label, stateColor(state))
    }
}

@Composable
fun stateColor(state: ModuleState): Color {
    val p = LocalPalette.current
    return when (state) {
        ModuleState.ACTIVE -> p.ok
        ModuleState.AVAILABLE -> p.primary
        ModuleState.RUNNING -> p.primary
        ModuleState.WAITING_PERMISSION, ModuleState.BLOCKED -> p.warn
        ModuleState.ERROR -> p.bad
    }
}

@Composable
fun StateChip(label: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
        modifier = modifier.border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** Núcleo de energia do JARVIS. Gira devagar enquanto ouve, pulsa enquanto fala. */
@Composable
fun EnergyCore(size: Dp, listening: Boolean, speaking: Boolean) {
    val p = LocalPalette.current
    val transition = rememberInfiniteTransition(label = "nucleo")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(if (listening) 9_000 else 24_000, easing = LinearEasing)), label = "giro")
    val pulse by transition.animateFloat(0.55f, 1f, infiniteRepeatable(tween(if (speaking) 420 else 1_600), RepeatMode.Reverse), label = "pulso")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension / 2f
            drawCircle(p.primary.copy(alpha = 0.08f), radius = r * 0.96f)
            drawCircle(p.primary.copy(alpha = 0.25f), radius = r * 0.86f, style = Stroke(1.5.dp.toPx()))
            rotate(angle, pivot = c) {
                for (i in 0 until 48) {
                    rotate(i * 7.5f, pivot = c) {
                        val major = i % 4 == 0
                        drawLine(p.primary.copy(alpha = if (major) 0.9f else 0.3f),
                            Offset(c.x, c.y - r * 0.84f), Offset(c.x, c.y - r * (if (major) 0.72f else 0.78f)),
                            strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx())
                    }
                }
            }
            drawCircle(p.primary.copy(alpha = 0.75f), radius = r * 0.56f, style = Stroke(4.dp.toPx()))
            drawCircle(p.primary.copy(alpha = 0.18f * pulse), radius = r * 0.44f)
            drawCircle(p.primary.copy(alpha = 0.55f + 0.4f * pulse), radius = r * 0.22f)
            drawCircle(Color.White.copy(alpha = 0.9f), radius = r * 0.08f)
        }
    }
}

@Composable
fun Spacer8() = Spacer(Modifier.width(8.dp))
