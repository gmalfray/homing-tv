package io.github.gmalfray.homing.data.indexer

import io.github.gmalfray.homing.data.ErrorReport
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Une œuvre du flux « dernières sorties », reconstituée à partir des torrents que C411 vient de publier.
 * Chaque torrent C411 porte son [Release.tmdbId] : on regroupe donc par film/série (un seul tmdbid =
 * une seule carte, quelles que soient les versions), et on enrichit via TMDb pour l'affiche et le titre.
 */
@Serializable
data class FeedFilm(
    val tmdbId: Int,
    val kind: MediaKind,
    val item: TmdbItem?,
    val year: Int?,
    val latestUploadMs: Long,
    val torrents: List<Release>,
)

/**
 * Charge les dernières sorties de C411 et les enrichit via TMDb (par id exact, pas par titre : zéro
 * ambiguïté d'homonyme). Résultat mis en cache : revenir sur l'écran ne relance aucun appel réseau.
 */
class RecentFeed(
    private val indexer: TorznabClient,
    private val tmdb: TmdbClient,
    private val cacheFile: File,
    private val settings: suspend () -> AppSettings,
) {
    @Serializable
    private data class Cached(val at: Long, val films: List<FeedFilm>)
    @Volatile private var cache: Cached? = null
    // Fenêtres plus larges (« 7 jours »), chargées à la demande et plafonnées : cache mémoire par clé.
    private val windowCache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    /** Dernier flux connu en mémoire, même un peu ancien : de quoi réafficher l'écran sans attendre [load]. */
    fun peek(): List<FeedFilm>? = cache?.films

    /** Même chose pour une fenêtre chargée par [loadWindow]. */
    fun peekWindow(key: String): List<FeedFilm>? = windowCache[key]?.films

    suspend fun load(force: Boolean = false): List<FeedFilm> {
        val now = System.currentTimeMillis()
        cache?.takeIf { !force && now - it.at < TTL_MS }?.let { return it.films }
        // Démarrage à froid : si la mémoire est vide, on sert le disque récent sans réseau (launcher instantané),
        // en reprenant son horodatage pour qu'un rafraîchissement normal reparte après le TTL mémoire.
        if (!force && cache == null) {
            readDisk(cacheFile)?.takeIf { now - it.at < DISK_TTL_MS }?.let {
                cache = it
                return it.films
            }
        }
        val s = settings()
        val films = buildFilms(indexer.recent(s), ceiling = Int.MAX_VALUE, s = s)
        val fresh = Cached(System.currentTimeMillis(), films)
        cache = fresh
        writeDisk(cacheFile, fresh)
        return films
    }

    /**
     * Charge une fenêtre plus large que le flux léger : on pagine C411 jusqu'à [windowStartMs] (ou à la
     * limite de torrents), puis on PLAFONNE à [ceiling] œuvres AVANT d'enrichir pour borner le nombre
     * d'appels TMDb. Cache séparé (mémoire + disque) par [key] : ne touche pas au flux du launcher.
     * À ce volume (C411 publie ~900 titres/jour) « 7 jours » montre les plus récentes dans la limite, pas
     * l'intégralité de la semaine.
     */
    suspend fun loadWindow(key: String, windowStartMs: Long, ceiling: Int, force: Boolean = false): List<FeedFilm> {
        val now = System.currentTimeMillis()
        val diskFile = File(cacheFile.parentFile, "recent_feed_$key.json")
        windowCache[key]?.takeIf { !force && now - it.at < TTL_MS }?.let { return it.films }
        if (!force && !windowCache.containsKey(key)) {
            readDisk(diskFile)?.takeIf { now - it.at < DISK_TTL_MS }?.let {
                windowCache[key] = it
                return it.films
            }
        }
        val s = settings()
        val releases = indexer.recentUntil(s, windowStartMs, maxItems = ceiling * 2)
        val films = buildFilms(releases, ceiling = ceiling, s = s)
        val fresh = Cached(System.currentTimeMillis(), films)
        windowCache[key] = fresh
        writeDisk(diskFile, fresh)
        return films
    }

    /** Regroupe par œuvre (tmdbid), garde les plus récentes, plafonne, puis enrichit via TMDb (gate). */
    private suspend fun buildFilms(releases: List<Release>, ceiling: Int, s: AppSettings): List<FeedFilm> {
        val groups = releases.asSequence()
            .filter { !it.tmdbId.isNullOrBlank() }
            .groupBy { it.tmdbId!! }
            .mapNotNull { (idStr, rels) ->
                val id = idStr.toIntOrNull() ?: return@mapNotNull null
                Triple(id, rels, rels.maxOf { it.pubEpochMs ?: 0L })
            }
            .sortedByDescending { it.third }
            .take(ceiling)
        val gate = Semaphore(8)
        return coroutineScope {
            groups.map { (id, rels, latest) ->
                async {
                    val kind = if (rels.any { it.isShow }) MediaKind.TV else MediaKind.MOVIE
                    val detail = if (s.tmdbReady) {
                        gate.withPermit { runCatching { tmdb.detail(kind, id) }
                            // Fiche absente de TMDb (404) : sortie mal identifiée, cas courant, rien à signaler.
                            .onFailure { if ((it as? HttpException)?.code != 404) ErrorReport.note("Nouveautés · fiche TMDb", it) }
                            .getOrNull() }
                    } else {
                        null
                    }
                    FeedFilm(
                        tmdbId = id,
                        kind = kind,
                        item = detail,
                        year = detail?.year,
                        latestUploadMs = latest,
                        torrents = rels,
                    )
                }
            }.awaitAll()
        }.sortedByDescending { it.latestUploadMs }
    }

    fun invalidate() {
        cache = null
        windowCache.clear()
    }

    private suspend fun readDisk(file: File): Cached? = withContext(Dispatchers.IO) {
        runCatching { if (file.exists()) AppJson.decodeFromString<Cached>(file.readText()) else null }.getOrNull()
    }

    private suspend fun writeDisk(file: File, data: Cached) = withContext(Dispatchers.IO) {
        runCatching { file.writeText(AppJson.encodeToString(data)) }.reported("Nouveautés · écriture du cache")
        Unit
    }

    companion object {
        private const val TTL_MS = 5 * 60 * 1000L
        private const val DISK_TTL_MS = 60 * 60 * 1000L
    }
}
