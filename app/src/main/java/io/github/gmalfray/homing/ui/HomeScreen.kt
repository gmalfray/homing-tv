package io.github.gmalfray.homing.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbNetwork
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Accueil du téléphone. Sur télé, l'accueil est celui du launcher (voir LauncherScreen). */
@Composable
fun HomeScreen(
    settings: AppSettings,
    libraries: List<PlexDirectory>,
    /** Faux tant que Plex n'a pas donné la liste des bibliothèques : on garde le squelette. */
    librariesReady: Boolean,
    scaffold: NavScaffoldFn,
    onOpen: (String) -> Unit,
    onConfigure: () -> Unit = {},
    onOpenDiscover: (MediaKind, Int) -> Unit = { _, _ -> },
) {
    val app = LocalApp.current
    // État et chargements dans un ViewModel (voir HomeViewModel) : ils survivent à l'ouverture d'une fiche.
    val model: HomeViewModel = viewModel { HomeViewModel(app) }
    val feed by model.feed.collectAsStateWithLifecycle()
    val pulling by model.pulling.collectAsStateWithLifecycle()
    val onDeck = feed.onDeck
    val recents = feed.recents
    val topWatched = feed.topWatched
    val trending = feed.trending
    val cinema = feed.cinema
    val upcoming = feed.upcoming
    val error = feed.error
    // Contenu d'un autre serveur ou d'autres bibliothèques encore en mémoire : squelette jusqu'au rechargement.
    val loaded = librariesReady && feed.loaded && feed.key == HomeViewModel.feedKey(settings.plexServerUrl, libraries)
    // Titre de « Ma liste » : sa fiche dans la bibliothèque s'il y est, sinon celle des Nouveautés.
    val scope = rememberCoroutineScope()
    var openingListed by remember { mutableStateOf<Job?>(null) }
    fun openListed(item: TmdbItem) {
        if (openingListed?.isActive == true) return
        openingListed = scope.launch {
            val entry = app.watchlist.flow.first()?.firstOrNull { it.tmdbId == item.id && it.kind == item.kind }
            val route = entry?.let { app.watchlistRoute(it) }
            if (route?.startsWith("details/") == true) onOpen(route.removePrefix("details/")) else onOpenDiscover(item.kind, item.id)
        }
    }
    val followed = rememberFollowed()
    val badgeOf = rememberLibraryBadges(settings, released = emptyList(), others = remember(feed.watchlist, feed.season, feed.themedFilms, feed.themedShows, trending, cinema) {
        feed.season.items + feed.themedFilms.items + feed.themedShows.items + trending + cinema + feed.watchlist
    })
    // Titre dont on demande le retrait de « Reprendre » (confirmation avant l'appel Plex).
    var removeTarget by remember { mutableStateOf<PlexItem?>(null) }
    // Dès qu'il y a de quoi afficher, l'ident de démarrage peut s'effacer.
    LaunchedEffect(loaded) { if (loaded) app.firstContentReady.value = true }
    // Recharge au retour sur l'écran (la rangée « Reprendre » change après une lecture), et quand les
    // bibliothèques ou la clé TMDb changent. Le ViewModel ne recharge que ce qui est périmé.
    LifecycleResumeEffect(libraries, librariesReady, settings.plexServerUrl, settings.tmdbReady) {
        if (librariesReady) model.refresh(settings, libraries)
        onPauseOrDispose { }
    }

    AutoRetry(loaded && error != null) { model.refresh(settings, libraries, force = true) }

    val festive = rememberFestiveShow()
    scaffold(Routes.HOME, true) {
      Box(Modifier.fillMaxSize().background(Palette.Night)) {
        PullToRefresh(pulling, enabled = loaded, onRefresh = { model.pull(settings, libraries) }) {
            val empty = onDeck.isEmpty() && recents.values.all { it.isEmpty() }
            when {
                !loaded -> HomeSkeleton()
                empty && error != null -> FailureMessage(error, autoRetry = false) { model.refresh(settings, libraries, force = true) }
                // Dans une liste, pour que le geste de rafraîchissement marche aussi ici.
                empty -> LazyColumn(Modifier.fillMaxSize()) {
                    item { CenterMessage("La bibliothèque est vide pour l'instant.", Modifier.fillParentMaxSize()) }
                }
                else -> {
                    // Données disponibles par rangée (seulement celles qui ont du contenu)…
                    val railData = buildMap<String, HomeRow> {
                        if (onDeck.isNotEmpty()) put(RAIL_DECK, HomeRow.Deck(onDeck))
                        if (feed.watchlist.isNotEmpty()) put(RAIL_WATCHLIST, HomeRow.Tmdb(RAIL_WATCHLIST, WATCHLIST_TITLE, feed.watchlist))
                        if (topWatched.isNotEmpty()) put(RAIL_TOP, HomeRow.Top(topWatched))
                        libraries.forEach { library ->
                            val recent = recents[library.key].orEmpty()
                            if (recent.isNotEmpty()) put(railLib(library.key), HomeRow.Library(library, recent))
                        }
                        if (upcoming.isNotEmpty()) put(RAIL_UPCOMING, HomeRow.Upcoming(RAIL_UPCOMING, UPCOMING_TITLE, upcoming))
                        if (feed.releases.isNotEmpty()) put(RAIL_RELEASES, HomeRow.Upcoming(RAIL_RELEASES, RELEASES_TITLE, feed.releases))
                        if (feed.season.items.isNotEmpty()) put(RAIL_SEASON, HomeRow.Tmdb(RAIL_SEASON, feed.season.pick?.title ?: SEASON_TITLE, feed.season.items))
                        if (feed.themedFilms.items.isNotEmpty()) put(RAIL_THEMED_FILMS, HomeRow.Tmdb(RAIL_THEMED_FILMS, THEMED_FILMS_TITLE, feed.themedFilms.items))
                        if (feed.themedShows.items.isNotEmpty()) put(RAIL_THEMED_SHOWS, HomeRow.Tmdb(RAIL_THEMED_SHOWS, THEMED_SHOWS_TITLE, feed.themedShows.items))
                        if (trending.isNotEmpty()) put(RAIL_TRENDING, HomeRow.Tmdb("trending", "Tendances cette semaine", trending))
                        if (cinema.isNotEmpty()) put(RAIL_CINEMA, HomeRow.Tmdb("cinema", "Au cinéma en ce moment", cinema))
                    }
                    // …puis l'ordre et les masquages choisis par l'utilisateur.
                    val rows = orderedRailIds(allRails(libraries), settings.homeRows).mapNotNull { railData[it] }
                    val listState = rememberLazyListState()
                    // L'avis « Plex ne répond pas » s'ajoute tout en haut : il doit se voir sans remonter.
                    StayAtStart(listState, error != null)
                    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(top = if (festive != null) GARLAND_HEIGHT + 8.dp else 20.dp, bottom = 40.dp)) {
                        if (error != null) item("status") {
                            StatusNote("Plex ne répond pas. Nouvel essai automatique.", Modifier.padding(start = LocalScreenPadding.current, bottom = 12.dp))
                        }
                        item("configure") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = LocalScreenPadding.current).padding(bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                PillButton("Organiser l'accueil", onConfigure, icon = Icons.Default.Tune)
                                festive?.let { Text(it.day.greeting, style = MaterialTheme.typography.titleMedium, color = Palette.Beacon, maxLines = 1) }
                            }
                        }
                        items(rows, key = { it.key }) { row ->
                            when (row) {
                                is HomeRow.Deck ->
                                    PosterRow("Reprendre", row.items, settings, { onOpen(it.ratingKey) }, onLongClick = { removeTarget = it })
                                is HomeRow.Top ->
                                    PosterRow("Les plus vus", row.items, settings, { onOpen(it.grandparentRatingKey ?: it.ratingKey) })
                                is HomeRow.Library ->
                                    if (row.library.type == "show") {
                                        // Le serveur groupe déjà comme Plex (saison/série/épisode) : on affiche tel quel.
                                        // Un clic ouvre la série.
                                        PosterRow(
                                            "Ajouts récents · ${row.library.title}",
                                            row.items,
                                            settings,
                                            onOpen = { onOpen(it.grandparentRatingKey ?: it.parentRatingKey ?: it.ratingKey) },
                                        )
                                    } else {
                                        PosterRow("Ajouts récents · ${row.library.title}", row.items, settings, { onOpen(it.ratingKey) })
                                    }
                                is HomeRow.Tmdb ->
                                    TmdbRow(row.title, row.items, badgeOf = badgeOf, onOpen = { if (row.id == RAIL_WATCHLIST) openListed(it) else onOpenDiscover(it.kind, it.id) })
                                is HomeRow.Upcoming ->
                                    UpcomingRow(
                                        row.title,
                                        row.items,
                                        onOpen = { if (it.plexRatingKey != null) onOpen(it.plexRatingKey) else onOpenDiscover(it.kind, it.tmdbId) },
                                        // L'autre rangée ne montre que des titres suivis : inutile de le redire.
                                        isFollowed = { row.key == RAIL_RELEASES && followed(it.kind, it.tmdbId) },
                                    )
                            }
                        }
                    }
                }
            }
        }
        // Sur téléphone, les affiches couvrent tout : la neige passe devant.
        festive?.let {
            Garland(it.day)
            FestiveSky(it)
        }
        removeTarget?.let { target ->
            ConfirmPanel(
                title = "Retirer de Reprendre",
                message = "« ${target.displayTitle} » ne s'affichera plus dans Reprendre. La progression de lecture est conservée.",
                confirmLabel = "Retirer",
                onClose = { removeTarget = null },
                onConfirm = {
                    model.removeFromDeck(target)
                    removeTarget = null
                },
            )
        }
      }
    }
}

/** [content] se tire vers le bas avec le doigt pour être rechargé, avec un indicateur aux couleurs de l'app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PullToRefresh(refreshing: Boolean, enabled: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberPullToRefreshState()
    Box(Modifier.fillMaxSize().pullToRefresh(refreshing, state, enabled = enabled, onRefresh = onRefresh)) {
        content()
        PullToRefreshDefaults.Indicator(
            state = state,
            isRefreshing = refreshing,
            modifier = Modifier.align(Alignment.TopCenter),
            containerColor = Palette.Raised,
            color = Palette.Beacon,
        )
    }
}

/** Une rangée de l'accueil : « Reprendre » ou les ajouts récents d'une bibliothèque. */
private sealed interface HomeRow {
    val key: String
    data class Deck(val items: List<PlexItem>) : HomeRow {
        override val key get() = "deck"
    }
    data class Top(val items: List<PlexItem>) : HomeRow {
        override val key get() = "top"
    }
    data class Library(val library: PlexDirectory, val items: List<PlexItem>) : HomeRow {
        override val key get() = library.key
    }
    data class Tmdb(val id: String, val title: String, val items: List<TmdbItem>) : HomeRow {
        override val key get() = "tmdb:$id"
    }
    data class Upcoming(override val key: String, val title: String, val items: List<UpcomingItem>) : HomeRow
}

/** Tris proposés dans une bibliothèque, avec le mot-clé de tri Plex correspondant. */
enum class LibrarySort(val label: String, val token: String) {
    AZ("A → Z", "titleSort"),
    RECENT("Récents", "addedAt:desc"),
    NOTE("Mieux notés", "rating:desc"),
    YEAR("Année", "year:desc"),
    VU("Récemment vus", "lastViewedAt:desc"),
}

/**
 * Barre de filtres d'une bibliothèque : des facettes empilées (Trier, Filtrer, Plateforme), chacune
 * précédée d'un intitulé discret pour que l'œil sépare les réglages au lieu d'un mur de pastilles.
 */
@Composable
private fun LibraryFilterBar(
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    unwatched: Boolean,
    onToggleUnwatched: () -> Unit,
    genreKey: String?,
    genres: List<PlexDirectory>,
    onPickGenre: (String?) -> Unit,
    platform: Platform,
    onPlatform: (Platform) -> Unit,
    showPlatform: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // La rangée du haut réserve une gouttière à droite : sur TV, l'horloge est posée dans ce coin.
        FacetRow("Trier", reserveClockGutter = true) {
            items(LibrarySort.entries.toList(), key = { it.name }) { s ->
                FilterChip(s.label, selected = s == sort) { onSort(s) }
            }
        }
        FacetRow("Filtrer") {
            item { FilterChip("Non vus", selected = unwatched, leadingCheck = true) { onToggleUnwatched() } }
            if (genres.isNotEmpty()) {
                item { FilterChip("Tous les genres", selected = genreKey == null) { onPickGenre(null) } }
                items(genres, key = { it.key }) { g ->
                    FilterChip(g.title, selected = genreKey == g.key) { onPickGenre(g.key) }
                }
            }
        }
        if (showPlatform) {
            FacetRow("Plateforme") {
                items(Platform.entries.toList(), key = { it.name }) { p ->
                    FilterChip(p.label, selected = p == platform) { onPlatform(p) }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(
    settings: AppSettings,
    library: PlexDirectory,
    scaffold: NavScaffoldFn,
    onOpen: (String) -> Unit,
) {
    val app = LocalApp.current
    // rememberSaveable : les filtres survivent à un aller-retour vers une fiche (le composable est
    // détruit puis recréé par la navigation, un simple remember repartirait à zéro). On garde la clé
    // du genre, pas l'objet Plex, car c'est tout ce dont la requête a besoin et c'est sérialisable.
    var sort by rememberSaveable(library.key) { mutableStateOf(LibrarySort.AZ) }
    var genreKey by rememberSaveable(library.key) { mutableStateOf<String?>(null) }
    var unwatched by rememberSaveable(library.key) { mutableStateOf(false) }
    val model: LibraryViewModel = viewModel(key = "library:${settings.plexServerUrl}:${library.key}") { LibraryViewModel(app, library) }
    val query = LibraryQuery(sort, genreKey, unwatched)
    val pages = remember(model, query) { model.pages(query) }
    val items = pages.items
    val total = pages.total
    val loading = pages.loading
    val error = pages.error

    // Filtre plateforme : réservé aux séries, où la « marque » = la chaîne (Netflix, Apple TV+…). Pour
    // les films la société de production ne correspond pas aux plateformes, on n'offre pas le filtre.
    val platformFilterable = library.type == "show" && settings.tmdbReady
    var platform by rememberSaveable(library.key) { mutableStateOf(Platform.TOUTES) }
    val brands = remember(library.key) { mutableStateMapOf<Int, TmdbNetwork?>() }

    LaunchedEffect(model, query) { if (pages.items.isEmpty()) model.loadMore(query) }
    // L'état « vu » a pu changer pendant une lecture : relu au retour, sans vider la grille.
    var resumedOnce by rememberSaveable(library.key) { mutableStateOf(false) }
    LifecycleResumeEffect(model) {
        if (resumedOnce) model.refresh(query)
        resumedOnce = true
        onPauseOrDispose { }
    }

    // Résout la chaîne des séries chargées quand un filtre est actif (cache partagé avec le badge).
    LaunchedEffect(platform, items.size) {
        if (platform == Platform.TOUTES || !platformFilterable) return@LaunchedEffect
        val gate = Semaphore(8)
        coroutineScope {
            items.mapNotNull { it.tmdbId }.distinct().filter { it !in brands }
                .map { id -> async { gate.withPermit { brands[id] = app.brand(MediaKind.TV, id) } } }
                .awaitAll()
        }
    }

    val displayed = if (platform == Platform.TOUTES) items.toList()
    else items.filter { it.tmdbId != null && platform.matches(brands[it.tmdbId]?.name) }
    // Vrai tant que des séries chargées n'ont pas encore leur chaîne résolue.
    val resolving = platform != Platform.TOUTES && items.any { it.tmdbId != null && it.tmdbId !in brands }

    // Tant que le filtre donne peu de résultats et qu'il reste des pages, on continue de charger.
    LaunchedEffect(platform, displayed.size, items.size, total, loading, resolving) {
        if (platform != Platform.TOUTES && !loading && !resolving && (total < 0 || items.size < total) && displayed.size < 24) {
            model.loadMore(query)
        }
    }

    // Raccourci télécommande dans la liste : un double appui rapide sur Haut revient direct dans les filtres
    // (en haut) ; le premier appui laisse passer la navigation normale. Double Gauche ouvre le menu caché
    // (voir TvScaffold).
    val filtersFocus = remember { FocusRequester() }
    var lastUpAt by remember { mutableStateOf(0L) }

    scaffold(Routes.library(library.key), true) {
        Column(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (e.key == Key.DirectionUp) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastUpAt in 1..DOUBLE_PRESS_MS) {
                        lastUpAt = 0L
                        runCatching { filtersFocus.requestFocus() }
                        return@onPreviewKeyEvent true
                    }
                    lastUpAt = now
                }
                false
            },
        ) {
            // Les rangées de filtres forment un groupe : le double-haut y entre par la première puce.
            LibraryFilterBar(
                sort = sort,
                onSort = { sort = it },
                unwatched = unwatched,
                onToggleUnwatched = { unwatched = !unwatched },
                genreKey = genreKey,
                genres = model.genres,
                onPickGenre = { genreKey = it },
                platform = platform,
                onPlatform = { platform = it },
                showPlatform = platformFilterable,
                modifier = Modifier.focusRequester(filtersFocus).focusGroup(),
            )
            Box(Modifier.weight(1f)) {
                when {
                    items.isEmpty() && error != null -> FailureMessage(error) { model.loadMore(query) }
                    items.isEmpty() && total != 0 -> PosterGridSkeleton()
                    items.isEmpty() -> CenterMessage(if (genreKey != null || unwatched) "Aucun résultat pour ce filtre." else "Cette bibliothèque est vide.")
                    displayed.isEmpty() && (resolving || loading) -> PosterGridSkeleton()
                    displayed.isEmpty() -> CenterMessage("Aucune série ${platform.label} dans cette bibliothèque.")
                    // Une position par tri et filtre : changer de filtre repart du haut, revenir d'une fiche non.
                    else -> key(query, platform) { LazyVerticalGrid(
                        columns = GridCells.Adaptive(150.dp),
                        contentPadding = PaddingValues(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 8.dp, bottom = 40.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        itemsIndexed(displayed, key = { _, item -> item.ratingKey }) { index, item ->
                            if (index >= displayed.size - 24) LaunchedEffect(displayed.size) { model.loadMore(query) }
                            PosterCard(item, settings, onClick = { onOpen(item.ratingKey) }, modifier = Modifier.fillMaxWidth())
                        }
                    } }
                }
            }
        }
    }
}
