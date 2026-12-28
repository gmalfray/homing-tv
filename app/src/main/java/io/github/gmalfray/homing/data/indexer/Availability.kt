package io.github.gmalfray.homing.data.indexer

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Titres que l'indexeur propose au téléchargement, pour la pastille « à télécharger » des rangées TMDb.
 *
 * L'indexeur limite les recherches d'affilée : les titres sont cherchés un par un, espacés de [spacingMs],
 * et chaque réponse est gardée sur disque. C411 refuse au bout d'une minute à 2 s d'écart ; l'écart choisi
 * laisse aussi de la place aux recherches des fiches. Après un refus on attend, de plus en plus longtemps,
 * puis on reprend au même titre.
 */
class Availability(
    private val indexer: TorznabClient,
    private val cacheFile: File,
    private val spacingMs: Long = 6_000L,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Answer(val at: Long, val found: Boolean)

    private val lock = Mutex()
    private var answers: MutableMap<String, Answer>? = null
    private var pausedUntil = 0L

    private val _found = MutableStateFlow<Set<Pair<MediaKind, Int>>>(emptySet())

    /** Titres trouvés chez l'indexeur, d'après les réponses connues. */
    val found: StateFlow<Set<Pair<MediaKind, Int>>> = _found.asStateFlow()

    /** Cherche ceux de [titles] dont on n'a pas de réponse récente ; [found] se complète au fil des réponses. */
    suspend fun check(titles: List<TmdbItem>, settings: AppSettings) = lock.withLock {
        val known = answers ?: readDisk().also { answers = it; publish(it) }
        if (!settings.indexerReady) return@withLock
        val stale = titles.distinctBy { key(it) }.filter { !isFresh(known[key(it)]) }
        var pause = PAUSE_MS
        for (item in stale) {
            while (true) {
                delay(pausedUntil - now())
                try {
                    known[key(item)] = Answer(now(), isOnIndexer(item, settings))
                    pause = PAUSE_MS
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure<Unit>(e).reported("Pastilles · Indexeur search")
                    pausedUntil = now() + pause
                    pause = (pause * 2).coerceAtMost(MAX_PAUSE_MS)
                }
            }
            publish(known)
            writeDisk(known)
        }
    }

    /** Titre français d'abord, puis titre original : les releases portent l'un ou l'autre. */
    private suspend fun isOnIndexer(item: TmdbItem, settings: AppSettings): Boolean =
        listOfNotNull(item.displayTitle, item.originalTitle, item.originalName)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            .any { query ->
                delay(spacingMs)
                releasesOf(indexer.search(settings, query), item).isNotEmpty()
            }

    private fun isFresh(answer: Answer?) =
        answer != null && now() - answer.at < if (answer.found) FOUND_TTL_MS else MISSING_TTL_MS

    private fun publish(known: Map<String, Answer>) {
        _found.value = known.filterValues { it.found }.keys.mapNotNullTo(HashSet()) { key ->
            val kind = MediaKind.entries.firstOrNull { it.path == key.substringBefore(':') }
            val id = key.substringAfter(':').toIntOrNull()
            if (kind != null && id != null) kind to id else null
        }
    }

    private fun key(item: TmdbItem) = "${item.kind.path}:${item.id}"

    private suspend fun readDisk(): MutableMap<String, Answer> = withContext(Dispatchers.IO) {
        runCatching { AppJson.decodeFromString<Map<String, Answer>>(cacheFile.readText()) }.getOrDefault(emptyMap())
            .filterValues { isFresh(it) }.toMutableMap()
    }

    private suspend fun writeDisk(known: Map<String, Answer>) = withContext(Dispatchers.IO) {
        runCatching { cacheFile.writeText(AppJson.encodeToString(known)) }.reported("Pastilles · écriture du cache")
        Unit
    }

    private companion object {
        const val HOUR_MS = 60 * 60 * 1000L
        /** Un titre proposé le reste en général ; un titre absent peut arriver dans la journée. */
        const val FOUND_TTL_MS = 72 * HOUR_MS
        const val MISSING_TTL_MS = 12 * HOUR_MS
        const val PAUSE_MS = 2 * 60 * 1000L
        const val MAX_PAUSE_MS = HOUR_MS
    }
}
