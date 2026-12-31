package io.github.gmalfray.homing.ui

import com.sun.jna.Function
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary.StdCallCallback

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
        System.err.println("ESSAI touche code=$code key=$value info=${Pointer.nativeValue(info).toString(16)} fil=${Thread.currentThread().name}")
        if (code < 0 || value !in KEYS) call("CallNextHookEx").invokePointer(arrayOf(Pointer.NULL, code, key, info))
        else {
            // Bit 31 : touche relâchée. Bit 30 : déjà enfoncée, donc une répétition.
            val state = Pointer.nativeValue(info)
            if (code == 0 && state and 0xC0000000L == 0L) onKey(value)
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
        val h = call("SetWindowsHookExW").invokePointer(arrayOf(WH_KEYBOARD, hook, Pointer.NULL, thread))
        System.err.println("ESSAI crochet fil=$thread resultat=$h erreur=${com.sun.jna.Native.getLastError()}")
        h?.let(hooks::add)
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
