package io.github.gmalfray.homing

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.ui.Festivity

/** Icône de Homing pendant [festivity], ou celle de tous les jours. */
@DrawableRes
internal fun iconOf(festivity: Festivity?): Int = when (festivity) {
    null -> R.mipmap.ic_launcher
    Festivity.CHRISTMAS -> R.mipmap.ic_launcher_noel
    Festivity.NEW_YEAR -> R.mipmap.ic_launcher_nouvel_an
    Festivity.VALENTINE -> R.mipmap.ic_launcher_saint_valentin
    Festivity.EASTER -> R.mipmap.ic_launcher_paques
    Festivity.MUSIC -> R.mipmap.ic_launcher_musique
    Festivity.BASTILLE -> R.mipmap.ic_launcher_quatorze_juillet
    Festivity.HALLOWEEN -> R.mipmap.ic_launcher_halloween
}

/**
 * Icône et bannière de Homing chez Android, selon la fête. Chaque image est portée par un alias de [MainActivity],
 * et un seul est actif. L'écran d'accueil ([LauncherActivity]) n'est pas concerné. Changer d'alias ferme l'app
 * ouverte par son icône : passer par [IconWorker], qui attend qu'elle ne soit plus affichée.
 */
internal class AppIcon(private val context: Context) {
    private val packages get() = context.packageManager

    /** Montre l'icône de [festivity]. Sans effet si elle est déjà en place. */
    fun show(festivity: Festivity?) {
        // La nouvelle d'abord : Homing garde toujours une entrée.
        runCatching {
            set(festivity, true)
            (Festivity.entries + null).filter { it != festivity }.forEach { set(it, false) }
        }.reported("Icône · changement")
    }

    /** Vrai si l'icône de [festivity] est déjà en place. */
    fun shows(festivity: Festivity?): Boolean = (Festivity.entries + null).all { enabled(it) == (it == festivity) }

    private fun enabled(festivity: Festivity?): Boolean {
        val state = packages.getComponentEnabledSetting(alias(festivity))
        if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return festivity == null
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    private fun set(festivity: Festivity?, on: Boolean) {
        if (enabled(festivity) == on) return
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        packages.setComponentEnabledSetting(alias(festivity), state, PackageManager.DONT_KILL_APP)
    }

    private fun alias(festivity: Festivity?) = ComponentName(context.packageName, "io.github.gmalfray.homing.${aliasName(festivity)}")
}

/** Nom de l'entrée du manifeste qui porte l'icône de [festivity]. */
internal fun aliasName(festivity: Festivity?) = when (festivity) {
    null -> "IconEveryday"
    Festivity.CHRISTMAS -> "IconChristmas"
    Festivity.NEW_YEAR -> "IconNewYear"
    Festivity.VALENTINE -> "IconValentine"
    Festivity.EASTER -> "IconEaster"
    Festivity.MUSIC -> "IconMusic"
    Festivity.BASTILLE -> "IconBastille"
    Festivity.HALLOWEEN -> "IconHalloween"
}
