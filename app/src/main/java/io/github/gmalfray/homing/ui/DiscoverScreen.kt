package io.github.gmalfray.homing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gmalfray.homing.data.reported
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.indexer.DownloadIndex
import io.github.gmalfray.homing.data.indexer.FeedFilm
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem

/**
 * Filtre par plateforme. providerId = id TMDb watch-provider (disponibilité FR, pour les Nouveautés) ;
 * aliases = fragments de nom pour reconnaître la chaîne dans la bibliothèque (filtre local des séries).
 */
enum class Platform(val label: String, val providerId: Int?, val aliases: List<String> = emptyList()) {
    TOUTES("Toutes les plateformes", null),
    NETFLIX("Netflix", 8, listOf("netflix")),
    APPLE("Apple TV+", 350, listOf("apple tv")),
    PRIME("Prime Video", 119, listOf("prime video", "amazon")),
    DISNEY("Disney+", 337, listOf("disney")),
    MAX("Max", 1899, listOf("max", "hbo")),
    ;

    /** Vrai si le nom de la chaîne/société correspond à cette plateforme. */
    fun matches(brandName: String?): Boolean {
        val n = brandName?.lowercase() ?: return false
        return aliases.any { n.contains(it) }
    }
}

@Composable
fun DiscoverScreen(
    settings: AppSettings,
    scaffold: NavScaffoldFn,
    onOpen: (MediaKind, Int) -> Unit,
) {
    val app = LocalApp.current
    val downloads by app.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    var films by remember { mutableStateOf(app.recentFeed.peek()) }
    // Fenêtre « 7 jours » : chargée à la demande (pagination + enrichissement plafonné), à part du flux léger.
    var weekFilms by remember { mutableStateOf(app.recentFeed.peekWindow(WEEK_KEY)) }
    var error by remember { mutableStateOf<String?>(null) }
    var window by rememberSaveable { mutableStateOf(FeedWindow.JOUR) }
    // Par défaut on ne montre que les sorties de l'année en cours ; les autres années sont en option
    // via les puces (« Toutes années » inclus). Voir [shownYear] quand il n'y en a pas.
    var yearPicked by rememberSaveable { mutableStateOf(false) }
    var pickedYear by rememberSaveable { mutableStateOf<Int?>(null) }

    // Dernières sorties = flux C411 récent, regroupé par film (tmdbid) et enrichi TMDb par id exact, le
    // tout MIS EN CACHE : revenir sur l'écran depuis une fiche ne relance aucun appel réseau (retour
    // instantané). Un contenu un peu ancien s'affiche tout de suite, puis se met à jour sur place.
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(settings.indexerReady, settings.tmdbApiKey, attempt) {
        if (!settings.indexerReady) {
            films = emptyList()
            return@LaunchedEffect
        }
        runCatching { app.recentFeed.load() }.reported("Découvrir · Nouveautés load")
            .onSuccess { films = it; error = null }
            .onFailure { error = it.readable(); if (films == null) films = emptyList() }
    }
    // « 7 jours » : on creuse plus loin seulement quand l'utilisateur choisit cette fenêtre.
    LaunchedEffect(window, settings.indexerReady, attempt) {
        if (window == FeedWindow.SEMAINE && settings.indexerReady) {
            runCatching { app.recentFeed.loadWindow(WEEK_KEY, System.currentTimeMillis() - 7 * DAY_MS, WEEK_CEILING) }.reported("Découvrir · Nouveautés loadWindow")
                .onSuccess { weekFilms = it; error = null }
                .onFailure { error = it.readable() }
        }
    }

    // Tout ce flux vient de l'indexeur : ce que la bibliothèque n'a pas est à télécharger.
    val released = remember(films, weekFilms) { (films.orEmpty() + weekFilms.orEmpty()).mapNotNull { it.item } }
    val badgeOf = rememberLibraryBadges(settings, released)

    scaffold(Routes.DISCOVER, true) {
        when {
            !settings.indexerReady ->
                CenterMessage("Renseigne l'indexeur dans Réglages pour voir les dernières sorties.")
            films == null ->
                AfterShortDelay {
                    // Les deux rangées de filtres, puis Films et Séries.
                    Column(Modifier.padding(top = 128.dp)) { repeat(2) { PosterRowSkeleton() } }
                }
            films!!.isEmpty() && error != null -> FailureMessage(error!!) { attempt++ }
            else -> {
                // Chaque fenêtre a sa source : « Aujourd'hui » = flux léger (rapide) ; « 7 jours » = flux
                // paginé plus profond, chargé à la demande. Le filtre année porte sur l'année du film (un
                // vieux film ré-uploadé aujourd'hui est récent en upload, pas en année).
                val source = if (window == FeedWindow.JOUR) films else weekFilms
                val weekLoading = window == FeedWindow.SEMAINE && source == null
                // Dérivation mémoïsée : indépendante des téléchargements, qui se rafraîchissent toutes les
                // quelques secondes. Sans ça, chaque rafraîchissement refaisait filtre + tri de tout le flux.
                // Pendant ce chargement, les années du jour restent affichées : la rangée de filtres ne saute pas.
                val derived = remember(source, films, window, yearPicked, pickedYear) {
                    val windowMs = if (window == FeedWindow.JOUR) DAY_MS else 7 * DAY_MS
                    val now = System.currentTimeMillis()
                    val inWindow = (source ?: emptyList()).filter { it.item != null && now - it.latestUploadMs <= windowMs }
                    val years = (if (weekLoading) films.orEmpty() else inWindow).mapNotNull { it.year }.distinct().sortedDescending()
                    val year = shownYear(if (yearPicked) pickedYear else java.time.LocalDate.now().year, years)
                    val shown = inWindow.filter { year == null || it.year == year }
                    FeedView(years, year, shown.filter { it.kind == MediaKind.MOVIE }, shown.filter { it.kind == MediaKind.TV })
                }
                val (years, yearFilter, movies, shows) = derived
                val certOf: (TmdbItem) -> String? = { it.ageBadge }
                // Index des téléchargements calculé une fois par rafraîchissement : évite de re-tokeniser
                // chaque torrent pour chaque vignette à chaque recomposition (coûteux sur grosse seedbox).
                val downloadIndex = remember(downloads) { DownloadIndex(downloads) }
                val progressOf: (TmdbItem) -> Float? = { item ->
                    downloadIndex.match(listOfNotNull(item.title, item.name, item.originalTitle, item.originalName), item.year)
                        ?.takeIf { !it.isComplete }?.let { (it.progress / 100f).coerceIn(0f, 1f) }
                }
                val listState = rememberLazyListState()
                HideClockWhen { listState.canScrollBackward }
                // Panne de l'indexeur sur une liste déjà connue : elle reste affichée, avec un mot d'explication.
                val stale = error?.takeIf { !weekLoading }
                AutoRetry(stale != null) { attempt++ }
                LazyColumn(state = listState, contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp)) {
                    item("window") {
                        // Rangée du haut : réserve une gouttière à droite pour l'horloge TV.
                        FacetRow("Période", modifier = Modifier.returnsToTop(listState).padding(vertical = 6.dp), reserveClockGutter = true) {
                            items(FeedWindow.entries, key = { it.name }) { w ->
                                FilterChip(w.label, selected = w == window) { window = w }
                            }
                        }
                    }
                    if (years.isNotEmpty()) item("years") {
                        FacetRow("Année", modifier = Modifier.padding(vertical = 6.dp)) {
                            item { FilterChip("Toutes années", selected = yearFilter == null) { yearPicked = true; pickedYear = null } }
                            items(years, key = { it }) { y ->
                                FilterChip(y.toString(), selected = yearFilter == y) { yearPicked = true; pickedYear = y }
                            }
                        }
                    }
                    if (stale != null) item("stale") {
                        Text(
                            "$stale En attendant, voici les dernières sorties connues.",
                            style = MaterialTheme.typography.bodyLarge, color = Palette.Danger,
                            modifier = Modifier.padding(horizontal = LocalScreenPadding.current, vertical = 10.dp),
                        )
                    }
                    if (weekLoading && error != null) {
                        item("weekError") {
                            Column(Modifier.padding(horizontal = LocalScreenPadding.current, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text(error!!, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                                PillButton("Réessayer", { attempt++ })
                            }
                        }
                    } else if (weekLoading) {
                        item("loadingWeek") { Column { repeat(2) { PosterRowSkeleton() } } }
                    } else if (movies.isEmpty() && shows.isEmpty()) {
                        item("empty") {
                            Box(Modifier.fillParentMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                                Text("Aucune sortie sur cette période.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                            }
                        }
                    }
                    if (movies.isNotEmpty()) item("m") {
                        // Autre filtre, autre liste : la rangée repart de son début.
                        key(window, yearFilter) {
                            TmdbRow("Films", movies.map { it.item!! }, badgeOf = badgeOf, certOf = certOf, progressOf = progressOf) { onOpen(MediaKind.MOVIE, it.id) }
                        }
                    }
                    if (shows.isNotEmpty()) item("s") {
                        // Autre filtre, autre liste : la rangée repart de son début.
                        key(window, yearFilter) {
                            TmdbRow("Séries TV", shows.map { it.item!! }, badgeOf = badgeOf, certOf = certOf, progressOf = progressOf) { onOpen(MediaKind.TV, it.id) }
                        }
                    }
                }
            }
        }
    }
}

/** Ce que montre l'écran : les années proposées, celle qui est retenue (null = toutes), puis les titres. */
private data class FeedView(val years: List<Int>, val year: Int?, val movies: List<FeedFilm>, val shows: List<FeedFilm>)

/** L'année à montrer : celle voulue si elle a des sorties, sinon toutes (null), pour ne pas ouvrir une page vide. */
internal fun shownYear(wanted: Int?, years: List<Int>): Int? = wanted?.takeIf { it in years }

/** Fenêtre temporelle du flux « dernières sorties », sur la date d'upload du torrent. */
private enum class FeedWindow(val label: String) { JOUR("Aujourd'hui"), SEMAINE("7 jours") }

/** Clé de cache de la fenêtre « 7 jours ». */
private const val WEEK_KEY = "7j"

private const val DAY_MS = 24L * 60 * 60 * 1000

// Plafond d'œuvres enrichies pour la fenêtre « 7 jours ». En temps normal les 100 derniers torrents
// couvrent déjà la semaine (la pagination s'arrête donc vite) ; le plafond borne les appels TMDb lors
// d'un pic d'upload où il faut remonter beaucoup de pages pour atteindre 7 jours.
private const val WEEK_CEILING = 800
