package br.com.jarvis.assistant

import android.content.Context
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import br.com.jarvis.assistant.core.VozAzure
import br.com.jarvis.assistant.core.BrainConfig
import br.com.jarvis.assistant.core.GeminiVoices
import br.com.jarvis.assistant.core.LoginGuard
import br.com.jarvis.assistant.core.MobileAction
import br.com.jarvis.assistant.core.PasswordHash

enum class JarvisTheme(val id: String, val label: String) {
    ESCURO("escuro", "Escuro"), MEDIO("medio", "Médio"), CLARO("claro", "Claro");
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: ESCURO }
}

/** Menus do aplicativo que o Desenvolvedor RMD pode mostrar ou esconder para cada cliente. */
enum class JarvisMenu(val id: String, val label: String, val hint: String) {
    CONVERSA("conversa", "Conversa", "Falar e escrever para o JARVIS"),
    CONTROLE("controle", "Controle do celular", "Sessão, voltar, início, tocar e rolar"),
    COMPUTADOR("computador", "Computador", "Ver e controlar o computador, dar ordens e receber avisos"),
    APPS("apps", "Abrir aplicativos", "Procurar e abrir apps instalados"),
    VISAO("visao", "Visão", "Ler a tela e usar a câmera"),
    LOCAL("local", "Localização e rotas", "GPS e rotas no mapa"),
    ATUALIZACOES("atualizacoes", "Atualizações", "Versão e atualização automática"),
    VOZES("vozes", "Vozes da casa", "Reconhecer o proprietário e a família pela voz"),
    AJUSTES("ajustes", "Ajustes", "Tema, empresa, voz e permissões"),
    DESENVOLVEDOR("desenvolvedor", "Desenvolvedor RMD", "IA, ações liberadas e cliente"),
    DIAGNOSTICO("diagnostico", "Diagnóstico", "Estado da inteligência, da voz e do microfone");

    companion object {
        /**
         * Ajustes e Desenvolvedor RMD nunca somem, senão não haveria como voltar a mostrar os outros.
         * Diagnóstico também fica sempre, para achar a causa quando algo não funciona.
         */
        val ALWAYS = setOf(AJUSTES, DESENVOLVEDOR, DIAGNOSTICO)
    }
}

/** Preferências do JARVIS no celular. A chave do Gemini não fica aqui: fica no [SecretStore]. */
object JarvisSettings {
    const val GEMINI_SECRET = "gemini"
    const val AZURE_SECRET = "azure_voz"
    private const val PREFS = "jarvis_ajustes"

    val theme = mutableStateOf(JarvisTheme.ESCURO)
    val company = mutableStateOf("RMD")
    val voice = mutableStateOf("gemini:${GeminiVoices.DEFAULT}")
    val rate = mutableFloatStateOf(1.0f)
    val wakeWord = mutableStateOf(true)
    val continuousListening = mutableStateOf(true)
    val speakReplies = mutableStateOf(true)
    /** Usar a voz do Android quando a voz do Gemini falhar. Desligado de fábrica, para não trocar escondido. */
    val systemVoiceFallback = mutableStateOf(false)
    val brain = mutableStateOf(BrainConfig())
    val menus = mutableStateOf(JarvisMenu.entries.toSet())
    val geminiConfigured = mutableStateOf(false)
    /** Voz reserva do Azure, para quando acaba o limite da voz do Gemini. */
    val azureConfigured = mutableStateOf(false)
    val azureRegion = mutableStateOf(VozAzure.REGIAO_PADRAO)
    val azureVoice = mutableStateOf(VozAzure.PADRAO)
    val devUnlocked = mutableStateOf(false)
    val devGuard = LoginGuard()
    private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        theme.value = JarvisTheme.of(p.getString("tema", null))
        company.value = p.getString("empresa", "RMD") ?: "RMD"
        voice.value = p.getString("voz", voice.value) ?: voice.value
        rate.floatValue = p.getFloat("velocidade", 1.0f).coerceIn(0.6f, 1.5f)
        wakeWord.value = p.getBoolean("palavra_jarvis", true)
        continuousListening.value = p.getBoolean("escuta_continua", true)
        speakReplies.value = p.getBoolean("falar_respostas", true)
        systemVoiceFallback.value = p.getBoolean("voz_reserva_android", false)
        val allowedIds = p.getStringSet("acoes", null)
        val menuIds = p.getStringSet("menus", null)
        brain.value = BrainConfig(
            model = BrainConfig.chatModelOrDefault(p.getString("modelo_ia", null)),
            ttsModel = BrainConfig.ttsModelOrDefault(p.getString("modelo_voz", null)),
            voice = voice.value.removePrefix("gemini:").takeIf(GeminiVoices::isValid) ?: GeminiVoices.DEFAULT,
            title = p.getString("tratamento", "senhor") ?: "senhor",
            userName = p.getString("nome_usuario", "Rinaldo") ?: "Rinaldo",
            allowed = allowedIds?.mapNotNull(MobileAction::byId)?.toSet()?.plus(acoesNovas(p)) ?: MobileAction.entries.toSet()
        )
        // Menus que surgiram numa versão nova aparecem ligados, mesmo para quem já tinha escolhido os seus.
        val conhecidos = p.getStringSet("menus_conhecidos", null) ?: JarvisMenu.entries.filter { it != JarvisMenu.COMPUTADOR }.map { it.id }.toSet()
        val novos = JarvisMenu.entries.filter { it.id !in conhecidos }.toSet()
        menus.value = (menuIds?.mapNotNull { id -> JarvisMenu.entries.firstOrNull { it.id == id } }?.toSet()?.plus(novos) ?: JarvisMenu.entries.toSet()) + JarvisMenu.ALWAYS
        geminiConfigured.value = SecretStore.has(context, GEMINI_SECRET)
        azureConfigured.value = SecretStore.has(context, AZURE_SECRET)
        azureRegion.value = p.getString("azure_regiao", null)?.takeIf(VozAzure::regiaoValida) ?: VozAzure.REGIAO_PADRAO
        azureVoice.value = p.getString("azure_voz", null)?.takeIf { it in VozAzure.VOZES } ?: VozAzure.PADRAO
    }

    /** Ações que surgiram numa versão nova (ex.: tirar foto) entram ligadas, mesmo para quem já escolheu as suas. */
    private fun acoesNovas(p: android.content.SharedPreferences): Set<MobileAction> {
        val conhecidas = p.getStringSet("acoes_conhecidas", null)
            ?: MobileAction.entries.filter { it !in setOf(MobileAction.TIRAR_FOTO, MobileAction.ABRIR_CAMERA, MobileAction.GRAVAR_VIDEO,
                MobileAction.LANTERNA_LIGAR, MobileAction.LANTERNA_DESLIGAR, MobileAction.VOLUME_MAIS, MobileAction.VOLUME_MENOS,
                MobileAction.SILENCIAR, MobileAction.WIFI, MobileAction.BLUETOOTH) }.map { it.id }.toSet()
        return MobileAction.entries.filter { it.id !in conhecidas }.toSet()
    }

    fun save(context: Context) {
        val b = brain.value
        prefs(context).edit()
            .putString("tema", theme.value.id)
            .putString("empresa", company.value.take(60))
            .putString("voz", voice.value)
            .putFloat("velocidade", rate.floatValue)
            .putBoolean("palavra_jarvis", wakeWord.value)
            .putBoolean("escuta_continua", continuousListening.value)
            .putBoolean("falar_respostas", speakReplies.value)
            .putBoolean("voz_reserva_android", systemVoiceFallback.value)
            .putString("modelo_ia", b.model)
            .putString("modelo_voz", b.ttsModel)
            .putString("azure_regiao", azureRegion.value)
            .putString("azure_voz", azureVoice.value)
            .putString("tratamento", b.title.take(30))
            .putString("nome_usuario", b.userName.take(40))
            .putStringSet("acoes", b.allowed.map { it.id }.toSet())
            .putStringSet("acoes_conhecidas", MobileAction.entries.map { it.id }.toSet())
            .putStringSet("menus", (menus.value + JarvisMenu.ALWAYS).map { it.id }.toSet())
            .putStringSet("menus_conhecidos", JarvisMenu.entries.map { it.id }.toSet())
            .apply()
    }

    // ---- Área Desenvolvedor RMD -------------------------------------------------------

    private fun storedPassword(context: Context): PasswordHash.Stored? {
        val p = prefs(context)
        val salt = p.getString("dev_sal", null) ?: return null
        val hash = p.getString("dev_hash", null) ?: return null
        return PasswordHash.Stored(salt, hash, p.getInt("dev_iteracoes", PasswordHash.ITERATIONS))
    }

    fun passwordIsInitial(context: Context) = storedPassword(context) == null

    /** Confere a senha. Devolve null se entrou, ou a mensagem para mostrar. */
    fun unlock(context: Context, password: String): String? {
        val locked = devGuard.secondsLocked()
        if (locked > 0) return "Muitas tentativas erradas. Aguarde $locked segundos."
        return if (PasswordHash.verify(password, storedPassword(context))) {
            devGuard.succeeded(); devUnlocked.value = true; null
        } else {
            devGuard.failed(); "Senha incorreta."
        }
    }

    /** Confere a senha do Desenvolvedor sem abrir a área (usada para liberar a voz). Conta tentativas erradas. */
    fun checkPassword(context: Context, password: String): Boolean {
        if (devGuard.secondsLocked() > 0) return false
        return if (PasswordHash.verify(password, storedPassword(context))) { devGuard.succeeded(); true } else { devGuard.failed(); false }
    }

    fun lock() { devUnlocked.value = false }

    fun changePassword(context: Context, current: String, new: String): String? {
        if (!PasswordHash.verify(current, storedPassword(context))) return "A senha atual não confere."
        PasswordHash.problemWith(new)?.let { return it }
        val s = PasswordHash.create(new)
        prefs(context).edit().putString("dev_sal", s.salt).putString("dev_hash", s.hash).putInt("dev_iteracoes", s.iterations).apply()
        return null
    }

    fun saveGeminiKey(context: Context, key: String): String? {
        val k = key.trim()
        if (k.length !in 20..200 || !Regex("^[A-Za-z0-9_\\-.]+$").matches(k)) return "Essa chave não parece uma chave do Gemini. Copie de novo no Google AI Studio."
        SecretStore.save(context, GEMINI_SECRET, k)
        geminiConfigured.value = true
        return null
    }

    fun saveAzureKey(context: Context, key: String): String? {
        val k = key.trim()
        if (k.length !in 20..200 || !Regex("^[A-Za-z0-9_\\-.]+$").matches(k)) return "Essa chave não parece uma chave do Azure. Copie de novo."
        SecretStore.save(context, AZURE_SECRET, k)
        azureConfigured.value = true
        return null
    }

    fun deleteAzureKey(context: Context) {
        SecretStore.delete(context, AZURE_SECRET)
        azureConfigured.value = false
    }

    fun deleteGeminiKey(context: Context) {
        SecretStore.delete(context, GEMINI_SECRET)
        geminiConfigured.value = false
    }
}
