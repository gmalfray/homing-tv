package io.github.gmalfray.homing.data.playback

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.abortableText
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker
import io.github.gmalfray.homing.data.text
import kotlin.math.abs
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Génériques d'épisodes relevés par les spectateurs sur TheIntroDB (theintrodb.org), quand Plex ne les a pas repérés.
 * Les lire ne demande ni compte ni clé ; en envoyer, la clé personnelle du spectateur. Ses conditions : usage gratuit,
 * demandé par l'appareil lui-même, réponse gardée le temps de la lecture.
 */
class IntroDb(private val http: OkHttpClient, private val baseUrl: String = "https://api.theintrodb.org/v4") {
    companion object {
        /** Page où chacun crée son compte et sa clé. */
        const val KEY_URL = "https://theintrodb.org/docs"
    }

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

    /** Vrai si la base peut reconnaître [episode], de la série [show] : sans cela, rien à lui demander ni à lui envoyer. */
    fun knows(episode: PlexItem, show: PlexItem) =
        episode.parentIndex != null && episode.index != null && (show.guidId("tvdb") ?: show.guidId("tmdb")) != null

    /** Publie le générique [intro] de [episode] sur le compte de la clé [key]. */
    suspend fun submit(key: String, episode: PlexItem, show: PlexItem, intro: PlexMarker, durationMs: Long) {
        val tvdb = show.guidId("tvdb")
        val tmdb = show.guidId("tmdb")
        val pinned = episode.guidId("tvdb")?.takeIf { tvdb != null }
        // Le numéro TheTVDB désigne l'épisode sans ambiguïté. Sans lui, saison et numéro viennent de TMDb, l'ordre habituel de Plex.
        val byTmdb = tmdb != null && pinned == null
        post(
            "submit", key,
            Submission(
                tvdb = tvdb?.takeUnless { byTmdb }?.toLong(),
                tmdb = tmdb?.takeIf { byTmdb }?.toLong(),
                tvdbEpisode = pinned?.toLong(),
                season = episode.parentIndex ?: return,
                episode = episode.index ?: return,
                start = intro.start,
                end = intro.end,
                fileMs = durationMs,
            ),
        )
    }

    /** Vérifie la clé [key] : la demande d'essai de TheIntroDB, qui n'enregistre rien. Lève une [HttpException] 401 si elle est refusée. */
    suspend fun checkKey(key: String) {
        try {
            post("map", key, Submission(tvdb = 121_361, season = 1, episode = 1, start = 0, end = 90_000))
        } catch (e: HttpException) {
            // Tout autre refus porte sur l'épisode d'essai : la clé, elle, a été acceptée.
            if (e.code !in listOf(400, 404, 409, 422)) throw e
        }
    }

    private suspend fun post(path: String, key: String, body: Submission) {
        val json = AppJson.encodeToString(body).toRequestBody("application/json".toMediaType())
        // Un en-tête n'accepte pas n'importe quel caractère : une clé mal collée est refusée, sans plantage.
        val request = runCatching { Request.Builder().url("$baseUrl/$path").header("Authorization", "Bearer ${key.trim()}").post(json).build() }
            .getOrElse { throw HttpException(401, "Clé illisible") }
        http.text(request)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private class Submission(
        @SerialName("tvdb_id") val tvdb: Long? = null,
        @SerialName("tmdb_id") val tmdb: Long? = null,
        @SerialName("tvdb_episode_id") val tvdbEpisode: Long? = null,
        val season: Int,
        val episode: Int,
        @SerialName("start_ms") val start: Long,
        @SerialName("end_ms") val end: Long,
        @SerialName("video_duration_ms") val fileMs: Long? = null,
        // Écrits même si ce sont les valeurs par défaut : la base les exige.
        @EncodeDefault val type: String = "tv",
        @EncodeDefault val segment: String = "intro",
    )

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

/** Durées de générique de début que TheIntroDB accepte. */
val INTRO_LENGTH_MS = 5_000L..200_000L

/** Durées de fichier que TheIntroDB accepte. */
val INTRO_FILE_MS = 300_000L..21_600_000L

/** Début d'épisode où une pause propose de marquer le générique. */
const val INTRO_OFFER_MS = 300_000L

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
