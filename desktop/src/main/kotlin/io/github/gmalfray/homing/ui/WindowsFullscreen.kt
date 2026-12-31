package io.github.gmalfray.homing.ui

import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Function
import com.sun.jna.Pointer

/**
 * Met Homing devant quand il se rouvre après une mise à jour. Windows le refuse à un programme lancé par un autre, sauf juste
 * après une touche : ici Alt. Pas si Homing est déjà devant : la fenêtre prendrait Alt pour ouvrir son menu.
 */
internal fun bringToFront(window: ComposeWindow) {
    fun call(name: String, vararg arguments: Any?) = Function.getFunction("user32", name).invokeInt(arguments)
    // Demandé à Windows : Java se croit parfois active alors qu'elle est derrière.
    if (Function.getFunction("user32", "GetForegroundWindow").invokePointer(emptyArray()) == Pointer(window.windowHandle)) return
    call("keybd_event", VK_MENU, 0, 0, Pointer.NULL)
    call("SetForegroundWindow", Pointer(window.windowHandle))
    call("keybd_event", VK_MENU, 0, KEYEVENTF_KEYUP, Pointer.NULL)
}

private const val VK_MENU = 0x12
private const val KEYEVENTF_KEYUP = 2

/**
 * Plein écran sous Windows : la fenêtre perd son cadre et couvre l'écran. Celui de Java garde la barre de titre, laisse voir
 * le bureau sur les bords et réduit Homing dès qu'une autre fenêtre prend la main.
 */
internal class WindowsFullscreen(window: ComposeWindow) {
    private val handle = Pointer(window.windowHandle)
    private var before: Before? = null

    private class Before(val style: Int, val bounds: IntArray, val maximized: Boolean)

    /** Faux si Windows refuse : la fenêtre n'a alors pas changé. */
    fun enter(): Boolean {
        val maximized = int("IsZoomed", handle) != 0
        if (maximized) int("ShowWindow", handle, SW_RESTORE)
        val bounds = IntArray(4)
        // MONITORINFO : sa taille, l'écran entier, l'écran sans la barre des tâches, un drapeau.
        val screen = IntArray(10).also { it[0] = it.size * Int.SIZE_BYTES }
        val monitor = Function.getFunction("user32", "MonitorFromWindow").invokePointer(arrayOf(handle, MONITOR_NEAREST))
        if (int("GetWindowRect", handle, bounds) == 0 || int("GetMonitorInfoW", monitor, screen) == 0) return false
        val style = int("GetWindowLongW", handle, GWL_STYLE)
        before = Before(style, bounds, maximized)
        int("SetWindowLongW", handle, GWL_STYLE, style and FRAME.inv())
        place(screen.copyOfRange(1, 5))
        return true
    }

    fun leave() {
        val old = before ?: return
        before = null
        int("SetWindowLongW", handle, GWL_STYLE, old.style)
        place(old.bounds)
        if (old.maximized) int("ShowWindow", handle, SW_MAXIMIZE)
    }

    /** [edges] : gauche, haut, droite, bas. */
    private fun place(edges: IntArray) {
        val (left, top, right, bottom) = edges
        int("SetWindowPos", handle, Pointer.NULL, left, top, right - left, bottom - top, SWP_NOZORDER or SWP_FRAMECHANGED)
    }

    private fun int(name: String, vararg arguments: Any?): Int = Function.getFunction("user32", name).invokeInt(arguments)

    private companion object {
        const val GWL_STYLE = -16

        /** WS_CAPTION et WS_THICKFRAME : barre de titre et bords. */
        const val FRAME = 0x00C00000 or 0x00040000
        const val SW_MAXIMIZE = 3
        const val SW_RESTORE = 9
        const val MONITOR_NEAREST = 2
        const val SWP_NOZORDER = 0x4
        const val SWP_FRAMECHANGED = 0x20
    }
}
