package io.github.gmalfray.homing.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.isoDate
import io.github.gmalfray.homing.longDate

/**
 * « Sorties à venir » : films et séries pas encore sortis (source TMDb, sans l'indexeur), avec leur date à la place
 * de l'année et un repère sur ceux qui sont suivis.
 */
@Composable
fun UpcomingScreen(
    settings: AppSettings,
    scaffold: NavScaffoldFn,
    onOpen: (MediaKind, Int) -> Unit,
) {
    val app = LocalApp.current
    // Les dernières sorties connues restent affichées pendant la mise à jour.
    var upcoming by remember { mutableStateOf(app.tmdb.cachedUpcoming()) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(settings.tmdbApiKey, attempt) {
        if (!settings.tmdbReady) return@LaunchedEffect
        runCatching { app.tmdb.upcoming() }.reported("Sorties à venir · TMDb upcoming")
            .onSuccess { upcoming = it; error = null }
            .onFailure { error = it.readable() }
    }
    val followed = rememberFollowed()
    val rows = remember(upcoming) {
        upcoming?.let { listOf("Bientôt au cinéma" to it.cinema, "Bientôt en numérique" to it.digital, "Nouvelles séries" to it.shows) }
            ?.filter { it.second.isNotEmpty() }
    }

    scaffold(Routes.UPCOMING, true) {
        when {
            !settings.tmdbReady -> CenterMessage("Renseigne la clé TMDb dans Réglages pour voir les sorties à venir.")
            rows == null && error != null -> FailureMessage(error!!) { attempt++ }
            // Hauteur libre : la deuxième rangée dépasse de l'écran au lieu de se tasser.
            rows == null -> Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true)) {
                ScreenTitle()
                AfterShortDelay { Column { repeat(2) { PosterRowSkeleton() } } }
            }
            rows.isEmpty() -> CenterMessage("Aucune sortie annoncée pour le moment.")
            else -> {
                val listState = rememberLazyListState()
                HideClockWhen { listState.canScrollBackward }
                LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
                    itemsIndexed(rows, key = { _, row -> row.first }) { index, (title, items) ->
                        // Le titre de l'écran tient avec la première rangée : y remonter le ramène aussi.
                        Column(if (index == 0) Modifier.returnsToTop(listState) else Modifier) {
                            if (index == 0) ScreenTitle()
                            TmdbRow(
                                title,
                                items,
                                badgeOf = { item -> LibraryBadge.FOLLOWED.takeIf { followed(item.kind, item.id) } },
                                captionOf = { item -> isoDate(item.releaseDate ?: item.firstAirDate)?.let(::longDate) },
                            ) { onOpen(it.kind, it.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenTitle() {
    // Au téléphone, le volet choisi au-dessus dit déjà où l'on est.
    if (LocalIsPhone.current) {
        Spacer(Modifier.height(12.dp))
        return
    }
    Text(
        "Sorties à venir",
        style = MaterialTheme.typography.headlineMedium,
        color = Palette.Text,
        modifier = Modifier.padding(start = LocalScreenPadding.current, top = 12.dp, bottom = 12.dp),
    )
}
