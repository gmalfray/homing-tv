package io.github.gmalfray.homing

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import io.github.gmalfray.homing.data.reported

/** Un écran d'accueil actif sur l'appareil. */
internal data class HomeApp(val packageName: String, val activity: String, val priority: Int, val label: String)

/**
 * Les vrais écrans d'accueil autres que Homing. On écarte ceux qui ne rendent pas la télé utilisable : l'écran
 * d'attente d'Android (`FallbackHome`, de priorité négative) et les assistants de première configuration.
 */
internal fun otherHomes(homes: List<HomeApp>, self: String): List<HomeApp> = homes.filter {
    it.packageName != self && it.priority >= 0 && !it.activity.endsWith("FallbackHome") &&
        NOT_A_HOME.none { word -> it.packageName.contains(word, ignoreCase = true) }
}

/**
 * L'accueil qu'Android ouvre toujours, même si Homing est choisi : une app système peut se déclarer prioritaire
 * (OQEE sur la Freebox), ce qu'une app installée comme Homing ne peut pas faire. Null si le choix est libre.
 */
internal fun imposedHome(others: List<HomeApp>): HomeApp? = others.filter { it.priority > 0 }.maxByOrNull { it.priority }

private val NOT_A_HOME = listOf("setup", "provision")

/**
 * Homing comme écran d'accueil de l'appareil, ou en app seule. En app seule, [LauncherActivity] est désactivée :
 * la touche Accueil revient à l'écran d'accueil d'origine, et l'icône Homing ouvre toujours l'app.
 */
internal class HomeRole(private val context: Context) {
    private val packages get() = context.packageManager
    private val launcher = ComponentName(context, LauncherActivity::class.java)
    private val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /** Vrai quand Android peut utiliser Homing comme écran d'accueil (c'est le cas à l'installation). */
    val offered: Boolean
        get() = packages.getComponentEnabledSetting(launcher) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    /** Vrai quand la touche Accueil ouvre Homing. */
    val current: Boolean
        get() = packages.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == context.packageName

    /** Les autres écrans d'accueil actifs : une app désactivée, comme Oqee sur la Freebox, n'y figure pas. */
    fun others(): List<HomeApp> = otherHomes(
        packages.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY).map {
            HomeApp(it.activityInfo.packageName, it.activityInfo.name, it.priority, it.activityInfo.applicationInfo.loadLabel(packages).toString())
        },
        context.packageName,
    )

    /** Propose Homing comme écran d'accueil. */
    fun offer() = set(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

    /**
     * Passe en app seule depuis [activity]. Refuse, et rend faux, si l'appareil se retrouvait sans écran
     * d'accueil. Ouverte par le launcher, [activity] partage sa tâche, qu'Android fermerait une seconde plus
     * tard : on la ferme tout de suite, et [AppOnlyActivity] rouvre les réglages.
     */
    fun withdrawFrom(activity: Activity?): Boolean {
        if (others().isEmpty()) return false
        if (activity == null || activity.isTaskRoot) return withdraw()
        activity.startActivity(Intent(activity, AppOnlyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        activity.finishAffinity()
        return true
    }

    /** Passe en app seule. Refuse, et rend faux, si l'appareil se retrouvait sans écran d'accueil. */
    fun withdraw(): Boolean {
        if (others().isEmpty()) return false
        set(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        return !restoreIfNeeded()
    }

    /**
     * Filet de sécurité : en app seule, si l'autre écran d'accueil a disparu (désinstallé ou désactivé), Homing
     * reprend sa place. Vrai s'il a fallu le faire.
     */
    fun restoreIfNeeded(): Boolean {
        if (offered || others().isNotEmpty()) return false
        offer()
        return true
    }

    /** Ouvre le choix de l'écran d'accueil d'Android. Faux si l'appareil n'a pas cet écran. */
    fun openChooser(): Boolean = runCatching {
        context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /**
     * Ouvre le launcher sans passer par Android, quand un autre accueil s'impose. Déjà ouvert, il revient à sa
     * place ; sinon il remplace la tâche de l'app, qui se retrouverait sous lui et le fermerait au premier écran.
     */
    fun openLauncher() {
        val open = context.getSystemService(ActivityManager::class.java)?.appTasks.orEmpty()
            .any { runCatching { it.taskInfo?.baseActivity == launcher }.getOrDefault(false) }
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or
            (if (open) 0 else Intent.FLAG_ACTIVITY_CLEAR_TASK)
        runCatching { context.startActivity(Intent(Intent.ACTION_MAIN).setComponent(launcher).addFlags(flags)) }
            .reported("Écran d'accueil · ouverture")
    }

    /** Ouvre l'écran Accessibilité, ou à défaut les réglages d'Android : la Freebox n'a qu'un écran factice. */
    fun openAccessibility(): Boolean {
        val direct = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val target = direct.resolveActivity(packages)
        val intent = if (target != null && "Stub" !in target.className) direct else Intent(Settings.ACTION_SETTINGS)
        return runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    private fun set(state: Int) {
        runCatching { packages.setComponentEnabledSetting(launcher, state, PackageManager.DONT_KILL_APP) }
            .reported("Écran d'accueil · changement")
    }
}
