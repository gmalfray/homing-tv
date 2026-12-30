package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.awt.Dimension
import java.awt.Window
import javax.swing.Timer

/** La fenêtre de l'app et son plein écran. */
internal class WindowFrame(private val state: WindowState) {
    private var before = WindowPlacement.Floating
    private var size: Dimension? = null
    var window: Window? = null
    var full by mutableStateOf(false)
        private set

    fun toggle() {
        if (full) {
            state.placement = before
            // Certains bureaux rendent une fenêtre plus haute de sa barre de titre, un peu après la sortie du plein
            // écran : la taille est remise quand ils ont fini.
            if (before == WindowPlacement.Floating) {
                Timer(SETTLE_MS) { if (!full) window?.size = size }.apply { isRepeats = false }.start()
            }
        } else {
            before = state.placement
            size = window?.size
            state.placement = WindowPlacement.Fullscreen
        }
        full = !full
    }
}

private const val SETTLE_MS = 400

internal val LocalFullscreen = staticCompositionLocalOf<WindowFrame> { error("Fenêtre absente") }
