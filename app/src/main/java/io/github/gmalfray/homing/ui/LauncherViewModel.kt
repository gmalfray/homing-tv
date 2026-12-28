package io.github.gmalfray.homing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.freebox.FbxLiveItem
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.search.SeasonalPick
import io.github.gmalfray.homing.data.search.seasonalPick
import io.github.gmalfray.homing.data.search.themeGenres
import io.github.gmalfray.homing.data.search.themedSelection
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import android.widget.Toast
import io.github.gmalfray.homing.data.HttpException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Sources qui n'ont pas de rangée à leur nom : la liste des bibliothèques et leurs ajouts récents. */
internal const val SOURCE_LIBRARIES = "libraries"
internal const val SOURCE_RECENTS = "recents"

/** Films de la sélection [pick] ; vide hors saison. */
@Serializable
internal data class SeasonFilms(val pick: SeasonalPick? = null, val items: List<TmdbItem> = emptyList())

/** Films de saison du jour, pour une rangée de l'accueil. */
internal suspend fun loadSeason(app: HomingApp): SeasonFilms =
    seasonalPick(LocalDate.now())?.let { SeasonFilms(it, app.tmdb.seasonal(it).take(16)) } ?: SeasonFilms()

/** Films ou séries de « Ma sélection », avec les [themes] pour lesquels ils ont été choisis. */
@Serializable
internal data class ThemedTitles(val themes: Set<Int> = emptySet(), val items: List<TmdbItem> = emptyList())

/** Titres du jour pour les thèmes choisis ; vide si aucun ne l'est, ou si TMDb n'a pas de genre de série pour eux. */
internal suspend fun loadThemed(app: HomingApp, kind: MediaKind, themes: Set<Int>): ThemedTitles =
    ThemedTitles(themes, themedSelection(app.tmdb.byGenre(kind, themeGenres(kind, themes)), LocalDate.now()))

/** Contenu des rangées du launcher. Enregistré sur disque pour être réaffiché d'un bloc à l'ouverture. */
@Serializable
internal data class LauncherFeed(
    /** Serveur Plex pour lequel ce contenu a été chargé. */
    val serverUrl: String = "",
    val libraries: List<PlexDirectory> = emptyList(),
    val onDeck: List<PlexItem> = emptyList(),
    val watchlist: List<TmdbItem> = emptyList(),
    val recents: Map<String, List<PlexItem>> = emptyMap(),
    val topWatched: List<PlexItem> = emptyList(),
    val nouveautes: List<TmdbItem> = emptyList(),
    val live: List<FbxLiveItem> = emptyList(),
    val upcoming: List<UpcomingItem> = emptyList(),
    val releases: List<UpcomingItem> = emptyList(),
    val season: SeasonFilms = SeasonFilms(),
    val themedFilms: ThemedTitles = ThemedTitles(),
    val themedShows: ThemedTitles = ThemedTitles(),
    val trending: List<TmdbItem> = emptyList(),
    val cinema: List<TmdbItem> = emptyList(),
) {
    /** Rien à afficher ni dans les rangées, ni dans le menu. */
    val isBlank: Boolean get() = this == LauncherFeed(serverUrl = serverUrl)
}

internal data class LauncherState(
    val feed: LauncherFeed = LauncherFeed(),
    /** Sources dont on attend encore une première réponse : leur rangée est un emplacement vide. */
    val pending: Set<String> = emptySet(),
    /** Premier chargement, sans rien à réafficher : les rangées se révèlent de haut en bas. */
    val firstLoad: Boolean = true,
    /** Délai d'attente dépassé : on montre ce qui est prêt, les retardataires prendront leur place ensuite. */
    val late: Boolean = false,
    /** Le serveur Plex n'a pas répondu au dernier chargement : pourquoi, en clair. */
    val error: String? = null,
)

/**
 * Contenu du launcher, hors de la composition et gardé pour tout le processus.
 *
 * - Ouverture habituelle : le dernier contenu connu (mémoire, sinon disque) s'affiche d'un bloc. Les
 *   sources sont relues en parallèle et leurs réponses appliquées en une seule fois.
 * - Toute première ouverture : rien à réafficher, chaque source est publiée dès sa réponse et c'est
 *   [revealSlots] qui dévoile les rangées dans l'ordre.
 *
 * Dans les deux cas, une source trop lente ne retient pas les autres au-delà d'un court délai. Une source
 * en échec garde son contenu précédent : une coupure réseau ne vide pas l'accueil.
 */
internal class LauncherViewModel(private val app: HomingApp) : ViewModel() {
    val state: StateFlow<LauncherState> = memory

    private var job: Job? = null

    init {
        // Titre ajouté ou retiré depuis une fiche : la rangée suit sans attendre le prochain chargement.
        viewModelScope.launch {
            app.watchlist.flow.distinctUntilChanged().drop(1).collectLatest { list ->
                delay(WATCHLIST_SETTLE_MS)
                val items = if (list == null) emptyList() else app.watchlistRail(list) ?: return@collectLatest
                watched = items
                memory.update { it.copy(feed = it.feed.copy(watchlist = items)) }
            }
        }
    }

    /** Recharge si le contenu a plus d'une minute, si [force], si Plex était en échec, ou si le serveur ou les services configurés ont changé. */
    fun refresh(settings: AppSettings, force: Boolean = false) {
        if (!settings.plexReady) return
        val key = listOf(settings.plexServerUrl, settings.plexAccountToken.hashCode(), settings.tmdbReady, settings.indexerReady, settings.themes).joinToString("|")
        val sameKey = key == loadKey
        if (sameKey && (job?.isActive == true || !force && System.currentTimeMillis() - loadedAt < FEED_TTL_MS)) return
        job?.cancel()
        loadKey = key
        loadedAt = 0L
        job = viewModelScope.launch { load(settings) }
    }

    /**
     * Retire un titre de « Continuer à regarder » : tout de suite à l'écran, puis côté Plex (même si on quitte
     * l'écran). Refusé par Plex, il reprend sa place, et on le dit.
     */
    fun removeFromDeck(item: PlexItem) {
        val place = memory.value.feed.onDeck.indexOfFirst { it.ratingKey == item.ratingKey }
        removed += item.ratingKey
        memory.update { it.copy(feed = it.feed.withoutRemoved()) }
        val feed = memory.value.feed
        app.scope.launch {
            save(feed)
            runCatching { app.plex.removeFromContinueWatching(item.ratingKey) }
                .reported("Launcher · Plex removeFromContinueWatching")
                .onFailure { error ->
                    removed -= item.ratingKey
                    memory.update { it.copy(feed = it.feed.copy(onDeck = it.feed.onDeck.putBack(item, place))) }
                    save(memory.value.feed)
                    app.say(removalFailure(item, error))
                }
        }
    }

    /** Une réponse demandée avant un retrait ou un ajout ne le connaît pas : elle ne doit pas l'annuler. */
    private fun LauncherFeed.withoutRemoved() = copy(
        onDeck = if (removed.isEmpty()) onDeck else onDeck.filter { it.ratingKey !in removed },
        watchlist = watched ?: watchlist,
    )

    private suspend fun load(settings: AppSettings) {
        val url = settings.plexServerUrl
        removed.clear()
        watched = null
        // Écran vide (échec précédent) : on repart comme à la première ouverture.
        if (memory.value.firstLoad || memory.value.feed.isBlank || memory.value.feed.serverUrl != url) {
            memory.value = restore(url)
                ?: LauncherState(feed = LauncherFeed(serverUrl = url), pending = ALL_SOURCES)
        }
        val firstLoad = memory.value.firstLoad
        // Contenu à jour au complet ; l'écran ne le reçoit qu'en une fois (sauf premier chargement).
        var next = memory.value.feed
        val remaining = ALL_SOURCES.toMutableSet()
        var late = false
        // Plex toujours muet : son message reste affiché pendant le nouvel essai.
        var error: String? = memory.value.error
        var failure: String? = null

        fun settle(source: String, change: ((LauncherFeed) -> LauncherFeed)?) {
            remaining -= source
            if (change != null) next = change(next)
            // Un emplacement vide se remplit tout de suite : il a déjà sa place à l'écran.
            if (late || source in memory.value.pending) {
                memory.update { it.copy(feed = (change?.invoke(it.feed) ?: it.feed).withoutRemoved(), pending = it.pending - source) }
            }
        }

        coroutineScope {
            val deadline = launch {
                delay(if (firstLoad) FIRST_WAIT_MS else REFRESH_WAIT_MS)
                late = true
                memory.value = LauncherState(next.withoutRemoved(), remaining.toSet(), firstLoad, late = true, error = error)
            }
            coroutineScope { loadSources(settings, { failure = plexFailure(it) }, ::settle) }
            deadline.cancel()
        }
        error = failure
        next = next.withoutRemoved()
        memory.value = LauncherState(next, firstLoad = false, late = late, error = error)
        // En échec, on réessaie dès le prochain retour sur l'accueil.
        loadedAt = if (error == null) System.currentTimeMillis() else 0L
        if (!next.isBlank) save(next)
    }

    private fun CoroutineScope.loadSources(
        settings: AppSettings,
        onPlexError: (Throwable) -> Unit,
        settle: (String, ((LauncherFeed) -> LauncherFeed)?) -> Unit,
    ) {
        /** Lance une source ; en échec, elle est close sans rien changer au contenu. */
        fun <T : Any> source(id: String, enabled: Boolean, fetch: suspend () -> T?, apply: LauncherFeed.(T) -> LauncherFeed) {
            launch {
                val result = if (enabled) runCatching { fetch() }.reported("Launcher · $id") else null
                ensureActive() // Rechargement annulé (autre serveur) : ne pas toucher au nouveau contenu.
                settle(id, result?.getOrNull()?.let { value -> { feed -> feed.apply(value) } })
            }
        }
        launch {
            val answer = runCatching { app.plex.libraries() }.reported("Launcher · Plex libraries")
            ensureActive()
            answer.onFailure(onPlexError)
            val libraries = answer.getOrNull()
            settle(SOURCE_LIBRARIES, libraries?.let { value -> { it.copy(libraries = value) } })
            // Toutes les bibliothèques ensemble : leurs rangées se suivent, elles arrivent d'un coup.
            val recents = (libraries ?: memory.value.feed.libraries).map { lib ->
                async {
                    runCatching { app.plex.recentlyAdded(lib.key) }.reported("Launcher · Plex recentlyAdded")
                        .getOrNull()?.let { lib.key to it }
                }
            }.mapNotNull { it.await() }.toMap()
            ensureActive()
            settle(SOURCE_RECENTS) { it.copy(recents = it.recents + recents) }
        }
        source(RAIL_DECK, true, { app.plex.onDeck() }) { copy(onDeck = it) }
        source(RAIL_WATCHLIST, settings.tmdbReady && settings.plexAccountToken.isNotBlank(), { app.loadWatchlistRail() }) { copy(watchlist = it) }
        source(RAIL_TOP, true, {
            coroutineScope {
                val movies = async { app.plex.topWatched(1) }
                val shows = async { app.plex.topWatched(2) }
                movies.await() + shows.await()
            }
        }) { copy(topWatched = it) }
        // Nouveautés = flux C411 (dernières sorties de l'année en cours), enrichies TMDb, comme Découvrir.
        source(RAIL_NOUVEAUTES, settings.tmdbReady && settings.indexerReady, {
            val year = LocalDate.now().year
            app.recentFeed.load()
                .filter { it.year == year && it.item?.backdropPath?.isNotBlank() == true }
                .mapNotNull { it.item }
                .take(16)
        }) { copy(nouveautes = it) }
        // TV en direct de la Freebox (ouverte sur le réseau local, sans appairage ; silencieuse sinon).
        source(RAIL_LIVE, true, { app.freeboxTv.liveNow() }) { copy(live = it) }
        source(RAIL_UPCOMING, settings.tmdbReady, { loadUpcoming(app, settings) }) { copy(upcoming = it) }
        source(RAIL_RELEASES, settings.tmdbReady, { releasesRail(app.tmdb.upcoming(), LocalDate.now()).ifEmpty { null } }) { copy(releases = it) }
        source(RAIL_SEASON, settings.tmdbReady, { loadSeason(app) }) { copy(season = it) }
        source(RAIL_THEMED_FILMS, settings.tmdbReady, { loadThemed(app, MediaKind.MOVIE, settings.themes) }) { copy(themedFilms = it) }
        source(RAIL_THEMED_SHOWS, settings.tmdbReady, { loadThemed(app, MediaKind.TV, settings.themes) }) { copy(themedShows = it) }
        source(RAIL_TRENDING, settings.tmdbReady, {
            coroutineScope {
                val movies = async { app.tmdb.trending(MediaKind.MOVIE) }
                val shows = async { app.tmdb.trending(MediaKind.TV) }
                // Vide = appel en échec (TmdbClient rend une liste vide) : on garde le contenu précédent.
                interleave(movies.await(), shows.await()).take(16).ifEmpty { null }
            }
        }) { copy(trending = it) }
        source(RAIL_CINEMA, settings.tmdbReady, { app.tmdb.nowPlayingMovies().take(16).ifEmpty { null } }) { copy(cinema = it) }
    }

    private suspend fun restore(serverUrl: String): LauncherState? = withContext(Dispatchers.IO) {
        runCatching { AppJson.decodeFromString<LauncherFeed>(cacheFile().readText()) }.getOrNull()
            ?.takeIf { it.serverUrl == serverUrl && !it.isBlank }
            ?.let { restoredState(it, LocalDate.now(), System.currentTimeMillis() / 1000) }
    }

    private suspend fun save(feed: LauncherFeed) = withContext(Dispatchers.IO) {
        runCatching { cacheFile().writeText(AppJson.encodeToString(feed.forDisk())) }.reported("Launcher · écriture du cache")
        Unit
    }

    private fun cacheFile() = File(app.filesDir, "launcher_feed.json")

    companion object {
        /** Fraîcheur du contenu : au retour d'une autre app sous ce délai, on ne recharge pas. */
        private const val FEED_TTL_MS = 60_000L

        /** Attente maximale avant de montrer ce qui est prêt (sous l'ident de démarrage au premier lancement). */
        private const val FIRST_WAIT_MS = 3_000L
        private const val REFRESH_WAIT_MS = 1_500L

        private val ALL_SOURCES = setOf(
            SOURCE_LIBRARIES, SOURCE_RECENTS, RAIL_DECK, RAIL_WATCHLIST, RAIL_TOP, RAIL_NOUVEAUTES,
            RAIL_LIVE, RAIL_UPCOMING, RAIL_RELEASES, RAIL_SEASON,
            RAIL_THEMED_FILMS, RAIL_THEMED_SHOWS, RAIL_TRENDING, RAIL_CINEMA,
        )

        // Mémoire du processus : survit à la destruction du launcher (retour d'une autre app).
        private val memory = MutableStateFlow(LauncherState())
        private var loadKey: String? = null
        private var loadedAt = 0L

        /** Titres retirés de « Continuer à regarder » depuis le début du dernier chargement. */
        private val removed = mutableSetOf<String>()

        /** « Ma liste » telle que modifiée depuis le début du dernier chargement, sinon null. */
        private var watched: List<TmdbItem>? = null

        /** Une relecture de la watchlist l'enregistre en plusieurs fois : on attend la dernière. */
        private const val WATCHLIST_SETTLE_MS = 300L
    }
}

/** La même liste avec [item] remis à sa [place], sauf s'il y est déjà. */
internal fun List<PlexItem>.putBack(item: PlexItem, place: Int): List<PlexItem> =
    if (any { it.ratingKey == item.ratingKey }) this else toMutableList().apply { add(place.coerceIn(0, size), item) }

/** Pourquoi un titre est resté dans « Continuer à regarder ». */
internal fun removalFailure(item: PlexItem, error: Throwable): String =
    if (error is HttpException && error.code == 404) {
        "Ton serveur Plex ne sait pas retirer un titre sans effacer sa progression."
    } else {
        "« ${item.displayTitle} » n'a pas été retiré. ${error.readable()}"
    }

/** Message bref, visible même si l'écran qui l'a demandé est fermé. */
internal fun HomingApp.say(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

/** Pourquoi l'accueil est vide : la cause réseau si elle est connue, jamais le message technique d'une exception. */
internal fun plexFailure(e: Throwable): String = when (e) {
    is UnknownHostException, is SocketTimeoutException, is ConnectException -> e.readable()
    else -> "Ton serveur Plex n'a pas répondu correctement."
}

/**
 * Contenu relu du disque, débarrassé de ce qui est périmé. La rangée TV ne vaut que pour l'heure en cours :
 * si ses programmes sont finis, elle garde sa place (emplacement vide) en attendant les nouveaux.
 */
internal fun restoredState(feed: LauncherFeed, today: LocalDate, nowSec: Long): LauncherState {
    val live = feed.live.filter { it.startEpoch + it.durationSec > nowSec }
    val liveExpired = feed.live.isNotEmpty() && live.size < feed.live.size
    return LauncherState(
        feed = feed.copy(
            live = if (liveExpired) emptyList() else live,
            upcoming = feed.upcoming.filter { !it.date.isBefore(today) },
            releases = feed.releases.filter { !it.date.isBefore(today) },
            season = if (feed.season.pick == seasonalPick(today)) feed.season else SeasonFilms(),
        ),
        pending = if (liveExpired) setOf(RAIL_LIVE) else emptySet(),
        firstLoad = false,
    )
}

/** Version à enregistrer : rangées écourtées, et aucune adresse d'image portant le jeton du serveur Plex. */
internal fun LauncherFeed.forDisk(): LauncherFeed = copy(
    onDeck = onDeck.take(DISK_ITEMS),
    topWatched = topWatched.take(DISK_ITEMS),
    recents = recents.mapValues { it.value.take(DISK_ITEMS) },
    upcoming = upcoming.map { if (it.imageUrl?.contains("X-Plex-Token") == true) it.copy(imageUrl = null) else it },
)

private const val DISK_ITEMS = 20
