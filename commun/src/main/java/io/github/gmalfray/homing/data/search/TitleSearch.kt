package io.github.gmalfray.homing.data.search

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.ui.normalizeTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Résultats d'une recherche ; [tmdb] vaut null tant que TMDb n'a pas répondu, [done] marque la fin. [plexDown] et
 * [tmdbDown] : ce service n'a pas répondu, son absence de résultat ne veut donc rien dire.
 */
data class SearchResults(
    val library: List<PlexItem>,
    val tmdb: List<TmdbItem>?,
    val done: Boolean,
    val plexDown: Boolean = false,
    val tmdbDown: Boolean = false,
)

/** Recherche tolérante aux fautes dans la bibliothèque Plex et sur TMDb. */
class TitleSearch(
    private val plex: PlexClient,
    private val tmdb: TmdbClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val item: PlexItem, val key: FuzzyTitle.Key)
    private class Index(val server: String, val at: Long, val entries: List<Entry>)

    private val indexLock = Mutex()
    @Volatile private var index: Index? = null

    private class Last(val query: String, val server: String, val results: SearchResults)
    @Volatile private var last: Last? = null

    /** Résultats complets de la dernière recherche, si c'était [query] ; null sinon. */
    fun lastResults(query: String, settings: AppSettings): SearchResults? =
        last?.takeIf { it.query == query && it.server == settings.plexServerUrl }?.results

    /** Charge les titres de la bibliothèque à l'avance, pour que la première recherche n'attende pas. */
    suspend fun prepare(settings: AppSettings) {
        libraryIndex(settings)
    }

    /** Relit la bibliothèque sans attendre la fin de vie de l'index : un téléchargement vient de la rejoindre. */
    suspend fun reread(settings: AppSettings) {
        libraryIndex(settings, reread = true)
    }

    /**
     * Ceux de [titles] que la bibliothèque possède déjà, avec leur fiche Plex : reconnus par leur identifiant
     * TMDb (Plex peut les connaître sous un autre nom), sinon par leur titre exact : seul si Plex ne donne pas
     * d'identifiant, avec l'année à un an près s'il en donne un autre (Plex a pu mal identifier le fichier). Une seule lecture de la bibliothèque, quel que soit le nombre de titres. Null si Plex n'a pas répondu.
     */
    suspend fun ownedAmong(titles: List<TmdbItem>, settings: AppSettings): Map<Pair<MediaKind, Int>, PlexItem>? = withContext(Dispatchers.Default) {
        val entries = libraryIndex(settings)
        if (settings.plexReady && entries.isEmpty()) return@withContext null
        val (identified, unidentified) = entries.map { it.item }.partition { it.tmdbId != null }
        val byId = identified.associateBy { it.type to it.tmdbId }
        val byName = unidentified.associateBy { it.type to normalizeTitle(it.displayTitle) }
        val misidentified = identified.groupBy { it.type to normalizeTitle(it.displayTitle) }
        buildMap {
            for (title in titles) {
                val name = plexType(title) to normalizeTitle(title.displayTitle)
                val owned = byId[plexType(title) to title.id] ?: byName[name] ?: misidentified[name]?.firstOrNull { sameYear(it.year, title.year) } ?: continue
                put(title.kind to title.id, owned)
            }
        }
    }

    /** La bibliothèque d'abord, puis le tout en une fois quand TMDb et les rapprochements sont prêts. */
    fun search(query: String, settings: AppSettings): Flow<SearchResults> = flow {
        val key = FuzzyTitle.key(query)
        val answer = if (settings.plexReady) {
            runCatching { plex.search(query) }.reported("Recherche · Plex search")
        } else {
            Result.success(emptyList())
        }
        val exact = answer.getOrDefault(emptyList())
        val plexDown = answer.isFailure
        val known = knownEntries(settings)
        emit(SearchResults(withClose(exact, query, key, known), tmdb = null, done = false, plexDown = plexDown))

        val found = if (settings.tmdbReady) tmdbTitles(query, key) else emptyList()
        val titles = found.orEmpty()
        // Plex en panne : sa bibliothèque telle que lue la dernière fois dit encore ce qu'on possède.
        val entries = if (plexDown) known else libraryIndex(settings)
        val library = withClose(exact, query, key, entries, titleMatches = titles.any { distance(key, it) != null })
        val alsoOwned = if (plexDown && entries.isEmpty()) emptyList() else owned(titles, library, entries, settings)
        val results = SearchResults(library + alsoOwned, titles, done = true, plexDown = plexDown, tmdbDown = found == null)
        // Une recherche incomplète est à refaire, pas à reprendre.
        if (!plexDown && found != null) last = Last(query, settings.plexServerUrl, results)
        emit(results)
    }.flowOn(Dispatchers.Default)

    /**
     * Réponses de Plex dont le titre correspond, puis titres proches de la recherche, du plus ressemblant au
     * moins ressemblant, et enfin ce que Plex a trouvé autrement (par un acteur « Billy », par exemple). Quand aucun
     * titre ne correspond nulle part, ces derniers ne restent que si leur raison se voit : pour une suite de
     * lettres sans aucun sens, Plex rend quand même des titres pris au hasard.
     */
    private fun withClose(
        exact: List<PlexItem>,
        text: String,
        query: FuzzyTitle.Key,
        entries: List<Entry>,
        titleMatches: Boolean = false,
    ): List<PlexItem> {
        val seen = exact.mapTo(HashSet()) { it.ratingKey }
        val close = entries.filter { it.item.ratingKey !in seen }
            .mapNotNull { e -> FuzzyTitle.distance(query, e.key)?.let { it to e.item } }
            .sortedBy { it.first }
            .take(MAX_CLOSE)
        val (byTitle, otherwise) = exact.partition { FuzzyTitle.distance(query, FuzzyTitle.key(it.displayTitle)) != null }
        val kept = if (titleMatches || byTitle.isNotEmpty() || close.isNotEmpty()) otherwise else otherwise.filter { explained(it, text, query) }
        return byTitle + close.map { it.second } + kept
    }

    /** Vrai si [item] porte la recherche ailleurs que dans son titre : titre original, personne, ou mot commencé. */
    private fun explained(item: PlexItem, text: String, query: FuzzyTitle.Key): Boolean {
        val start = " " + normalizeTitle(text)
        val names = listOfNotNull(item.title, item.originalTitle, item.reasonTitle) + item.roles.map { it.tag } + item.directors.map { it.tag }
        return names.any { start in " " + normalizeTitle(it) || FuzzyTitle.distance(query, FuzzyTitle.key(it)) != null }
    }

    /** Null si TMDb n'a pas répondu. */
    private suspend fun tmdbTitles(query: String, key: FuzzyTitle.Key): List<TmdbItem>? = coroutineScope {
        val asked = async { runCatching { tmdb.searchTitles(query) }.reported("Recherche · TMDb searchTitles").getOrNull() }
        val respelled = SearchVariants.respellings(query).map { async { ask(it) } }.awaitAll().flatten()
        val direct = asked.await() ?: return@coroutineScope null
        val close = (direct + respelled).any { (distance(key, it) ?: Int.MAX_VALUE) <= CONTAINS }
        val relaxed = if (close) {
            emptyList()
        } else {
            SearchVariants.relaxed(query).flatMap { q -> (1..RELAXED_PAGES).map { page -> async { ask(q, page) } } }.awaitAll().flatten()
        }
        rank(key, direct, respelled + relaxed)
    }

    private suspend fun ask(query: String, page: Int = 1): List<TmdbItem> =
        runCatching { tmdb.searchTitles(query, page) }.reported("Recherche · TMDb searchTitles").getOrDefault(emptyList())

    /**
     * Les titres qui contiennent la recherche d'abord, du plus connu au moins connu (avec un avantage au titre
     * identique, sans quoi il se perdrait sous ses homonymes plus longs), puis les plus approchants. Tout ce que TMDb a
     * rendu pour la recherche telle quelle est gardé (il connaît d'autres titres que ceux affichés) ; les
     * réponses aux variantes ne le sont que si elles ressemblent à la demande.
     */
    private fun rank(key: FuzzyTitle.Key, direct: List<TmdbItem>, others: List<TmdbItem>): List<TmdbItem> {
        val ranked = direct.map { it to (distance(key, it) ?: (CONTAINS + 1)) } +
            others.mapNotNull { item -> distance(key, item)?.let { item to it } }
        return ranked.distinctBy { it.first.kind to it.first.id }
            .sortedWith(
                compareBy<Pair<TmdbItem, Int>> { maxOf(it.second, CONTAINS) }
                    .thenByDescending { (item, distance) -> item.popularity * if (distance == 0) SAME_TITLE_BOOST else 1 },
            )
            .map { it.first }
            // Les identifiants de film et de série se recoupent, et la rangée les prend pour clés.
            .distinctBy { it.id }
            .take(MAX_TITLES)
    }

    private fun distance(key: FuzzyTitle.Key, item: TmdbItem): Int? =
        listOfNotNull(item.displayTitle, item.originalTitle ?: item.originalName)
            .mapNotNull { FuzzyTitle.distance(key, FuzzyTitle.key(it)) }.minOrNull()

    /**
     * Titres TMDb déjà dans la bibliothèque mais que la recherche n'y a pas trouvés (« 5 » pour « Cinq »,
     * titre d'une autre langue) : TMDb les résout, on les retrouve par leur identifiant ou leur titre exact.
     */
    private suspend fun owned(titles: List<TmdbItem>, library: List<PlexItem>, entries: List<Entry>, settings: AppSettings): List<PlexItem> {
        if (!settings.plexReady) return emptyList()
        val seen = library.mapTo(HashSet()) { it.ratingKey }
        val seenIds = library.mapNotNullTo(HashSet()) { item -> item.tmdbId?.let { item.type to it } }
        val missing = titles.take(MAX_OWNED).filter { (plexType(it) to it.id) !in seenIds }
        val found = coroutineScope {
            missing.map { title ->
                async {
                    val candidates = if (entries.isNotEmpty()) {
                        entries.map { it.item }
                    } else {
                        runCatching { plex.search(title.displayTitle) }.reported("Recherche · Plex search").getOrDefault(emptyList())
                    }
                    val sameKind = candidates.filter { it.type == plexType(title) }
                    sameKind.firstOrNull { it.tmdbId == title.id }
                        ?: normalizeTitle(title.displayTitle).let { wanted ->
                            sameKind.firstOrNull { it.tmdbId == null && normalizeTitle(it.displayTitle) == wanted }
                        }
                }
            }.awaitAll()
        }
        return found.filterNotNull().distinctBy { it.ratingKey }.filter { it.ratingKey !in seen }
    }

    /** Même année à un an près : les dates de sortie varient d'un pays à l'autre. Faux si l'une est inconnue. */
    private fun sameYear(a: Int?, b: Int?) = a != null && b != null && kotlin.math.abs(a - b) <= 1

    private fun plexType(item: TmdbItem) = if (item.kind == MediaKind.TV) "show" else "movie"

    private fun isFresh(index: Index, settings: AppSettings) =
        index.server == settings.plexServerUrl && now() - index.at < INDEX_TTL_MS

    /** Derniers titres lus sur ce serveur, même anciens. */
    private fun knownEntries(settings: AppSettings): List<Entry> =
        index?.takeIf { settings.plexReady && it.server == settings.plexServerUrl }?.entries.orEmpty()

    /** Titres de toute la bibliothèque, gardés quelques minutes. Si Plex ne répond pas, les derniers connus. */
    private suspend fun libraryIndex(settings: AppSettings, reread: Boolean = false): List<Entry> {
        if (!settings.plexReady) return emptyList()
        return indexLock.withLock {
            index?.takeIf { !reread && isFresh(it, settings) }?.let { return@withLock it.entries }
            val items = runCatching { plex.libraries().flatMap { plex.allTitles(it) } }.reported("Recherche · titres Plex").getOrNull()
                ?: return@withLock knownEntries(settings)
            val entries = items.distinctBy { it.ratingKey }.map { Entry(it, FuzzyTitle.key(it.displayTitle)) }
            index = Index(settings.plexServerUrl, now(), entries)
            entries
        }
    }

    internal companion object {
        /** Écart d'un titre qui contient la recherche, à l'oreille (voir [FuzzyTitle.distance]). */
        const val CONTAINS = 1
        const val SAME_TITLE_BOOST = 5
        const val MAX_CLOSE = 20
        const val MAX_TITLES = 30
        const val MAX_OWNED = 6
        const val RELAXED_PAGES = 2
        /** Aussi le rythme auquel les pastilles relisent la bibliothèque. */
        const val INDEX_TTL_MS = 10 * 60 * 1000L
    }
}
