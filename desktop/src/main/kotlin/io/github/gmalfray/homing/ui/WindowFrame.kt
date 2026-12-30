package io.github.gmalfray.homing.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import javax.swing.Timer

/** La fenêtre de l'app et son plein écran. À n'utiliser que depuis le fil de l'écran. */
internal class WindowFrame(private val state: WindowState) {
    private var window: ComposeWindow? = null

    /** Place de la fenêtre quand elle n'est ni agrandie ni en plein écran. */
    private var normal: Rectangle? = null
    private var before = WindowPlacement.Floating
    private var settling: Timer? = null

    /** Null dès que la fenêtre se ferme : l'interroger ensuite fait planter Skiko. */
    private val live: ComposeWindow? get() = window?.takeIf { it.isDisplayable }

    /** La fenêtre a le dernier mot : [state] peut la croire sortie du plein écran quand le bureau a changé de vue. */
    val full: Boolean
        get() {
            val known = state.placement == WindowPlacement.Fullscreen
            return known || live?.placement == WindowPlacement.Fullscreen
        }

    fun attach(window: ComposeWindow) {
        this.window = window
        // Un peu après chaque changement : la nouvelle taille arrive parfois avant l'état « agrandie ».
        val note = Timer(NOTE_MS) { noteNormal() }.apply { isRepeats = false }
        window.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = note.restart()
            override fun componentMoved(e: ComponentEvent) = note.restart()
        })
    }

    private fun noteNormal() {
        val w = live ?: return
        if (settling == null && !full && w.placement == WindowPlacement.Floating) normal = w.bounds
    }

    fun toggle() = if (full) leave() else enter()

    private fun enter() {
        // Sortie à peine finie : la vraie place de la fenêtre est celle d'avant cette sortie.
        if (settling != null) settled()
        else {
            before = state.placement
            noteNormal()
        }
        state.placement = WindowPlacement.Fullscreen
    }

    /**
     * Toujours par la fenêtre normale : demander « agrandie » ne fait pas sortir du plein écran. Le bureau répond ensuite
     * à son rythme, parfois en changeant la taille ou l'état demandés : ils sont vérifiés, et redemandés s'il le faut.
     */
    private fun leave() {
        val w = live ?: return
        settled()
        state.placement = WindowPlacement.Floating
        w.placement = WindowPlacement.Floating
        var checks = 0
        var good = 0
        var sized = normal == null
        settling = Timer(CHECK_MS) {
            val now = live
            if (now == null || ++checks > MAX_CHECKS) return@Timer settled()
            val asWanted = when {
                !sized || before != WindowPlacement.Maximized -> now.placement == WindowPlacement.Floating && (normal == null || now.bounds == normal)
                else -> now.placement == WindowPlacement.Maximized && state.placement == WindowPlacement.Maximized
            }
            if (asWanted) {
                if (++good < STEADY_CHECKS) return@Timer
                if (sized || before != WindowPlacement.Maximized) return@Timer settled()
                sized = true
            }
            good = 0
            // Un bureau qui impose sa propre taille ne doit pas empêcher d'agrandir.
            if (checks >= MAX_SIZING) sized = true
            if (sized && before == WindowPlacement.Maximized) {
                state.placement = WindowPlacement.Maximized
                now.placement = WindowPlacement.Maximized
            } else {
                normal?.let { now.bounds = it }
            }
        }.apply { start() }
    }

    private fun settled() {
        settling?.stop()
        settling = null
    }
}

private const val NOTE_MS = 300
private const val CHECK_MS = 100
private const val STEADY_CHECKS = 3
private const val MAX_SIZING = 10
private const val MAX_CHECKS = 30

internal val LocalFullscreen = staticCompositionLocalOf<WindowFrame> { error("Fenêtre absente") }
