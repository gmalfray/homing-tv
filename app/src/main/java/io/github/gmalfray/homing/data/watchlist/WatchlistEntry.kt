package io.github.gmalfray.homing.data.watchlist

import io.github.gmalfray.homing.data.tmdb.MediaKind
import kotlinx.serialization.Serializable

/** Un film ou une série de la watchlist Plex. [id] est l'identifiant du titre dans le catalogue Plex. */
@Serializable
data class WatchlistEntry(
    val id: String,
    val title: String,
    val type: String,
    val poster: String? = null,
    val year: Int? = null,
    /** Null tant qu'il n'a pas été demandé à Plex, 0 si Plex ne le connaît pas. */
    val tmdbId: Int? = null,
) {
    val kind: MediaKind get() = if (type == "show") MediaKind.TV else MediaKind.MOVIE
}

/** Le titre d'une fiche ouverte dans Homing, tel qu'on peut le reconnaître dans la watchlist. */
data class WatchlistTitle(
    val type: String,
    val titles: List<String>,
    val year: Int? = null,
    val plexId: String? = null,
    val tmdbId: Int? = null,
) {
    fun matches(entry: WatchlistEntry): Boolean =
        entry.id == plexId || (tmdbId != null && tmdbId > 0 && entry.tmdbId == tmdbId && entry.type == type)

    companion object {
        /** Identifiant de catalogue contenu dans un guid `plex://movie/…`, ou null pour les anciens agents. */
        fun plexIdOf(guid: String?): String? =
            guid?.takeIf { it.startsWith("plex://") }?.substringBefore('?')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }
}
