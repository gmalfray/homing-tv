package io.github.gmalfray.homing.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester

/**
 * Focus de départ d'un écran à rangées chargées en ligne : dès que la rangée du haut est là, elle reçoit le
 * focus. Si une actualisation change la tête de liste avant que l'utilisateur ait bougé, la liste reste calée
 * en haut dans la même image (sans défilement visible) et le focus suit.
 *
 * [firstRowKey] : clé de la rangée de départ (null si elle n'est pas prête). [firstRow] doit être posé sur
 * cette rangée. La demande de focus est répétée image par image, le temps que ses cartes se composent.
 */
@Composable
fun InitialRowFocus(
    firstRowKey: Any?,
    userMoved: Boolean,
    listState: LazyListState,
    firstRow: FocusRequester,
    topIndex: Int = 0,
) {
    val lastKey = remember { arrayOf<Any?>(null) }
    SideEffect {
        if (firstRowKey != null && firstRowKey != lastKey[0]) {
            lastKey[0] = firstRowKey
            if (!userMoved) listState.requestScrollToItem(topIndex)
        }
    }
    LaunchedEffect(firstRowKey, userMoved) {
        if (firstRowKey == null || userMoved) return@LaunchedEffect
        // Deux images d'abord : la liste a pris en compte le nouveau contenu.
        withFrameNanos { }
        repeat(MAX_FRAMES) {
            withFrameNanos { }
            if (runCatching { firstRow.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
}

private const val MAX_FRAMES = 60
