package io.github.gmalfray.homing.data.plex

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.text
import io.github.gmalfray.homing.data.watchlist.WatchlistEntry
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Watchlist du compte Plex, servie par le catalogue en ligne de Plex et non par le serveur de l'utilisateur :
 * elle demande le jeton du compte. Plex ne documente pas ces adresses, reprises de python-plexapi.
 */
class PlexWatchlistClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://discover.provider.plex.tv",
    private val settings: suspend () -> AppSettings,
) {
    private suspend fun request(path: String, params: Map<String, String>): Request.Builder {
        val s = settings()
        check(s.plexAccountToken.isNotBlank()) { "Compte Plex non relié" }
        val url = (baseUrl + path).toHttpUrl().newBuilder()
        params.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return Request.Builder().url(url.build()).plexHeaders(s.clientId, s.plexAccountToken)
            .header("Accept", "application/json")
            .header("X-Plex-Language", "fr")
    }

    private suspend fun get(path: String, params: Map<String, String> = emptyMap()): CatalogContainer =
        AppJson.decodeFromString<CatalogResponse>(http.text(request(path, params).build())).container

    /** Toute la watchlist, du dernier ajout au plus ancien. */
    suspend fun all(): List<WatchlistEntry> {
        val found = mutableListOf<CatalogItem>()
        do {
            val page = get(
                "/library/sections/watchlist/all",
                mapOf(
                    "sort" to "watchlistedAt:desc",
                    "includeCollections" to "1",
                    "includeExternalMedia" to "1",
                    "X-Plex-Container-Start" to found.size.toString(),
                    "X-Plex-Container-Size" to PAGE.toString(),
                ),
            )
            found += page.metadata
        } while (page.metadata.isNotEmpty() && found.size < (page.totalSize ?: 0))
        return found.filter { it.type == "movie" || it.type == "show" }.map { it.toEntry() }.distinctBy { it.id }
    }

    suspend fun add(id: String) = act("addToWatchlist", id)

    suspend fun remove(id: String) = act("removeFromWatchlist", id)

    private suspend fun act(action: String, id: String) {
        http.text(request("/actions/$action", mapOf("ratingKey" to id)).put(ByteArray(0).toRequestBody(null)).build())
    }

    /** Fiche d'un titre du catalogue, avec son identifiant TMDb quand Plex le connaît. */
    suspend fun entry(id: String): WatchlistEntry? = get("/library/metadata/$id").metadata.firstOrNull()?.toEntry()

    /**
     * Retrouve dans le catalogue Plex un titre connu par son identifiant TMDb. La recherche se fait par
     * titre, mais seul l'identifiant TMDb décide : jamais un homonyme à la place du bon film.
     */
    suspend fun find(type: String, tmdbId: Int, titles: List<String>, year: Int?): WatchlistEntry? {
        val seen = mutableSetOf<String>()
        for (title in titles.filter { it.isNotBlank() }.distinct()) {
            val hits = get(
                "/library/search",
                mapOf(
                    "query" to title,
                    "limit" to "10",
                    "searchTypes" to if (type == "show") "tv" else "movies",
                    "searchProviders" to "discover",
                    "includeMetadata" to "1",
                ),
            ).searchResults.flatMap { it.results }.mapNotNull { it.metadata }
                .filter { it.type == type && it.ratingKey.isNotBlank() }
                .sortedBy { if (year == null || it.year == null) 1 else abs(it.year - year).coerceAtMost(2) }
                .take(CANDIDATES)
            for (hit in hits) {
                if (!seen.add(hit.ratingKey)) continue
                entry(hit.ratingKey)?.takeIf { it.tmdbId == tmdbId }?.let { return it }
            }
        }
        return null
    }

    private companion object {
        const val PAGE = 100
        const val CANDIDATES = 5
    }
}

@Serializable
private data class CatalogResponse(@SerialName("MediaContainer") val container: CatalogContainer = CatalogContainer())

@Serializable
private data class CatalogContainer(
    val totalSize: Int? = null,
    @SerialName("Metadata") val metadata: List<CatalogItem> = emptyList(),
    @SerialName("SearchResults") val searchResults: List<CatalogSearchGroup> = emptyList(),
)

@Serializable
private data class CatalogSearchGroup(@SerialName("SearchResult") val results: List<CatalogSearchHit> = emptyList())

@Serializable
private data class CatalogSearchHit(@SerialName("Metadata") val metadata: CatalogItem? = null)

@Serializable
private data class CatalogItem(
    val ratingKey: String = "",
    val title: String = "",
    val type: String = "",
    val year: Int? = null,
    val thumb: String? = null,
    @SerialName("Guid") val guids: List<PlexGuid> = emptyList(),
) {
    fun toEntry() = WatchlistEntry(
        id = ratingKey,
        title = title,
        type = type,
        // Le catalogue donne l'affiche TMDb en pleine définition : une vignette n'en a pas besoin.
        poster = thumb?.replace("image.tmdb.org/t/p/original/", "image.tmdb.org/t/p/w500/"),
        year = year,
        tmdbId = guids.firstNotNullOfOrNull { it.id.substringAfter("tmdb://", "").toIntOrNull() },
    )
}
