package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.RecentMap
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.releasesOf
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbEpisode
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbReview
import io.github.gmalfray.homing.data.tracking.ShowProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Contenu d'une fiche Plex. */
internal class DetailsState {
    var item by mutableStateOf<PlexItem?>(null)
    var error by mutableStateOf<String?>(null)
    var seasons by mutableStateOf<List<PlexItem>>(emptyList())
    var selectedSeason by mutableStateOf<String?>(null)
    var episodes by mutableStateOf<List<PlexItem>>(emptyList())
    var showReleases by mutableStateOf<List<Release>?>(null)

    /** Série : pourquoi l'indexeur n'a rien pu dire. Reste affiché pendant un nouvel essai. */
    var releasesError by mutableStateOf<String?>(null)
    var searchingReleases by mutableStateOf(false)
    var seasonCount by mutableStateOf<Int?>(null)

    /** Série : ce que la bibliothèque en contient. Le bloc « Télécharger » attend de le savoir. */
    var progress by mutableStateOf<ShowProgress?>(null)
    var progressChecked by mutableStateOf(false)
    var seasonStills by mutableStateOf<Map<Int, TmdbEpisode>>(emptyMap())
    var related by mutableStateOf<List<TmdbItem>>(emptyList())
    var relatedInLibrary by mutableStateOf<Set<Int>>(emptySet())
    var reviews by mutableStateOf<List<TmdbReview>>(emptyList())
    var logoUrl by mutableStateOf<String?>(null)

    /** Vrai tant qu'on ignore si le titre a un logo : son emplacement reste réservé. */
    var logoPending by mutableStateOf(true)

    /** Heure du dernier chargement complet de ce qui ne vient pas de l'état Plex ; 0 s'il n'a pas abouti. */
    var extrasLoadedAt = 0L
    var stillsFor: Pair<Int, Int>? = null
}

/**
 * État d'une fiche Plex, hors de la composition. La fiche survit à la lecture d'un épisode ou à l'ouverture
 * d'une fiche associée, et les dernières fiches ouvertes restent en mémoire : au retour, tout est déjà là
 * (pas de squelette), et l'état Plex (vu, saisons, épisodes) est rafraîchi en arrière-plan. Le reste
 * (recommandations, critiques, logo, sorties de l'indexeur) n'est relu que s'il date.
 *
 * À la première ouverture, une série attend ses saisons et ses épisodes pour s'afficher d'un bloc.
 */
internal class DetailsViewModel(private val app: HomingApp, private val ratingKey: String, serverUrl: String) : ViewModel() {
    val state: DetailsState = memory.getOrPut("$serverUrl|$ratingKey") { DetailsState() }

    /** Ce que la liste d'origine savait déjà du titre, pour poser le fond et le logo sans attendre. */
    val preview: PlexItem? = app.plex.preview(ratingKey)

    init {
        // L'état survit à l'écran : l'échec d'une visite précédente ne s'affiche pas avant le nouvel essai.
        state.error = null
        state.searchingReleases = false
    }

    private var plexJob: Job? = null
    private var episodesJob: Job? = null
    private var extrasJob: Job? = null
    private var releasesJob: Job? = null

    /** Recharge l'état Plex de la fiche (à l'ouverture et à chaque retour sur l'écran). */
    fun refresh(settings: AppSettings) {
        if (plexJob?.isActive == true) return
        plexJob = viewModelScope.launch {
            runCatching {
                coroutineScope {
                    // Série annoncée par la liste d'origine : ses saisons sont demandées sans attendre la fiche.
                    val early = if (preview?.type == "show") async { runCatching { app.plex.children(ratingKey) } } else null
                    val loaded = app.plex.metadata(ratingKey)
                    var seasons = state.seasons
                    var selected = state.selectedSeason
                    when (loaded.type) {
                        "show" -> {
                            (early?.await() ?: runCatching { app.plex.children(ratingKey) })
                                .reported("Fiche · Plex saisons").onSuccess { seasons = it }
                            // Ouvre sur la première saison qui reste à regarder.
                            if (selected == null) {
                                selected = (seasons.firstOrNull { (it.viewedLeafCount ?: 0) < (it.leafCount ?: 0) } ?: seasons.firstOrNull())?.ratingKey
                            }
                        }
                        "season" -> if (selected == null) selected = ratingKey
                    }
                    val episodes = selected?.let { key ->
                        runCatching { app.plex.children(key) }.reported("Fiche · Plex children").getOrNull()
                    }
                    ensureActive()
                    // Tout d'un bloc : ni les onglets de saison ni les épisodes ne poussent la fiche après coup.
                    state.seasons = seasons
                    // Une autre saison a pu être choisie pendant le rechargement : ses épisodes font foi.
                    if (state.selectedSeason == null || state.selectedSeason == selected) {
                        state.selectedSeason = selected
                        if (episodes != null) state.episodes = episodes
                    }
                    // Logo déjà vérifié pour une vignette : tout de suite. Sinon son emplacement attend [loadExtras].
                    app.knownRailLogo(loaded)?.let {
                        state.logoUrl = it
                        state.logoPending = false
                    }
                    state.item = loaded
                    state.error = null
                }
            }.reported("Fiche · Plex").onFailure {
                // L'état survit à l'écran : une fiche quittée en cours de route ne doit pas y laisser d'erreur.
                ensureActive()
                if (state.item == null) state.error = it.readable()
            }
            state.item?.let { loadExtras(it, settings) }
            loadStills(settings)
        }
    }

    fun selectSeason(key: String, settings: AppSettings) {
        if (key == state.selectedSeason) return
        state.selectedSeason = key
        episodesJob?.cancel()
        episodesJob = viewModelScope.launch { loadEpisodes(settings) }
    }

    /** Bascule vu / non vu, puis recharge la fiche. */
    fun toggleWatched(settings: AppSettings) {
        val current = state.item ?: return
        viewModelScope.launch {
            runCatching {
                if (current.watched) app.plex.markUnwatched(current.ratingKey) else app.plex.markWatched(current.ratingKey)
            }.reported("Fiche · Plex vu/non vu").onFailure {
                app.say("« ${current.displayTitle} » n'a pas été marqué comme ${if (current.watched) "non vu" else "vu"}. ${it.readable()}")
                return@launch
            }
            plexJob?.join()
            refresh(settings)
        }
    }

    private suspend fun loadEpisodes(settings: AppSettings) {
        val season = state.selectedSeason ?: return
        runCatching { app.plex.children(season) }.reported("Fiche · Plex children").onSuccess { state.episodes = it }
        loadStills(settings)
    }

    /** Vignettes TMDb des épisodes de la saison affichée (un épisode manquant n'a pas d'image Plex). */
    private suspend fun loadStills(settings: AppSettings) {
        val tvId = state.item?.takeIf { it.type == "show" }?.tmdbId ?: return
        val seasonNum = state.episodes.firstOrNull()?.parentIndex ?: return
        if (!settings.tmdbReady || state.stillsFor == tvId to seasonNum) return
        state.seasonStills = runCatching { app.tmdb.seasonEpisodes(tvId, seasonNum) }.reported("Fiche · TMDb seasonEpisodes").getOrDefault(emptyMap())
        state.stillsFor = tvId to seasonNum
    }

    /** Plex peut connaître la série sous un autre nom que l'indexeur : on cherche aussi ses noms chez TMDb. */
    private suspend fun showReleases(media: PlexItem, settings: AppSettings): List<Release> {
        val known = media.tmdbId?.takeIf { settings.tmdbReady }?.let { id ->
            runCatching { app.tmdb.detail(MediaKind.TV, id) }.reported("Fiche · TMDb").getOrNull()
        }
        state.seasonCount = known?.seasonCount
        val titles = listOfNotNull(media.displayTitle, known?.displayTitle, known?.originalName)
            .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        val found = titles.flatMap { app.indexer.searchShow(settings, it) }.distinctBy { it.downloadUrl }
        return releasesOf(found, media.tmdbId, MediaKind.TV, titles, media.year)
    }

    /** Ce que l'indexeur propose pour une série, afin de repérer les épisodes absents de la bibliothèque. */
    fun loadReleases(settings: AppSettings) {
        val media = state.item?.takeIf { it.type == "show" } ?: return
        if (releasesJob?.isActive == true || !settings.indexerReady || !settings.delugeReady) return
        state.searchingReleases = true
        releasesJob = viewModelScope.launch {
            val result = runCatching { showReleases(media, settings) }.reported("Fiche · Indexeur")
            ensureActive()
            result.onSuccess { found ->
                state.showReleases = found
                if (found.isNotEmpty()) showProgress(app, media.ratingKey, media.tmdbId, state.seasonCount, settings, "Fiche")?.let {
                    state.progress = it
                    state.progressChecked = true
                }
            }
            // Une liste déjà connue reste affichée : rien à signaler.
            state.releasesError = result.exceptionOrNull()?.readable()?.takeIf { state.showReleases == null }
            state.searchingReleases = false
        }
    }

    /** Ce qui ne change guère d'une visite à l'autre, chargé en parallèle. */
    private fun loadExtras(media: PlexItem, settings: AppSettings) {
        if (extrasJob?.isActive == true) return
        if (System.currentTimeMillis() - state.extrasLoadedAt < FICHE_TTL_MS) {
            // Indexeur muet à la visite précédente : on lui redemande.
            if (state.releasesError != null) loadReleases(settings)
            return
        }
        extrasJob = viewModelScope.launch {
            coroutineScope {
                launch {
                    app.resolveTitleLogo(media).url?.let { state.logoUrl = it }
                    state.logoPending = false
                }
                launch {
                    loadReleases(settings)
                    releasesJob?.join()
                }
                // Films/séries associés (recommandations TMDb) et critiques traduites, comme la fiche Découvrir.
                // Seulement pour un film ou une série (pas un épisode ni une saison).
                val id = media.tmdbId
                if (settings.tmdbReady && id != null && (media.type == "movie" || media.type == "show")) launch {
                    val below = loadReviewsAndRelated(app, if (media.type == "movie") MediaKind.MOVIE else MediaKind.TV, id, "Fiche")
                    // Les deux rangées ensemble : la seconde n'est pas poussée par la première.
                    if (state.reviews.isEmpty()) state.reviews = below.reviews
                    if (below.related.isNotEmpty()) state.related = below.related
                    // Pastille « dans ta biblio » sur chaque affiche associée (par identifiant TMDb, sinon par titre).
                    if (settings.plexReady && below.related.isNotEmpty()) launch {
                        runCatching { libraryHits(app, below.related, settings) }.getOrNull()?.let { state.relatedInLibrary = it }
                    }
                    // Avis d'abord tels quels, puis en français dès que la traduction revient.
                    launch { translateReviews(app, below.reviews, "Fiche") { state.reviews = state.reviews.with(it) } }
                }
            }
            state.extrasLoadedAt = System.currentTimeMillis()
        }
    }

    private companion object {
        val memory = RecentMap<String, DetailsState>(30)
    }
}
