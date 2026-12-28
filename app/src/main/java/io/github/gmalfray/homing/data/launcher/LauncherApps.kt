package io.github.gmalfray.homing.data.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Une application lançable depuis l'accueil : nom, visuels, paquet. */
data class LaunchApp(
    val packageName: String,
    val label: String,
    val banner: Drawable?,
    val icon: Drawable?,
    /** Faux pour une app livrée avec l'appareil : Android refuse de la désinstaller. */
    val removable: Boolean = true,
)

object LauncherApps {

    /** Applications paramétrées par défaut sur l'accueil (si présentes), au tout premier lancement. */
    private val DEFAULT_PINS = listOf(
        "net.oqee.androidtv",            // free TV
        "net.oqee.androidtv.store",      // free TV, version Play Store (hors Freebox)
        "com.netflix.ninja",
        "com.disney.disneyplus",
        "com.amazon.amazonvideo.livingroom",
        "com.google.android.youtube.tv",
        "com.plexapp.android",
    )

    /** Toutes les apps lançables sur cet appareil (TV d'abord), triées par nom, Homing exclu. */
    fun installed(context: Context): List<LaunchApp> {
        val pm = context.packageManager
        val self = context.packageName
        val leanback = queryActivities(context, Intent.CATEGORY_LEANBACK_LAUNCHER)
        val standard = queryActivities(context, Intent.CATEGORY_LAUNCHER)

        // Première activité leanback par paquet : c'est elle qui porte la bannière TV (souvent déclarée sur
        // l'activité, pas sur <application> — d'où un getApplicationBanner() à null alors que la bannière existe).
        val leanbackByPkg = LinkedHashMap<String, ResolveInfo>()
        for (ri in leanback) leanbackByPkg.putIfAbsent(ri.activityInfo.packageName, ri)

        val order = LinkedHashSet<String>().apply {
            addAll(leanbackByPkg.keys)
            addAll(standard.map { it.activityInfo.packageName })
        }
        return order
            .filter { it != self }
            .mapNotNull { pkg ->
                val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
                val label = pm.getApplicationLabel(info).toString()
                // loadBanner() sur l'activité renvoie la bannière de l'activité, sinon celle de l'application.
                val banner = leanbackByPkg[pkg]?.let { runCatching { it.activityInfo.loadBanner(pm) }.getOrNull() }
                    ?: runCatching { pm.getApplicationBanner(pkg) }.getOrNull()
                LaunchApp(
                    packageName = pkg,
                    label = label,
                    banner = banner,
                    icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull(),
                    removable = info.flags and ApplicationInfo.FLAG_SYSTEM == 0,
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    private fun queryActivities(context: Context, category: String): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        return context.packageManager.queryIntentActivities(intent, 0)
    }

    /** Intent de lancement d'une app (entrée TV en priorité, sinon entrée standard). */
    fun launchIntent(context: Context, packageName: String): Intent? {
        val pm = context.packageManager
        return (pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName))
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    /** Paramètres Android TV. */
    fun settingsIntent(context: Context): Intent? = firstResolvable(
        context,
        Intent(Settings.ACTION_SETTINGS),
    )

    /** Play Store ; null sur un appareil qui ne l'a pas. */
    fun playStoreIntent(context: Context): Intent? = launchIntent(context, "com.android.vending")

    /** Recherche / Assistant Google. */
    fun searchIntent(context: Context): Intent? = firstResolvable(
        context,
        Intent("android.search.action.GLOBAL_SEARCH"),
        context.packageManager.getLeanbackLaunchIntentForPackage("com.google.android.katniss"),
        Intent(Intent.ACTION_ASSIST),
        Intent(Intent.ACTION_WEB_SEARCH),
    )

    /** Compte / profil Google de l'appareil. */
    fun profileIntent(context: Context): Intent? = firstResolvable(
        context,
        Intent("android.settings.ACCOUNT_SETTINGS"),
        Intent(Settings.ACTION_SYNC_SETTINGS),
        Intent("com.google.android.tv.ACCOUNT_SETTINGS"),
        Intent(Settings.ACTION_ADD_ACCOUNT),
    )

    /** Premier intent qui se résout sur l'appareil, prêt à lancer ; null si aucun. */
    private fun firstResolvable(context: Context, vararg candidates: Intent?): Intent? {
        val pm = context.packageManager
        for (intent in candidates) {
            if (intent == null) continue
            if (intent.resolveActivity(pm) != null) {
                return intent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            }
        }
        return null
    }

    /** Écran système « Infos de l'application » (où vivent « Forcer l'arrêt » et « Désinstaller »). */
    fun appInfoIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Désinstallation : ouvre la confirmation système de l'OS. */
    fun uninstallIntent(packageName: String): Intent =
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Depuis Android 14, une app ne peut plus arrêter que ses propres processus. */
    val canStopOthers: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /**
     * Arrêt « au mieux » d'une autre app : tue ses processus d'arrière-plan (permission
     * KILL_BACKGROUND_PROCESSES). Un vrai « Forcer l'arrêt » n'est possible que depuis l'écran système
     * d'infos de l'app, proposé à côté dans le menu.
     */
    fun stop(context: Context, packageName: String) {
        runCatching {
            context.getSystemService(ActivityManager::class.java)?.killBackgroundProcesses(packageName)
        }
    }

    /** Pins par défaut présents sur cet appareil (ordre de DEFAULT_PINS). */
    fun defaultPins(context: Context): List<String> {
        val present = installed(context).map { it.packageName }.toHashSet()
        return DEFAULT_PINS.filter { it in present }
    }
}
