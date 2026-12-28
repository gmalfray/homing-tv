package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.currentCompositeKeyHashCode
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * Dernier élément visité d'un écran, pour y remettre le focus quand on y revient par Retour. La navigation
 * détruit l'écran quitté : seule sa sauvegarde survit, et sans elle le focus repartirait du premier élément.
 *
 * Un élément est reconnu à sa place dans la composition ; dans une rangée ou une grille, la clé de la carte en
 * fait partie, donc c'est bien le même titre qui est retrouvé.
 */
class ReturnFocus internal constructor(internal var last: Long?) {
    /** Élément visé en ce moment (ou le dernier à l'avoir été). */
    internal var focused: FocusRequester? = null

    /** Élément attendu au retour ; null une fois le focus rendu (ou abandonné). */
    internal var wanted: Long? = last

    /** Attend que l'élément quitté ait repris le focus. Faux s'il n'y en a pas ou s'il n'est plus là. */
    suspend fun awaitRestored(): Boolean {
        if (wanted == null) return false
        repeat(MAX_FRAMES) {
            withFrameNanos { }
            if (wanted == null) return true
        }
        wanted = null
        return false
    }

    internal companion object {
        const val MAX_FRAMES = 45
        val Saver = Saver<ReturnFocus, Long>(save = { it.last }, restore = { ReturnFocus(it) })
    }
}

val LocalReturnFocus = staticCompositionLocalOf<ReturnFocus?> { null }

@Composable
fun rememberReturnFocus(): ReturnFocus = rememberSaveable(saver = ReturnFocus.Saver) { ReturnFocus(null) }

/** À poser sur tout élément qui prend le focus : il est mémorisé, et le reprend au retour sur l'écran. */
@Composable
fun Modifier.returnFocus(): Modifier {
    val memory = LocalReturnFocus.current ?: return this
    val key = currentCompositeKeyHashCode
    val requester = remember { FocusRequester() }
    LaunchedEffect(memory) {
        if (memory.wanted == key) {
            requester.requestWhenReady()
            memory.wanted = null
        }
    }
    return focusRequester(requester).onFocusChanged {
        if (it.isFocused) memory.focused = requester
        if (it.isFocused && memory.wanted == null) memory.last = key
    }
}
