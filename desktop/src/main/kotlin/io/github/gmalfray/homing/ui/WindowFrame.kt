package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import io.github.gmalfray.homing.Os
import io.github.gmalfray.homing.system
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
    private var toggledAt = -REPEAT_MS

    /** Seulement sous Windows, et seulement en plein écran. */
    private var windows by mutableStateOf<WindowsFullscreen?>(null)

    /** Null dès que la fenêtre se ferme : l'interroger ensuite fait planter Skiko. */
    private val live: ComposeWindow? get() = window?.takeIf { it.isDisplayable }

    /** Numéro de la fenêtre pour Windows ; null sur les autres systèmes. */
    val windowsHandle: Long? get() = if (system == Os.WINDOWS) live?.windowHandle else null

    /** La fenêtre a le dernier mot : [state] peut la croire sortie du plein écran quand le bureau a changé de vue. */
    val full: Boolean
        get() {
            val known = state.placement == WindowPlacement.Fullscreen
            return known || windows != null || live?.placement == WindowPlacement.Fullscreen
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

    /** Une touche gardée enfoncée ou un geste répété ne compte qu'une fois : le bureau n'a pas encore répondu au premier. */
    fun toggle() {
        val now = uptimeMs()
        if (settling != null || now - toggledAt < REPEAT_MS) return
        toggledAt = now
        if (full) leave() else enter()
    }

    fun exit() { if (full) leave() }

    private fun enter() {
        if (system == Os.WINDOWS) {
            windows = live?.let(::WindowsFullscreen)?.takeIf { it.enter() }
            return
        }
        before = state.placement
        noteNormal()
        state.placement = WindowPlacement.Fullscreen
    }

    /**
     * Toujours par la fenêtre normale : demander « agrandie » ne fait pas sortir du plein écran. Le bureau répond ensuite
     * à son rythme, parfois en changeant la taille ou l'état demandés : ils sont vérifiés, et redemandés s'il le faut.
     */
    private fun leave() {
        val w = live ?: return
        windows?.let {
            it.leave()
            windows = null
            return
        }
        settled()
        state.placement = WindowPlacement.Floating
        w.placement = WindowPlacement.Floating
        val maximize = before == WindowPlacement.Maximized
        var checks = 0
        var good = 0
        var askedAt = -REPLY_CHECKS
        var resizes = 0
        var sized = false
        settling = Timer(CHECK_MS) {
            val now = live
            if (now == null || ++checks > MAX_CHECKS) return@Timer settled()
            val asWanted = if (sized) now.placement == WindowPlacement.Maximized
            else now.placement == WindowPlacement.Floating && (normal == null || now.bounds == normal)
            good = if (asWanted) good + 1 else 0
            val replied = checks - askedAt >= REPLY_CHECKS
            when {
                sized && good >= STEADY_CHECKS -> settled()
                // Deux demandes de taille au plus : au-delà, c'est le bureau ou l'utilisateur qui en veut une autre.
                !sized && (good >= STEADY_CHECKS || (replied && resizes == MAX_RESIZES)) -> if (maximize) { sized = true; good = 0; askedAt = -REPLY_CHECKS } else settled()
                asWanted || !replied -> Unit
                sized -> {
                    askedAt = checks
                    // Une seule des deux voies à la fois : sous Linux, Java demande d'inverser l'état agrandi, et une
                    // seconde demande annule la première.
                    if (state.placement != WindowPlacement.Maximized) state.placement = WindowPlacement.Maximized
                    else now.placement = WindowPlacement.Maximized
                }
                else -> { askedAt = checks; resizes++; normal?.let { now.bounds = it } }
            }
        }.apply { start() }
    }

    private fun settled() {
        settling?.stop()
        settling = null
    }
}

private const val NOTE_MS = 300
private const val REPEAT_MS = 500L
private const val CHECK_MS = 100
private const val STEADY_CHECKS = 3

/** Temps laissé au bureau pour répondre à une demande, en vérifications. */
private const val REPLY_CHECKS = 5
private const val MAX_RESIZES = 2
private const val MAX_CHECKS = 30

internal val LocalFullscreen = staticCompositionLocalOf<WindowFrame> { error("Fenêtre absente") }
