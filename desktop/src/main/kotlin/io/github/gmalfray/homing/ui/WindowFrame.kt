package io.github.gmalfray.homing.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.awt.Rectangle
import java.awt.Window
import javax.swing.Timer

/** La fenêtre de l'app et son plein écran. */
internal class WindowFrame(private val state: WindowState) {
    private var before = WindowPlacement.Floating
    private var bounds: Rectangle? = null
    var window: Window? = null

    /** Lu sur la fenêtre, et non retenu à part : le bureau peut aussi en sortir de lui-même. */
    val full: Boolean get() = state.placement == WindowPlacement.Fullscreen

    fun toggle() {
        if (full) {
            state.placement = before
            // Certains bureaux rendent une fenêtre plus haute de sa barre de titre ou déplacée, un peu après la sortie
            // du plein écran : sa place est remise quand ils ont fini.
            if (before == WindowPlacement.Floating) {
                Timer(SETTLE_MS) { if (!full) bounds?.let { window?.bounds = it } }.apply { isRepeats = false }.start()
            }
        } else {
            before = state.placement
            bounds = window?.bounds
            state.placement = WindowPlacement.Fullscreen
        }
    }
}

private const val SETTLE_MS = 400

internal val LocalFullscreen = staticCompositionLocalOf<WindowFrame> { error("Fenêtre absente") }
