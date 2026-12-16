package br.com.jarvis.assistant

import android.content.Context
import android.content.Intent
import br.com.jarvis.assistant.core.LaunchableApp

/** Lista e abre aplicativos instalados que possuem tela inicial (ícone no lançador). */
object AppCatalog {
    private val ignoredPackages = setOf("com.android.systemui")

    fun load(context: Context): List<LaunchableApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(intent, 0)
            .map { LaunchableApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName !in ignoredPackages }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun isLaunchable(context: Context, packageName: String): Boolean =
        packageName !in ignoredPackages && context.packageManager.getLaunchIntentForPackage(packageName) != null

    fun label(context: Context, packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Nenhum"
        return try {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName
        }
    }

    fun launch(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
