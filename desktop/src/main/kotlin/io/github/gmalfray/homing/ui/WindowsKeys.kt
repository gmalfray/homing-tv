package io.github.gmalfray.homing.ui

import com.sun.jna.Function
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary.StdCallCallback

internal fun interface EachWindow : StdCallCallback {
    fun callback(handle: Pointer, data: Pointer?): Boolean
}

/** Fond noir pour les fenêtres de Chromium dans la fenêtre [handle] : Windows les peint en blanc avant leur première image. */
internal fun darkenChromium(handle: Long) {
    val black = Function.getFunction("gdi32", "GetStockObject").invokePointer(arrayOf(BLACK_BRUSH))
    val name = CharArray(64)
    val each = EachWindow { child, _ ->
        val length = Function.getFunction("user32", "GetClassNameW").invokeInt(arrayOf(child, name, name.size))
        val title = String(name, 0, length)
        if (title.startsWith("Cef") || title.startsWith("Chrome")) {
            Function.getFunction("user32", "SetClassLongPtrW").invokePointer(arrayOf(child, GCLP_HBRBACKGROUND, black))
        }
        true
    }
    Function.getFunction("user32", "EnumChildWindows").invokeInt(arrayOf(Pointer(handle), each, Pointer.NULL))
}

private const val BLACK_BRUSH = 4
private const val GCLP_HBRBACKGROUND = -10

/**
 * Échap, F11 et espace pendant une bande-annonce sous Windows. Chromium y a sa propre fenêtre, sur son propre fil : selon le dernier
 * clic, ces touches vont à Java, à la page, ou à la bordure de Chromium, qui les perd. Elles sont donc prises avant, sur les deux
 * fils de Homing, et jamais dans une autre application.
 */
internal class WindowsKeys(private val onKey: (Int) -> Unit) {
    internal fun interface Hook : StdCallCallback {
        fun callback(code: Int, key: Pointer?, info: Pointer?): Pointer?
    }

    // Gardé ici : Windows l'appelle encore après la fin de [watch].
    private val hook = Hook { code, key, info ->
        val value = Pointer.nativeValue(key).toInt()
        if (code < 0 || value !in KEYS) call("CallNextHookEx").invokePointer(arrayOf(Pointer.NULL, code, key, info))
        else {
            // Chromium regarde chaque touche avant de la prendre : arrêtée ici dès le premier regard, elle ne revient pas.
            // Bit 31 : touche relâchée. Bit 30 : déjà enfoncée, donc une répétition.
            val state = Pointer.nativeValue(info)
            if (state and 0xC0000000L == 0L) onKey(value)
            Pointer.createConstant(1)
        }
    }
    private val hooks = mutableListOf<Pointer>()
    private var closed = false

    /** Fil qui tient la fenêtre [handle]. */
    fun watchWindow(handle: Long) = watch(call("GetWindowThreadProcessId").invokeInt(arrayOf(Pointer(handle), Pointer.NULL)))

    /** Fil d'où vient l'appel. */
    fun watchCurrentThread() = watch(Function.getFunction("kernel32", "GetCurrentThreadId").invokeInt(emptyArray()))

    @Synchronized
    private fun watch(thread: Int) {
        if (closed) return
        call("SetWindowsHookExW").invokePointer(arrayOf(WH_KEYBOARD, hook, Pointer.NULL, thread))?.let(hooks::add)
    }

    @Synchronized
    fun close() {
        closed = true
        hooks.forEach { call("UnhookWindowsHookEx").invokeInt(arrayOf(it)) }
        hooks.clear()
    }

    private fun call(name: String) = Function.getFunction("user32", name)

    private companion object {
        const val WH_KEYBOARD = 2

        /** Échap, F11, espace : mêmes numéros que ceux de Java. */
        val KEYS = intArrayOf(0x1B, 0x7A, 0x20)
    }
}
