package io.github.gmalfray.homing.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.gmalfray.homing.data.tmdb.MediaKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ouvre la bande-annonce en interne (lecteur plein écran de Homing), défini dans MainActivity. */
val LocalTrailerPlayer = staticCompositionLocalOf<(String) -> Unit> { {} }

private enum class TrailerState { Idle, Resolving, None, Failed }

/**
 * Bouton « Bande-annonce » autonome : il cherche une bande-annonce, en français de préférence,
 * et la joue dans le lecteur intégré de Homing. Son libellé dit ce qui se passe, et si ce n'est qu'un teaser :
 * la recherche part donc dès l'affichage de la fiche (réponse gardée en mémoire, l'appui ne la refait pas).
 * Sans rien à lire, il reste là, grisé : le retirer ferait perdre la sélection, souvent posée dessus à l'ouverture.
 */
@Composable
fun TrailerButton(kind: MediaKind, title: String, year: Int?, tmdbId: Int?, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val playTrailer = LocalTrailerPlayer.current
    val scope = rememberCoroutineScope()
    var state by remember(title, tmdbId) { mutableStateOf(TrailerState.Idle) }

    var teaser by remember(title, tmdbId) { mutableStateOf(false) }
    LaunchedEffect(kind, title, year, tmdbId) {
        val found = runCatching { app.tmdb.trailer(kind, title, year, tmdbId) }
        // Un appui pendant la recherche mène la suite lui-même.
        if (found.isSuccess && state == TrailerState.Idle) {
            val trailer = found.getOrNull()
            if (trailer == null) state = TrailerState.None else teaser = trailer.teaser
        }
    }

    // Une panne ne dit pas qu'il n'y a rien : le bouton redevient utilisable au bout de quelques secondes.
    LaunchedEffect(state) {
        if (state == TrailerState.Failed) {
            delay(4000)
            state = TrailerState.Idle
        }
    }

    val label = when (state) {
        TrailerState.Resolving -> "Recherche…"
        TrailerState.None -> "Pas de bande-annonce"
        TrailerState.Failed -> "Recherche impossible"
        TrailerState.Idle -> if (teaser) "Teaser" else "Bande-annonce"
    }
    CircleActionButton(Icons.Default.Movie, label, {
        if (state == TrailerState.Resolving || state == TrailerState.None) return@CircleActionButton
        state = TrailerState.Resolving
        scope.launch {
            val found = runCatching { app.tmdb.trailer(kind, title, year, tmdbId) }
            val trailer = found.getOrNull()
            if (trailer == null) {
                state = if (found.isSuccess) TrailerState.None else TrailerState.Failed
            } else {
                teaser = trailer.teaser
                playTrailer(trailer.key)
                state = TrailerState.Idle
            }
        }
    }, modifier, dimmed = state == TrailerState.None)
}
