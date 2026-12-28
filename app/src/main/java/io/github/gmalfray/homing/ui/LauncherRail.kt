package io.github.gmalfray.homing.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Images laissées à la carte suivante pour apparaître et prendre le focus. */
private const val WALK_FRAMES = 20

/** Espace entre deux cartes d'une rangée. */
internal val RAIL_SPACING = 16.dp

/**
 * Débord laissé autour des cartes, dans la marge de l'écran : juste de quoi grossir au focus sans être
 * rogné. Plus petit que [RAIL_SPACING], pour qu'aucun bout de la carte voisine n'y apparaisse.
 */
private val RAIL_GUTTER = 8.dp

private val RAIL_CARD_TARGET = 200.dp

/** Nombre de cartes entières entre les deux marges de l'écran, et leur largeur exacte. */
internal data class RailLayout(val count: Int, val cardWidth: Dp)

internal fun railLayout(screenWidth: Dp, screenPadding: Dp): RailLayout {
    val available = screenWidth - screenPadding * 2
    val count = ((available + RAIL_SPACING) / (RAIL_CARD_TARGET + RAIL_SPACING)).roundToInt().coerceAtLeast(1)
    return RailLayout(count, (available - RAIL_SPACING * (count - 1)) / count)
}

@Composable
internal fun rememberRailLayout(): RailLayout {
    val width = LocalConfiguration.current.screenWidthDp.dp
    val pad = LocalScreenPadding.current
    return remember(width, pad) { railLayout(width, pad) }
}

/**
 * Squelette commun des rangées du launcher : titre, puis cartes en défilement horizontal.
 *
 * Navigation : en arrivant sur une rangée par le haut ou le bas, le focus va à la carte qu'on y avait
 * quittée, ou à la première si on n'y est pas encore allé. Sans cela, Compose choisit la carte la plus
 * proche à l'écran, qui dépend du défilement de chaque rangée.
 *
 * Quand la première carte change et que [pinHead] est vrai (l'utilisateur n'a pas encore bougé) ou que la
 * rangée n'a pas été parcourue, la rangée se recale sur son début : sinon la liste reste accrochée à
 * l'ancienne première carte et la nouvelle s'insère à gauche, hors de vue.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun <T> LauncherRail(title: String, items: List<T>, keyOf: (T) -> String, pinHead: Boolean, card: @Composable (T) -> Unit) {
    val headKey = items.firstOrNull()?.let(keyOf)
    val visibleCount = rememberRailLayout().count
    val memory = LocalRailMemory.current
    // Rangée recréée après une fiche : elle rouvre sur la carte qu'on y avait quittée.
    val leftAt = remember { items.indexOfFirst { keyOf(it) == memory?.get(title) } }
    val state = rememberLazyListState((leftAt - visibleCount + 1).coerceAtLeast(0))
    // Carte quittée en dernier (null : rangée jamais parcourue). Conservée quand la rangée sort de l'écran.
    var lastKey by rememberSaveable { mutableStateOf(if (leftAt >= 0) memory?.get(title) else null) }
    // Son rang : si elle vient d'être retirée, le focus revient sur celle qui a pris sa place.
    val lastIndex = remember { intArrayOf(leftAt.coerceAtLeast(0)) }
    var knownHead by rememberSaveable { mutableStateOf(headKey) }
    val hasFocus = remember { booleanArrayOf(false) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    SideEffect {
        val atHead = lastKey == null || lastKey == knownHead
        val gone = lastKey != null && items.none { keyOf(it) == lastKey }
        val headChanged = knownHead != headKey
        if (headChanged) knownHead = headKey
        if ((headChanged && (pinHead || (atHead && !hasFocus[0]))) || (gone && !hasFocus[0])) {
            lastKey = null
            memory?.remove(title)
            state.requestScrollToItem(0)
        }
    }
    val pad = LocalScreenPadding.current
    val scope = rememberCoroutineScope()
    val scroller = remember(state) { RailScroller(state) }
    val lastCard = LocalLastCard.current
    val currentItems by rememberUpdatedState(items)
    val currentVisibleCount by rememberUpdatedState(visibleCount)
    val walk = remember(state) {
        RailWalk(cards = { currentItems.size }) {
            val from = currentItems.indexOfFirst { keyOf(it) == lastKey }
            if (from < 0) return@RailWalk false
            val next = (from + 1) % currentItems.size
            val key = keyOf(currentItems[next])
            // La carte visée doit être à l'écran pour recevoir le focus.
            scroller.reveal(next, currentVisibleCount)
            repeat(WALK_FRAMES) {
                if (requesters[key]?.let { card -> runCatching { card.requestFocus() }.getOrDefault(false) } == true) return@RailWalk true
                withFrameNanos { }
            }
            false
        }
    }
    DisposableEffect(lastCard, walk) { onDispose { if (lastCard.rail === walk) lastCard.rail = null } }
    Column(Modifier.padding(bottom = 18.dp)) {
        Text(LocalRailHeading.current ?: title, style = if (LocalIsPhone.current) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, color = Palette.Text, modifier = Modifier.padding(start = pad, bottom = 2.dp))
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
            LazyRow(
                state = state,
                contentPadding = PaddingValues(horizontal = RAIL_GUTTER, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(RAIL_SPACING),
                modifier = Modifier
                    .padding(horizontal = pad - RAIL_GUTTER)
                    .onFocusChanged { hasFocus[0] = it.hasFocus }
                    .focusProperties {
                        onEnter = {
                            val target = requesters[lastKey]
                                ?: lastKey?.let { requesters[items.getOrNull(lastIndex[0].coerceAtMost(items.lastIndex))?.let(keyOf)] }
                                ?: requesters[headKey]
                            if (target != null) runCatching { target.requestFocus() }
                        }
                        // En bout de rangée, gauche et droite ne sautent pas sur une carte d'une autre rangée.
                        onExit = {
                            if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                        }
                    }
                    .focusGroup(),
            ) {
                itemsIndexed(items, key = { _, it -> keyOf(it) }) { index, item ->
                    val key = keyOf(item)
                    val requester = remember { FocusRequester() }
                    DisposableEffect(key) {
                        requesters[key] = requester
                        onDispose { if (requesters[key] === requester) requesters.remove(key) }
                    }
                    Box(
                        Modifier.focusRequester(requester).onFocusChanged {
                            if (it.hasFocus) {
                                lastKey = key
                                memory?.put(title, key)
                                lastIndex[0] = index
                                lastCard.rail = walk
                                scope.launch { scroller.reveal(index, visibleCount) }
                            }
                        },
                    ) { card(item) }
                }
            }
        }
    }
}

/**
 * Texte à écrire au-dessus de la rangée quand le bandeau porte déjà son nom (voir [LaunchRow.headingUnderBanner]).
 * Vide, la ligne garde sa hauteur : rien ne bouge. Null : le titre de la rangée.
 */
internal val LocalRailHeading = compositionLocalOf<String?> { null }

/**
 * Carte quittée dans chaque rangée, par titre de rangée (null : rien à retenir, dans la recherche). Une liste ne sauvegarde pas l'état de ses éléments
 * sortis de l'écran : sans cette mémoire, ils l'oublieraient quand l'accueil est recréé au retour d'une fiche.
 */
internal val LocalRailMemory = staticCompositionLocalOf<HashMap<String, String>?> { null }

/** Laisse la rangée gérer elle-même son défilement au focus (voir [RailScroller]). */
@OptIn(ExperimentalFoundationApi::class)
private val NoAutoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * Défilement au plus court : la rangée ne bouge que si la carte visée dépasse, et s'arrête toujours sur des
 * cartes entières. Le réglage par défaut d'Android TV cale la carte à 30 % de l'écran et coupe ses voisines
 * aux bords ; il compte aussi le grossissement au focus, ce qui décale la rangée de quelques pixels.
 */
private class RailScroller(private val state: LazyListState) {
    /** Première carte visible une fois le défilement en cours terminé. */
    private var first = 0

    suspend fun reveal(index: Int, visibleCount: Int) {
        if (!state.isScrollInProgress) first = state.firstVisibleItemIndex
        val target = when {
            index < first -> index
            index >= first + visibleCount -> index - visibleCount + 1
            else -> return
        }
        first = target
        state.animateScrollToItem(target)
    }
}
