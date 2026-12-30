package io.github.gmalfray.homing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Contenu de l'accueil de l'app : rangées Plex, découverte TMDb et prochains épisodes suivis. */
internal data class HomeFeed(
    /** Serveur Plex + bibliothèques pour lesquels ce contenu a été chargé. */
    val key: String = "",
    val onDeck: List<PlexItem> = emptyList(),
    val recents: Map<String, List<PlexItem>> = emptyMap(),
    val topWatched: List<PlexItem> = emptyList(),
    val season: SeasonFilms = SeasonFilms(),
    val themedFilms: ThemedTitles = ThemedTitles(),
    val themedShows: ThemedTitles = ThemedTitles(),
    val trending: List<TmdbItem> = emptyList(),
    val watchlist: List<TmdbItem> = emptyList(),
    val cinema: List<TmdbItem> = emptyList(),
    val upcoming: List<UpcomingItem> = emptyList(),
    val releases: List<UpcomingItem> = emptyList(),
    /** Un premier chargement Plex a abouti (ou échoué) : on peut quitter le squelette. */
    val loaded: Boolean = false,
    val error: String? = null,
    val plexLoadedAt: Long = 0L,
    val tmdbLoadedAt: Long = 0L,
)

/**
 * État de l'accueil, hors de la composition : les chargements continuent pendant qu'on ouvre une fiche, et
 * le contenu est réaffiché aussitôt au retour, sans squelette. Le contenu est gardé pour tout le processus
 * (l'accueil est recréé quand on revient du launcher), puis rafraîchi en arrière-plan s'il a plus d'une
 * minute. Un changement de serveur ou de bibliothèques repart de zéro.
 */
internal class HomeViewModel(private val app: HomingApp) : ViewModel() {
    val feed: StateFlow<HomeFeed> = memory

    private val _pulling = MutableStateFlow(false)

    /** Rafraîchissement demandé au doigt, en cours. Les chargements automatiques restent discrets. */
    val pulling: StateFlow<Boolean> = _pulling

    private var plexJob: Job? = null
    private var tmdbJob: Job? = null

    /** Thèmes demandés par [tmdbJob]. */
    private var loadingThemes: Set<Int> = emptySet()

    init {
        // Titre ajouté ou retiré depuis une fiche : la rangée suit sans attendre le prochain chargement.
        viewModelScope.launch {
            app.watchlist.flow.distinctUntilChanged().drop(1).collectLatest { list ->
                val items = if (list == null) emptyList() else app.watchlistRail(list) ?: return@collectLatest
                memory.update { it.copy(watchlist = items) }
            }
        }
    }

    /**
     * Recharge ce qui est périmé. [force] : tout recharger (bouton « Réessayer »). [fresh] : relire aussi
     * « Ma liste » chez Plex, même si elle vient de l'être. Appelé à chaque retour sur
     * l'écran : la rangée « Reprendre » change après une lecture.
     */
    fun refresh(settings: AppSettings, libraries: List<PlexDirectory>, force: Boolean = false, fresh: Boolean = false) {
        val key = feedKey(settings.plexServerUrl, libraries)
        if (memory.value.key != key) {
            // Un chargement en cours vise l'ancienne liste : son résultat serait écarté. On l'arrête pour que le
            // nouveau parte tout de suite, sinon l'accueil resterait sur son squelette.
            plexJob?.cancel()
            tmdbJob?.cancel()
            plexJob = null
            tmdbJob = null
            memory.value = HomeFeed(key = key)
        }
        val now = System.currentTimeMillis()
        val current = memory.value
        val plexStale = !current.loaded || now - current.plexLoadedAt >= HOME_TTL_MS
        // Thèmes changés pendant un chargement : il rapporterait l'ancienne sélection.
        if (loadingThemes != settings.themes) {
            tmdbJob?.cancel()
            tmdbJob = null
        }
        val tmdbStale = current.trending.isEmpty() || listOf(current.themedFilms, current.themedShows).any { it.themes != settings.themes } || now - current.tmdbLoadedAt >= HOME_TTL_MS
        if (settings.tmdbReady && tmdbJob?.isActive != true && (force || tmdbStale)) {
            loadingThemes = settings.themes
            tmdbJob = viewModelScope.launch { loadTmdb(key, settings, fresh) }
        }
        if (plexJob?.isActive != true && (force || plexStale)) {
            plexJob = viewModelScope.launch { loadPlex(key, libraries) }
        }
    }

    /** Écran tiré vers le bas : recharge toutes les rangées. */
    fun pull(settings: AppSettings, libraries: List<PlexDirectory>) {
        if (_pulling.value) return
        _pulling.value = true
        viewModelScope.launch {
            try {
                refresh(settings, libraries, force = true, fresh = true)
                // Un indicateur retiré dans l'instant resterait figé à mi-course, et le geste semblerait sans effet.
                delay(PULL_MIN_MS)
                // Une source trop lente ne retient pas l'indicateur : sa rangée se mettra à jour ensuite.
                withTimeoutOrNull(PULL_MAX_MS) { listOfNotNull(plexJob, tmdbJob).joinAll() }
            } finally {
                _pulling.value = false
            }
        }
    }

    /** Retire un titre de « Reprendre » : tout de suite à l'écran, puis côté Plex (même si on quitte l'écran). */
    fun removeFromDeck(item: PlexItem) {
        val place = memory.value.onDeck.indexOfFirst { it.ratingKey == item.ratingKey }
        memory.update { f -> f.copy(onDeck = f.onDeck.filter { it.ratingKey != item.ratingKey }) }
        app.scope.launch {
            runCatching { app.plex.removeFromContinueWatching(item.ratingKey) }
                .reported("Accueil · Plex removeFromContinueWatching")
                .onFailure { error ->
                    memory.update { it.copy(onDeck = it.onDeck.putBack(item, place)) }
                    app.say(removalFailure(item, error))
                }
        }
    }

    private suspend fun loadPlex(key: String, libraries: List<PlexDirectory>) {
        val now = System.currentTimeMillis()
        val result = runCatching {
            coroutineScope {
                val deck = async { app.plex.onDeck() }
                val recent = libraries.map { library -> library.key to async { app.plex.recentlyAdded(library.key) } }
                val topMovies = async { runCatching { app.plex.topWatched(1) }.reported("Accueil · Plex topWatched").getOrDefault(emptyList()) }
                val topShows = async { runCatching { app.plex.topWatched(2) }.reported("Accueil · Plex topWatched").getOrDefault(emptyList()) }
                Triple(deck.await(), recent.associate { (k, items) -> k to items.await() }, topMovies.await() + topShows.await())
            }
        }.reported("Accueil · Plex")
        // Premier affichage : les rangées TMDb s'intercalent entre celles de Plex, on leur laisse un court
        // délai pour que l'accueil apparaisse d'un bloc. Ensuite, tout se met à jour sur place.
        if (!memory.value.loaded) withTimeoutOrNull(FIRST_WAIT_MS) { tmdbJob?.join() }
        updateIfSame(key) { f ->
            result.fold(
                onSuccess = { (deck, recents, top) ->
                    f.copy(onDeck = deck, recents = recents, topWatched = top, error = null, loaded = true, plexLoadedAt = now)
                },
                onFailure = { f.copy(error = it.readable(), loaded = true) },
            )
        }
    }

    private suspend fun loadTmdb(key: String, settings: AppSettings, fresh: Boolean) {
        val now = System.currentTimeMillis()
        coroutineScope {
            launch {
                val m = runCatching { app.tmdb.trending(MediaKind.MOVIE) }.reported("Accueil · TMDb trending").getOrDefault(emptyList())
                val t = runCatching { app.tmdb.trending(MediaKind.TV) }.reported("Accueil · TMDb trending").getOrDefault(emptyList())
                // TMDb ne répond pas : la rangée déjà affichée reste.
                if (m.isNotEmpty() || t.isNotEmpty()) updateIfSame(key) { it.copy(trending = interleave(m, t).take(16)) }
            }
            launch {
                val s = runCatching { loadSeason(app) }.reported("Accueil · films de saison").getOrNull() ?: return@launch
                updateIfSame(key) { it.copy(season = s) }
            }
            launch {
                val films = runCatching { loadThemed(app, MediaKind.MOVIE, settings.themes) }.reported("Accueil · Ma sélection").getOrNull() ?: return@launch
                updateIfSame(key) { it.copy(themedFilms = films) }
            }
            launch {
                val shows = runCatching { loadThemed(app, MediaKind.TV, settings.themes) }.reported("Accueil · Ma sélection").getOrNull() ?: return@launch
                updateIfSame(key) { it.copy(themedShows = shows) }
            }
            launch {
                if (settings.plexAccountToken.isBlank()) return@launch
                val w = app.loadWatchlistRail(fresh) ?: return@launch
                updateIfSame(key) { it.copy(watchlist = w) }
            }
            launch {
                val c = runCatching { app.tmdb.nowPlayingMovies() }.reported("Accueil · TMDb nowPlayingMovies").getOrDefault(emptyList())
                if (c.isNotEmpty()) updateIfSame(key) { it.copy(cinema = c.take(16)) }
            }
            launch {
                val u = loadUpcoming(app, settings)
                updateIfSame(key) { it.copy(upcoming = u) }
            }
            launch {
                val r = runCatching { releasesRail(app.tmdb.upcoming(), LocalDate.now()) }.reported("Accueil · TMDb upcoming").getOrNull() ?: return@launch
                updateIfSame(key) { it.copy(releases = r) }
            }
        }
        updateIfSame(key) { it.copy(tmdbLoadedAt = now) }
    }

    /** N'applique un résultat que si le chargement est toujours d'actualité (ni annulé, ni pour un autre serveur). */
    private suspend fun updateIfSame(key: String, change: (HomeFeed) -> HomeFeed) {
        currentCoroutineContext().ensureActive()
        memory.update { if (it.key == key) change(it) else it }
    }

    companion object {
        /** Fraîcheur des rangées : au retour sous ce délai, on ne recharge pas (retour de fiche rapide). */
        const val HOME_TTL_MS = 60_000L

        /** Attente maximale des rangées TMDb, une fois Plex prêt, au tout premier affichage. */
        private const val FIRST_WAIT_MS = 1_200L

        /** Durée d'affichage de l'indicateur quand on tire l'écran vers le bas : au moins, puis au plus. */
        private const val PULL_MIN_MS = 500L
        private const val PULL_MAX_MS = 10_000L

        // Mémoire du processus : survit à la destruction de l'écran et du ViewModel.
        private val memory = MutableStateFlow(HomeFeed())

        fun feedKey(serverUrl: String, libraries: List<PlexDirectory>) =
            serverUrl + "|" + libraries.joinToString(",") { it.key }
    }
}
