package io.github.gmalfray.homing

import android.content.Context

/**
 * Retient si Homing est à l'écran, pour y revenir après une mise à jour : Android l'arrête alors sans prévenir.
 * Seul un départ voulu (autre app ouverte) compte comme une sortie : sous l'économiseur d'écran, Homing est
 * toujours là.
 */
internal class OnScreen(context: Context) {
    private val prefs = context.getSharedPreferences("on_screen", Context.MODE_PRIVATE)

    /** Vrai tant que rien n'a été retenu : la version précédente de Homing ne le faisait pas. */
    var homing: Boolean
        get() = prefs.getBoolean(KEY, true)
        set(value) {
            if (!prefs.contains(KEY) || homing != value) prefs.edit().putBoolean(KEY, value).apply()
        }

    private companion object {
        const val KEY = "homing"
    }
}
