package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.longDate
import java.time.LocalDate
import kotlinx.serialization.Serializable

/**
 * Une série suivie. `known` liste les épisodes déjà connus (ligne de base + épisodes récupérés),
 * pour ne télécharger que ce qui apparaît ensuite. Tant que `baselinePending` est vrai, le premier
 * contrôle se contente d'établir cette ligne de base sans rien télécharger.
 *
 * Un film suivi (clé « movie: ») passe par la même liste : `known` vaut alors [SENT] une fois envoyé à Deluge.
 */
@Serializable
data class TrackedShow(
    val key: String,
    val title: String,
    val tmdbId: Int? = null,
    val plexRatingKey: String? = null,
    val tmdbPoster: String? = null,
    val plexThumb: String? = null,
    val addedAt: Long = 0L,
    val baselinePending: Boolean = true,
    val known: Set<String> = emptySet(),
    val lastCheck: Long = 0L,
    val lastMessage: String = "",
    /** Service de suivi qui connaît déjà ce titre : s'il n'y est plus, c'est qu'il en a été retiré. */
    val service: String? = null,
) {
    val isMovie get() = isMovieKey(key)

    companion object {
        /**
         * Dans `known`, série suivie avant sa sortie : tout est à prendre, saisons entières comprises. Au format d'un
         * épisode, le seul que le service accepte.
         */
        const val UNRELEASED = "S00E00"

        /** Dans `known`, film déjà envoyé à Deluge. */
        const val SENT = "S00E01"

        private const val MOVIE = "movie:"

        fun isMovieKey(key: String) = key.startsWith(MOVIE)

        /** Identifiant TMDb porté par la clé, film ou série. */
        fun tmdbIdOf(key: String): Int? = key.takeIf { isMovieKey(it) || it.startsWith("tmdb:") }?.substringAfter(':')?.toIntOrNull()

        /** Le suivi d'un titre des Nouveautés : film, série à venir ou série déjà diffusée. */
        fun of(item: TmdbItem, plexRatingKey: String? = null, today: LocalDate = LocalDate.now()): TrackedShow {
            val movie = item.kind == MediaKind.MOVIE
            val unreleased = item.firstRelease?.isAfter(today) ?: true
            return TrackedShow(
                key = keyFor(item),
                title = item.displayTitle,
                tmdbId = item.id,
                tmdbPoster = item.posterPath,
                plexRatingKey = plexRatingKey,
                addedAt = System.currentTimeMillis(),
                baselinePending = !movie && !unreleased,
                known = if (!movie && unreleased) setOf(UNRELEASED) else emptySet(),
                lastMessage = if (unreleased) releaseMessage(item.firstRelease) else "",
            )
        }

        fun keyFor(item: TmdbItem): String =
            keyFor(item.kind, item.id)

        /** Clé d'un titre dont on connaît l'identifiant TMDb. */
        fun keyFor(kind: MediaKind, tmdbId: Int): String = if (kind == MediaKind.MOVIE) "$MOVIE$tmdbId" else keyFor(tmdbId, "")

        internal fun releaseMessage(date: LocalDate?): String =
            if (date == null) "Date de sortie pas encore annoncée" else "Sortie le ${longDate(date)}"

        /** Identifiant stable : l'id TMDb si on l'a, sinon le titre, pour éviter les doublons. */
        fun keyFor(tmdbId: Int?, title: String): String =
            if (tmdbId != null) "tmdb:$tmdbId" else "title:${title.trim().lowercase()}"
    }
}
