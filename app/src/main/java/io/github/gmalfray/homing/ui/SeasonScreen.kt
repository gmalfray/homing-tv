package io.github.gmalfray.homing.ui

import android.os.SystemClock
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.search.MovieGenres
import io.github.gmalfray.homing.data.search.seasonalPick
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.text.Collator
import java.time.LocalDate
import java.util.Locale

/** Tris de la sélection du moment. */
internal enum class SeasonSort(val label: String) {
    POPULAR("Populaires"),
    AZ("A → Z"),
    NOTE("Mieux notés"),
    YEAR("Année"),
}

/** [films] rangés selon [sort] ; ils arrivent de TMDb du plus au moins populaire. */
internal fun sortSeason(films: List<TmdbItem>, sort: SeasonSort): List<TmdbItem> = when (sort) {
    SeasonSort.POPULAR -> films
    SeasonSort.AZ -> Collator.getInstance(Locale.FRENCH).let { order -> films.sortedWith { a, b -> order.compare(a.displayTitle, b.displayTitle) } }
    SeasonSort.NOTE -> films.sortedByDescending(::fairRating)
    SeasonSort.YEAR -> films.sortedByDescending { it.releaseDate.orEmpty() }
}

/** Note ramenée vers la moyenne quand peu de gens ont voté : un film confidentiel ne passe pas devant « La vie est belle ». */
private fun fairRating(film: TmdbItem): Double =
    (film.voteAverage * film.voteCount + AVERAGE_RATING * TRUSTED_VOTES) / (film.voteCount + TRUSTED_VOTES)

private const val AVERAGE_RATING = 6.5
private const val TRUSTED_VOTES = 500

/** Genres à proposer en filtre : ceux que partagent plusieurs [films], mais pas tous. */
internal fun seasonGenres(films: List<TmdbItem>): List<Pair<Int, String>> {
    val counts = films.flatMap { it.genreIds }.groupingBy { it }.eachCount()
    return MovieGenres.filter { (id, _) -> (counts[id] ?: 0) in MIN_FILMS_PER_GENRE until films.size }
}

private const val MIN_FILMS_PER_GENRE = 3

/** Films du moment de l'année (Noël, Saint-Valentin...), en grille à trier et à filtrer comme une bibliothèque. */
@Composable
fun SeasonScreen(
    settings: AppSettings,
    scaffold: NavScaffoldFn,
    onOpen: (MediaKind, Int) -> Unit,
) {
    val app = LocalApp.current
    // Gardée au retour d'une fiche, même si la date a changé entre-temps.
    val pick = rememberSaveable { mutableStateOf(seasonalPick(LocalDate.now())) }.value
    var films by remember { mutableStateOf(pick?.let { app.tmdb.cachedSeasonal(it) }) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(settings.tmdbApiKey, attempt) {
        if (pick == null || !settings.tmdbReady) return@LaunchedEffect
        runCatching { app.tmdb.seasonal(pick) }.reported("Films de saison · TMDb discover")
            .onSuccess { films = it; error = null }
            .onFailure { error = it.readable() }
    }
    var sort by rememberSaveable { mutableStateOf(SeasonSort.POPULAR) }
    var genre by rememberSaveable { mutableStateOf<Int?>(null) }
    val all = films
    val genres = remember(all) { seasonGenres(all.orEmpty()) }
    // Un genre absent de la liste mise à jour ne doit pas la vider sans puce à décocher.
    val wanted = genre?.takeIf { id -> genres.any { it.first == id } }
    val shown = remember(all, sort, wanted) { sortSeason(all.orEmpty().filter { wanted == null || wanted in it.genreIds }, sort) }
    val badgeOf = rememberLibraryBadges(settings, released = emptyList(), others = all.orEmpty())

    // Comme dans une bibliothèque : un double appui sur Haut ramène aux filtres.
    val filtersFocus = remember { FocusRequester() }
    var lastUpAt by remember { mutableLongStateOf(0L) }

    scaffold(Routes.SEASON, true) {
        when {
            pick == null -> CenterMessage("Pas de sélection en ce moment : elle revient à la prochaine fête.")
            !settings.tmdbReady -> CenterMessage("Renseigne la clé TMDb dans Réglages pour voir la sélection du moment.")
            else -> Column(
                Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionUp) return@onPreviewKeyEvent false
                    val now = SystemClock.uptimeMillis()
                    val twice = now - lastUpAt in 1..DOUBLE_PRESS_MS
                    lastUpAt = if (twice) 0L else now
                    if (twice) runCatching { filtersFocus.requestFocus() }
                    twice
                },
            ) {
                Text(
                    pick.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Palette.Text,
                    modifier = Modifier.padding(start = LocalScreenPadding.current, top = 12.dp, bottom = 4.dp),
                )
                if (!all.isNullOrEmpty()) {
                    Column(
                        Modifier.padding(vertical = 10.dp).focusRequester(filtersFocus).focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FacetRow("Trier", reserveClockGutter = true) {
                            items(SeasonSort.entries, key = { it.name }) { FilterChip(it.label, selected = it == sort) { sort = it } }
                        }
                        if (genres.isNotEmpty()) FacetRow("Filtrer") {
                            item { FilterChip("Tous les genres", selected = wanted == null) { genre = null } }
                            items(genres, key = { it.first }) { (id, name) -> FilterChip(name, selected = wanted == id) { genre = id } }
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    when {
                        all.isNullOrEmpty() && error != null -> FailureMessage(error!!) { attempt++ }
                        all == null -> PosterGridSkeleton()
                        all.isEmpty() -> CenterMessage("Aucun film trouvé pour cette sélection.")
                        // Une position par tri et filtre : en changer repart du haut, revenir d'une fiche non.
                        else -> key(sort, wanted) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(150.dp),
                                contentPadding = PaddingValues(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 8.dp, bottom = 40.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalArrangement = Arrangement.spacedBy(22.dp),
                            ) {
                                items(shown, key = { it.id }) { film ->
                                    TmdbPosterCard(film, onClick = { onOpen(film.kind, film.id) }, modifier = Modifier.fillMaxWidth(), badge = badgeOf(film))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
