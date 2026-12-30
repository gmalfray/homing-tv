package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState

/** La fenêtre de l'app et son plein écran. */
internal class WindowFrame(private val state: WindowState) {
    private var before = WindowPlacement.Floating
    private var size = state.size
    var full by mutableStateOf(false)
        private set

    fun toggle() {
        if (full) {
            state.placement = before
            // Certains bureaux rendent une fenêtre un peu plus haute qu'avant.
            if (before == WindowPlacement.Floating) state.size = size
        } else {
            before = state.placement
            size = state.size
            state.placement = WindowPlacement.Fullscreen
        }
        full = !full
    }
}

internal val LocalFullscreen = staticCompositionLocalOf<WindowFrame> { error("Fenêtre absente") }
