package io.github.gmalfray.homing.data.playback

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.abortableText
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Génériques d'épisodes relevés par les spectateurs sur TheIntroDB (theintrodb.org), quand Plex ne les a pas repérés.
 * Sans compte ni clé. Ses conditions : usage gratuit, demandé par l'appareil lui-même, réponse gardée le temps de la lecture.
 */
class IntroDb(private val http: OkHttpClient, private val baseUrl: String = "https://api.theintrodb.org/v4") {

    /** Génériques de [episode], de la série [show], pour un fichier de [durationMs]. Vide s'il est inconnu ou d'un autre montage. */
    suspend fun markers(episode: PlexItem, show: PlexItem, durationMs: Long): List<PlexMarker> {
        val season = episode.parentIndex ?: return emptyList()
        val number = episode.index ?: return emptyList()
        if (durationMs <= 0) return emptyList()
        val url = "$baseUrl/media".toHttpUrl().newBuilder()
        val tvdb = show.guidId("tvdb")
        val tmdb = show.guidId("tmdb")
        when {
            tvdb != null -> {
                url.addQueryParameter("tvdb_id", tvdb)
                // Vise l'épisode lui-même : le numéro peut venir d'un autre ordre de diffusion.
                episode.guidId("tvdb")?.let { url.addQueryParameter("tvdb_episode_id", it) }
            }
            tmdb != null -> url.addQueryParameter("tmdb_id", tmdb)
            else -> return emptyList()
        }
        url.addQueryParameter("season", "$season").addQueryParameter("episode", "$number").addQueryParameter("duration_ms", "$durationMs")
        val body = try {
            http.abortableText(Request.Builder().url(url.build()).build())
        } catch (e: HttpException) {
            if (e.code == 404) return emptyList() else throw e
        }
        return AppJson.decodeFromString<Media>(body).markers(durationMs)
    }

    @Serializable
    private class Media(
        /** Durée des fichiers sur lesquels ces relevés ont été faits, quand la base la connaît. */
        @SerialName("group_duration_ms") val fileMs: Long? = null,
        val intro: List<Segment> = emptyList(),
        val credits: List<Segment> = emptyList(),
    ) {
        fun markers(durationMs: Long): List<PlexMarker> {
            // Un autre montage : ses repères tomberaient à côté.
            if (fileMs != null && fileMs > 0 && abs(fileMs - durationMs) > SAME_CUT_MS) return emptyList()
            // Cette durée manque souvent. Un générique de fin placé après la fin du fichier trahit aussi un autre montage.
            if (credits.any { (it.start ?: 0) >= durationMs }) return emptyList()
            return intro.map { it.marker("intro", durationMs) }.filter { it.end < durationMs / 2 } +
                credits.map { it.marker("credits", durationMs) }.filter { it.start > durationMs / 2 }
        }
    }

    /** Sans début, dès l'ouverture ; sans fin, jusqu'au bout. */
    @Serializable
    private class Segment(@SerialName("start_ms") val start: Long? = null, @SerialName("end_ms") val end: Long? = null) {
        fun marker(type: String, durationMs: Long) = PlexMarker(type, start ?: 0, end ?: durationMs)
    }
}

/** Vrai si Plex ou le fichier donnent déjà les deux génériques. */
fun PlexItem.knowsCredits(durationMs: Long) = introMarker != null && finalCreditsStart(durationMs) != null

/** Complète les génériques que ni Plex ni le fichier ne donnent. */
fun PlexItem.withMarkers(found: List<PlexMarker>, durationMs: Long): PlexItem {
    val missing = found.filter { it.end > it.start && if (it.type == "intro") introMarker == null else !hasCredits(durationMs) }
    return if (missing.isEmpty()) this else copy(markers = markers + missing)
}

private fun PlexItem.guidId(source: String): String? =
    guids.firstNotNullOfOrNull { it.id.substringAfter("$source://", "").substringBefore('?').takeIf { id -> id.toLongOrNull() != null } }

private const val SAME_CUT_MS = 15_000L
