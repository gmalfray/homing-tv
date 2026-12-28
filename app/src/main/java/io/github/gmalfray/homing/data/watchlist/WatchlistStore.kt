package io.github.gmalfray.homing.data.watchlist

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.plex.PlexWatchlistClient
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString

private val Context.watchlistStore by preferencesDataStore(name = "homing_watchlist")

// L'ancienne liste, propre à l'appareil, reste sous la clé « items » : elle n'est ni lue ni envoyée à Plex.
private val PLEX_ITEMS = stringPreferencesKey("plex_items")

/**
 * « Ma liste » : la watchlist du compte Plex, partagée entre les appareils. Plex fait foi ; l'appareil en
 * garde une copie pour l'afficher sans attendre, ou quand Plex ne répond pas.
 */
class WatchlistStore(
    private val store: DataStore<Preferences>,
    private val client: PlexWatchlistClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, client: PlexWatchlistClient) : this(context.watchlistStore, client)

    // Une lecture et un ajout ne se croisent pas : la liste lue avant l'ajout effacerait le nouveau titre.
    private val lock = Mutex()
    private var refreshedAt = 0L

    /** Dernière copie connue, ou null si la watchlist n'a encore jamais été lue. */
    val flow: Flow<List<WatchlistEntry>?> = store.data.map { decode(it[PLEX_ITEMS]) }

    /** Relit la watchlist chez Plex, sauf si elle vient de l'être ([maxAgeMs]). */
    suspend fun refresh(maxAgeMs: Long = 0L): Result<Unit> {
        val read = lock.withLock {
            if (maxAgeMs > 0 && now() - refreshedAt < maxAgeMs) return Result.success(Unit)
            runCatching {
                val known = flow.first().orEmpty().associateBy { it.id }
                save(client.all().map { it.copy(tmdbId = it.tmdbId ?: known[it.id]?.tmdbId) })
                refreshedAt = now()
            }.reported("Plex · watchlist")
        }
        if (read.isSuccess) identify()
        return read
    }

    /**
     * Demande une fois pour toutes l'identifiant TMDb des titres qui n'en ont pas : la watchlist ne le donne
     * pas, et il sert à reconnaître ces titres sur les fiches Nouveautés.
     */
    private suspend fun identify() {
        for (batch in flow.first().orEmpty().filter { it.tmdbId == null }.chunked(BATCH)) {
            val ids = coroutineScope {
                batch.map { entry -> async { runCatching { client.entry(entry.id) }.map { entry.id to (it?.tmdbId ?: 0) }.getOrNull() } }.awaitAll()
            }.filterNotNull().toMap()
            // Plex ne répond plus : inutile d'insister, la prochaine lecture reprendra.
            if (ids.isEmpty()) return
            lock.withLock { save(flow.first().orEmpty().map { it.copy(tmdbId = it.tmdbId ?: ids[it.id]) }) }
        }
    }

    /** Ajoute ou retire le titre chez Plex, puis dans la copie locale une fois que Plex a accepté. */
    suspend fun set(title: WatchlistTitle, wanted: Boolean): Result<Unit> = lock.withLock {
        runCatching {
            val list = flow.first().orEmpty()
            val listed = list.filter(title::matches)
            if (wanted) {
                if (listed.isNotEmpty()) return@runCatching
                val entry = title.plexId?.let { client.entry(it) }
                    ?: title.tmdbId?.let { client.find(title.type, it, title.titles, title.year) }
                    ?: error("Plex ne connaît pas ce titre.")
                client.add(entry.id)
                save(listOf(entry) + list.filterNot { it.id == entry.id })
            } else {
                listed.forEach { client.remove(it.id) }
                save(list - listed.toSet())
            }
        }.reported("Plex · modification de la watchlist")
    }

    suspend fun remove(entry: WatchlistEntry): Result<Unit> =
        set(WatchlistTitle(entry.type, listOf(entry.title), entry.year, plexId = entry.id), wanted = false)

    /** Oublie la copie locale quand l'appareil change de compte Plex. */
    suspend fun forget() = lock.withLock {
        refreshedAt = 0L
        store.edit { it.remove(PLEX_ITEMS) }
        Unit
    }

    private suspend fun save(list: List<WatchlistEntry>) {
        store.edit { it[PLEX_ITEMS] = AppJson.encodeToString(list) }
    }

    private fun decode(raw: String?): List<WatchlistEntry>? =
        raw?.let { runCatching { AppJson.decodeFromString<List<WatchlistEntry>>(it) }.getOrNull() }

    private companion object {
        const val BATCH = 8
    }
}
