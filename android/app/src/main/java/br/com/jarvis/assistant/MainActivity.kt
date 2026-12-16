package br.com.jarvis.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { JarvisApp() }
    }
}

@Composable
private fun JarvisApp() {
    val context = LocalContext.current
    var sessionActive by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Pronto para iniciar. Permissões só serão solicitadas quando você tocar em ativar.") }
    var accessibilityReady by remember { mutableStateOf(false) }
    var targetX by remember { mutableStateOf("500") }
    var targetY by remember { mutableStateOf("500") }
    var textToType by remember { mutableStateOf("") }
    var controlFeedback by remember { mutableStateOf("Verifique se o serviço JARVIS está ativado nas configurações.") }
    val permissionState = remember { mutableStateMapOf(
        "Câmera" to (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED),
        "Microfone" to (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED),
        "Localização" to (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    ) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionState["Câmera"] = result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        permissionState["Microfone"] = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        permissionState["Localização"] =
            result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        statusMessage = "Permissões atualizadas. Os módulos de câmera, voz e navegação ainda estão em implementação."
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF54D6C8),
        secondary = Color(0xFF8AA9FF),
        background = Color(0xFF08111F),
        surface = Color(0xFF111E30)
    )) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF08111F)) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("JARVIS", style = MaterialTheme.typography.headlineLarge, color = Color(0xFF54D6C8))
                Text("Assistente pessoal inteligente", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (sessionActive) "SESSÃO ATIVA" else "SESSÃO ENCERRADA", style = MaterialTheme.typography.titleLarge)
                        Text(statusMessage)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                sessionActive = !sessionActive
                                statusMessage = if (sessionActive) "Sessão local iniciada. Nenhuma câmera ou microfone é ativado automaticamente." else "Sessão encerrada."
                            }) { Text(if (sessionActive) "Encerrar sessão" else "Iniciar sessão") }
                            OutlinedButton(onClick = {
                                permissionLauncher.launch(arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO,
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                ))
                            }) { Text("Permissões") }
                        }
                    }
                }
                Text("DIAGNÓSTICO DE PERMISSÕES", style = MaterialTheme.typography.titleMedium, color = Color.White)
                permissionState.forEach { (name, granted) ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(name)
                            Text(if (granted) "Autorizado" else "Não autorizado", color = if (granted) Color(0xFF54D6C8) else Color(0xFFFFC36B))
                        }
                    }
                }
                Text("CONTROLE DO CELULAR", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Acessibilidade — controle autorizado")
                        Text("Para permitir toques, rolagem, navegação e digitação em aplicativos compatíveis, o proprietário precisa ativar manualmente o serviço do JARVIS nas configurações do Android. O serviço não é ativado sozinho.")
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) { Text("Abrir configurações de acessibilidade") }
                        OutlinedButton(onClick = {
                            accessibilityReady = JarvisAccessibilityService.instance != null
                            controlFeedback = if (accessibilityReady) "Serviço ativo neste aparelho." else "Ative o serviço nas configurações e verifique novamente."
                        }) { Text("Verificar serviço") }
                        Text(if (accessibilityReady) "SERVIÇO ATIVO" else "SERVIÇO NÃO VERIFICADO", color = if (accessibilityReady) Color(0xFF54D6C8) else Color(0xFFFFC36B))
                        Text(controlFeedback, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = targetX, onValueChange = { targetX = it.filter(Char::isDigit).take(5) }, label = { Text("Coordenada X") }, singleLine = true)
                        OutlinedTextField(value = targetY, onValueChange = { targetY = it.filter(Char::isDigit).take(5) }, label = { Text("Coordenada Y") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = accessibilityReady, onClick = {
                                val ok = JarvisAccessibilityService.instance?.tap(targetX.toFloatOrNull() ?: 0f, targetY.toFloatOrNull() ?: 0f) == true
                                controlFeedback = if (ok) "Toque enviado." else "Não foi possível executar o toque."
                            }) { Text("Tocar") }
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                val ok = JarvisAccessibilityService.instance?.scroll(targetX.toFloatOrNull() ?: 0f, targetY.toFloatOrNull() ?: 0f, true) == true
                                controlFeedback = if (ok) "Rolagem solicitada." else "Falha ao rolar."
                            }) { Text("Rolar para cima") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                controlFeedback = if (JarvisAccessibilityService.instance?.goBack() == true) "Voltar executado." else "Falha ao voltar."
                            }) { Text("Voltar") }
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                controlFeedback = if (JarvisAccessibilityService.instance?.goHome() == true) "Início executado." else "Falha ao ir para início."
                            }) { Text("Início") }
                            OutlinedButton(enabled = accessibilityReady, onClick = {
                                controlFeedback = if (JarvisAccessibilityService.instance?.openRecents() == true) "Recentes abertos." else "Falha ao abrir recentes."
                            }) { Text("Recentes") }
                        }
                        OutlinedTextField(value = textToType, onValueChange = { textToType = it.take(2000) }, label = { Text("Texto para digitar no campo ativo") }, minLines = 2)
                        Button(enabled = accessibilityReady && textToType.isNotBlank(), onClick = {
                            controlFeedback = if (JarvisAccessibilityService.instance?.typeIntoFocusedField(textToType) == true) "Texto enviado." else "Selecione um campo editável primeiro."
                        }) { Text("Digitar no campo ativo") }
                    }
                }
                Text("MÓDULOS DO JARVIS", style = MaterialTheme.typography.titleMedium, color = Color.White)
                ModuleStatus("Voz e comandos", "Planejado — integração ainda não implementada")
                ModuleStatus("Visão computacional", "Planejado — câmera ainda não inicializa")
                ModuleStatus("GPS e navegação", "Planejado — provedor de mapas pendente")
                ModuleStatus("Trânsito em tempo real", "Planejado — depende de provedor externo")
                ModuleStatus("Contexto e inteligência", "Planejado — orquestrador ainda não implementado")
                ModuleStatus("Seta direcional 3D", "Planejado — depende do motor de navegação")
                Spacer(Modifier.height(8.dp))
                Text("Privacidade: o app não transmite áudio, imagem ou localização nesta versão inicial.", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                Text("Versão 0.1.0 • Base Android", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
        }
    }
}

@Composable
private fun ModuleStatus(title: String, status: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(status, style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
        }
    }
}
