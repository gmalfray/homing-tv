package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.RecentMap
import io.github.gmalfray.homing.data.indexer.releasesOf
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbCastMember
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbReview
import io.github.gmalfray.homing.data.tracking.ShowProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Contenu d'une fiche TMDb. Une valeur nulle est encore attendue : l'écran garde sa place. */
internal class DiscoverDetailsState {
    var item by mutableStateOf<TmdbItem?>(null)
    var error by mutableStateOf<String?>(null)
    var inLibrary by mutableStateOf<PlexItem?>(null)
    var logoUrl by mutableStateOf<String?>(null)
    var logoPending by mutableStateOf(true)
    var cast by mutableStateOf<List<TmdbCastMember>?>(null)
    var reviews by mutableStateOf<List<TmdbReview>>(emptyList())
    var related by mutableStateOf<List<TmdbItem>>(emptyList())
    var relatedInLibrary by mutableStateOf<Set<Int>>(emptySet())
    var releases by mutableStateOf<List<Release>?>(null)
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)

    /** Torrents envoyés depuis cette fiche, et leur version : leur nom dans Deluge n'est pas toujours celui du titre. */
    var sentTorrents by mutableStateOf<Map<String, Release>>(emptyMap())

    /** Série de la bibliothèque : ce qu'on en a déjà, pour ne recommander que ce qui manque. */
    var progress by mutableStateOf<ShowProgress?>(null)

    /** Vrai une fois la bibliothèque consultée (ou muette) : la recommandation ne changera plus sous les yeux. */
    var libraryChecked by mutableStateOf(false)

    /** Un téléchargement de ce titre a été vu en cours, et le titre n'est pas encore dans la bibliothèque. */
    var awaitingLibrary = false

    /** Heure du dernier chargement complet ; 0 tant qu'il n'a pas abouti. */
    var loadedAt = 0L
}

/**
 * État d'une fiche TMDb (Nouveautés, titres associés, filmographies), hors de la composition. Au retour d'une
 * fiche associée ou d'un acteur, et à la réouverture d'une fiche récente, tout est déjà là : le contenu est
 * réaffiché d'un bloc, puis mis à jour sur place s'il date.
 */
internal class DiscoverDetailsViewModel(private val app: HomingApp, private val kind: MediaKind, private val tmdbId: Int) : ViewModel() {
    val state: DiscoverDetailsState = memory.getOrPut("${kind.path}:$tmdbId") { DiscoverDetailsState() }.also {
        if (it.item == null) it.item = app.tmdb.cachedDetail(kind, tmdbId)
    }
    private var job: Job? = null
    private var searchJob: Job? = null
    private var libraryJob: Job? = null

    init {
        // Recherche interrompue avec l'écran précédent : elle repartira au chargement.
        state.searching = false
        state.error = null
    }

    fun load(settings: AppSettings) {
        if (job?.isActive == true) return
        if (System.currentTimeMillis() - state.loadedAt < FICHE_TTL_MS) {
            // Indexeur muet à la visite précédente : on lui redemande.
            if (state.searchError != null && settings.indexerReady && settings.delugeReady) search(settings)
            return
        }
        job = viewModelScope.launch {
            val extras = if (settings.tmdbReady) listOf(launch { loadLogo() }, launch { loadCast() }, launch { loadBelow(settings) }) else emptyList()
            if (!settings.tmdbReady) {
                state.logoPending = false
                state.cast = emptyList()
            }
            val loaded = runCatching { app.tmdb.detail(kind, tmdbId) }.reported("Fiche Découvrir · TMDb detail")
            ensureActive()
            loaded.onSuccess { state.item = it; state.error = null }.onFailure { if (state.item == null) state.error = it.readable() }
            val item = loaded.getOrNull() ?: return@launch
            launch {
                loadInLibrary(item, settings)
                state.libraryChecked = true
            }
            // On interroge l'indexeur dès l'ouverture de la fiche : le lien de téléchargement est là tout de suite.
            if (settings.indexerReady && settings.delugeReady) search(settings)
            extras.forEach { it.join() }
            state.loadedAt = System.currentTimeMillis()
        }
    }

    private suspend fun loadLogo() {
        val url = runCatching { app.tmdb.titleLogo(kind, tmdbId) }.reported("Fiche Découvrir · TMDb titleLogo").getOrNull()
        if (url != null) state.logoUrl = url
        state.logoPending = false
    }

    private suspend fun loadCast() {
        val cast = runCatching { app.tmdb.titleCast(kind, tmdbId) }.reported("Fiche Découvrir · TMDb titleCast").getOrNull()
        if (cast != null || state.cast == null) state.cast = cast.orEmpty()
    }

    /** Critiques puis titres associés, publiés ensemble : la seconde rangée n'est pas poussée par la première. */
    private suspend fun loadBelow(settings: AppSettings) {
        val below = loadReviewsAndRelated(app, kind, tmdbId, "Fiche Découvrir")
        if (state.reviews.isEmpty()) state.reviews = below.reviews
        if (below.related.isNotEmpty()) state.related = below.related
        kotlinx.coroutines.coroutineScope {
            if (settings.plexReady && below.related.isNotEmpty()) launch {
                runCatching { libraryHits(app, below.related, settings) }.getOrNull()?.let { state.relatedInLibrary = it }
            }
            launch { translateReviews(app, below.reviews, "Fiche Découvrir") { state.reviews = state.reviews.with(it) } }
        }
    }

    /** Est-ce déjà dans la bibliothèque Plex, même sous un autre nom ? */
    private suspend fun loadInLibrary(item: TmdbItem, settings: AppSettings) {
        if (!settings.plexReady) return
        runCatching { app.titleSearch.ownedAmong(listOf(item), settings) }.reported("Fiche Découvrir · Bibliothèque")
            .getOrNull()?.let { state.inLibrary = it.values.firstOrNull() }
        state.inLibrary?.takeIf { kind == MediaKind.TV }?.let { loadProgress(item, it, settings) }
    }

    private suspend fun loadProgress(item: TmdbItem, show: PlexItem, settings: AppSettings) {
        state.progress = showProgress(app, show.ratingKey, tmdbId, item.seasonCount, settings, "Fiche Découvrir") ?: return
    }

    /**
     * Suit le téléchargement du titre, tant que la fiche est ouverte. Une fois terminé, Plex met un moment à le
     * référencer : on lui demande d'analyser ses dossiers, puis on relit la bibliothèque, de moins en moins
     * souvent, jusqu'à ce que le titre y soit.
     */
    fun onDownload(complete: Boolean, settings: AppSettings) {
        if (!settings.plexReady || state.inLibrary != null) return
        if (!complete) {
            state.awaitingLibrary = true
            return
        }
        if (!state.awaitingLibrary || libraryJob?.isActive == true) return
        libraryJob = viewModelScope.launch {
            LIBRARY_RETRIES_S.forEachIndexed { attempt, seconds ->
                // Redemandé une fois : à la fin du téléchargement, le fichier peut être encore en cours de déplacement.
                if (attempt == 0 || attempt == SECOND_SCAN) scanLibraries()
                delay(seconds * 1000L)
                val item = state.item ?: return@forEachIndexed
                app.titleSearch.reread(settings)
                loadInLibrary(item, settings)
                if (state.inLibrary != null) {
                    state.awaitingLibrary = false
                    return@launch
                }
            }
            state.awaitingLibrary = false
        }
    }

    private suspend fun scanLibraries() {
        val type = if (kind == MediaKind.TV) "show" else "movie"
        runCatching { app.plex.libraries().filter { it.type == type }.forEach { app.plex.refreshLibrary(it.key) } }
            .reported("Fiche Découvrir · Plex refreshLibrary")
    }

    fun search(settings: AppSettings) {
        val target = state.item ?: return
        if (searchJob?.isActive == true) return
        state.searching = true
        state.searchError = null
        // Un tracker français nomme les releases avec le titre ORIGINAL (« Runner.2026.FRENCH… »), pas le
        // titre français de TMDb (« Le Transport »). On interroge donc les deux (+ titres alternatifs),
        // puis on fusionne.
        val queries = listOfNotNull(target.displayTitle, target.originalTitle, target.title, target.originalName)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        searchJob = viewModelScope.launch {
            // Les titres sont cherchés en même temps ; l'ordre de fusion reste celui des titres.
            val results = queries.map { q ->
                async { runCatching { if (kind == MediaKind.TV) app.indexer.searchShow(settings, q) else app.indexer.search(settings, q) }.reported("Fiche Découvrir · Indexeur search") }
            }.map { it.await() }
            ensureActive()
            val merged = results.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.downloadUrl }
            val firstError = results.firstNotNullOfOrNull { it.exceptionOrNull() }
            // La recherche rend aussi des titres au nom proche : seul ce titre-ci est proposé.
            val matching = releasesOf(merged, target)
            // Une recherche sur deux en échec et rien dans l'autre : on ne sait pas, ce n'est pas « rien trouvé ».
            if (matching.isEmpty() && firstError != null) state.searchError = firstError.readable() else state.releases = matching
            state.searching = false
        }
    }

    private companion object {
        val memory = RecentMap<String, DiscoverDetailsState>(30)

        /** Attente avant chaque relecture de la bibliothèque, en secondes : six minutes en tout. */
        val LIBRARY_RETRIES_S = listOf(5, 10, 15, 30, 30, 60, 60, 60, 90)
        const val SECOND_SCAN = 3
    }
}

/** Épisodes d'une série présents dans la bibliothèque et ceux déjà diffusés, ou null si Plex ne répond pas. */
internal suspend fun showProgress(app: HomingApp, ratingKey: String, tmdbId: Int?, seasonCount: Int?, settings: AppSettings, source: String): ShowProgress? {
    val owned = runCatching { app.plex.ownedEpisodes(ratingKey) }.reported("$source · épisodes de la bibliothèque").getOrNull() ?: return null
    val today = java.time.LocalDate.now().toString()
    val aired = if (!settings.tmdbReady || tmdbId == null) emptyMap() else kotlinx.coroutines.coroutineScope {
        (1..(seasonCount ?: 0)).map { season ->
            async { season to app.tmdb.seasonEpisodes(tmdbId, season).filterValues { !it.airDate.isNullOrBlank() && it.airDate <= today }.keys }
        }.map { it.await() }.toMap()
    }
    return ShowProgress(owned, aired)
}

/** Au-delà, une fiche rouverte est relue en arrière-plan (elle s'affiche tout de même aussitôt). */
internal const val FICHE_TTL_MS = 10 * 60 * 1000L

internal class ReviewsAndRelated(val reviews: List<TmdbReview>, val related: List<TmdbItem>)

/** Critiques (dans leur langue d'origine) et titres associés TMDb d'un titre, demandées en parallèle. */
internal suspend fun loadReviewsAndRelated(app: HomingApp, kind: MediaKind, id: Int, source: String): ReviewsAndRelated =
    kotlinx.coroutines.coroutineScope {
        val reviews = async { runCatching { app.tmdb.reviews(kind, id) }.reported("$source · TMDb reviews").getOrDefault(emptyList()) }
        val related = async { runCatching { app.tmdb.related(kind, id) }.reported("$source · TMDb titres associés").getOrDefault(emptyList()) }
        ReviewsAndRelated(reviews.await(), related.await())
    }

/**
 * Traduit les avis en français (Workers AI via le service de suivi) et donne à [show] chacun de ceux qui ont changé.
 * Une seule demande pour tous les avis d'une fiche (par paquets de [TRANSLATE_BATCH]) : le service les traduit en
 * parallèle et garde ses traductions, donc une fiche rouverte coûte une demande au lieu d'une par avis.
 */
internal suspend fun translateReviews(app: HomingApp, raw: List<TmdbReview>, source: String, show: (TmdbReview) -> Unit) =
    kotlinx.coroutines.coroutineScope {
        val settings = app.settings.current()
        if (settings.trackingReady) raw.chunked(io.github.gmalfray.homing.data.tracking.TRANSLATE_BATCH).forEach { batch ->
            launch {
                val french = runCatching { app.trackingApi.translateAll(settings, batch.map { it.content }) }
                    .reported("$source · Traduction des avis").getOrNull() ?: return@launch
                batch.zip(french).forEach { (review, text) ->
                    val clean = text.withoutEmphasis()
                    if (clean.trim() != review.content.trim()) show(review.copy(content = clean, original = review.content))
                }
            }
        }
    }

/** Retire la mise en forme Markdown (« *Insomnia* »), que le traducteur ajoute parfois autour des titres. */
internal fun String.withoutEmphasis() = replace(Regex("""(\*{1,3})(?=\S)([^*\n]*[^*\s])\1"""), "$2")

/** Remplace l'avis de même identifiant, sans toucher aux autres. */
internal fun List<TmdbReview>.with(review: TmdbReview) = map { if (it.id == review.id) review else it }
