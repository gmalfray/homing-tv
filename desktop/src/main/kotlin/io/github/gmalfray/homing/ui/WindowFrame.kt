package io.github.gmalfray.homing.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.awt.Rectangle
import javax.swing.Timer

/** La fenêtre de l'app et son plein écran. À n'utiliser que depuis le fil de l'écran. */
internal class WindowFrame(private val state: WindowState) {
    private var before = WindowPlacement.Floating
    private var bounds: Rectangle? = null
    private var settling: Timer? = null
    var window: ComposeWindow? = null

    /** La fenêtre a le dernier mot : [state] peut la croire sortie du plein écran quand le bureau a changé de vue. */
    val full: Boolean
        get() {
            val known = state.placement == WindowPlacement.Fullscreen
            return known || window?.placement == WindowPlacement.Fullscreen
        }

    fun toggle() = if (full) leave() else enter()

    private fun enter() {
        // Sortie à peine finie : la vraie place de la fenêtre est celle d'avant cette sortie.
        if (settling?.isRunning == true) settling?.stop()
        else {
            before = state.placement
            bounds = window?.bounds
        }
        state.placement = WindowPlacement.Fullscreen
    }

    private fun leave() {
        // Toujours par la fenêtre normale : demander « agrandie » ne fait pas sortir du plein écran.
        state.placement = WindowPlacement.Floating
        window?.placement = WindowPlacement.Floating
        // Certains bureaux rendent une fenêtre plus haute de sa barre de titre ou déplacée, un peu après la sortie :
        // sa place est remise quand ils ont fini.
        settling = Timer(SETTLE_MS) {
            if (before == WindowPlacement.Maximized) state.placement = WindowPlacement.Maximized
            else bounds?.let { window?.bounds = it }
        }.apply { isRepeats = false; start() }
    }
}

private const val SETTLE_MS = 400

internal val LocalFullscreen = staticCompositionLocalOf<WindowFrame> { error("Fenêtre absente") }
