package io.github.gmalfray.homing.data.freebox

import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.text
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.plainWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Télévision en direct via l'API locale de la Freebox Server. Sur le réseau de la box, les routes
 * tv/channels et tv/epg sont ouvertes sans authentification : pas d'appairage, pas de jeton. On lit la
 * liste des chaînes et le programme en cours d'une sélection de grandes chaînes. Hors réseau Freebox,
 * l'appel échoue en silence et la rangée ne s'affiche pas.
 */
class FreeboxTvClient(
    private val http: OkHttpClient,
    private val host: String = DEFAULT_HOST,
) {
    @Volatile private var apiBase: String? = null
    @Volatile private var cache: Cached? = null

    private data class Cached(val at: Long, val items: List<FbxLiveItem>)

    suspend fun liveNow(): List<FbxLiveItem> {
        cache?.let { if (System.currentTimeMillis() - it.at < TTL_MS) return it.items }
        val items = runCatching { fetch() }.reported("Freebox TV · programme").getOrDefault(emptyList())
        // Sans aucun direct, la liste des flux n'est sans doute pas arrivée : on la redemandera à la prochaine lecture.
        if (items.any { it.streamUrl != null }) cache = Cached(System.currentTimeMillis(), items)
        return items
    }

    private suspend fun fetch(): List<FbxLiveItem> {
        val base = apiBase() ?: return emptyList()
        val channels = get<ChannelsResult>("$base/tv/channels").result ?: return emptyList()
        val epoch = System.currentTimeMillis() / 1000
        val epg = get<EpgResult>("$base/tv/epg/by_time/$epoch").result ?: emptyMap()
        // Visuels 16:9 haute définition du programme en cours, côté Oqee (ceux de la Freebox sont de
        // petites vignettes basse déf). Facultatif : si l'appel échoue, on retombe sur l'image Freebox.
        val oqee = runCatching { oqeePrograms(epoch) }.reported("Freebox TV · images Oqee").getOrDefault(emptyMap())
        // Direct en clair du service Multiposte. TF1, M6, W9, TMC et TFX n'y sont pas.
        val streams = runCatching { get<BouquetResult>("$base/tv/bouquets/freeboxtv/channels").result }
            .reported("Freebox TV · Multiposte").getOrNull().orEmpty().associate { it.uuid to it.streams }
        return CURATED.mapNotNull { (wanted, oqeeId) ->
            val channel = channels.entries.firstOrNull { (_, c) ->
                c.available && c.name.equals(wanted, ignoreCase = true)
            } ?: return@mapNotNull null
            val programs = epg[channel.key]?.values ?: return@mapNotNull null
            val current = programs.firstOrNull { it.date <= epoch && epoch < it.date + it.duration }
                ?: programs.minByOrNull { kotlin.math.abs(it.date - epoch) }
                ?: return@mapNotNull null
            FbxLiveItem(
                channel = channel.value.name,
                logoUrl = img(channel.value.logoUrl),
                title = current.title?.takeIf { it.isNotBlank() } ?: current.subTitle.orEmpty(),
                subtitle = current.subTitle?.takeIf { it != current.title },
                startEpoch = current.date,
                durationSec = current.duration,
                picture = oqee[oqeeId]?.pictures?.main?.replace("%d", "540") ?: img(current.pictureBig ?: current.picture),
                oqeeChannelId = oqeeId,
                streamUrl = pickStream(streams[channel.key].orEmpty()),
                kind = programKind(current.category),
                year = oqee[oqeeId]?.live?.year,
            )
        }
    }

    /** Programme en cours (image 16:9, année), par identifiant de chaîne Oqee (EPG public Oqee). */
    private suspend fun oqeePrograms(epoch: Long): Map<Int, OqeeEntry> {
        val hour = epoch / 3600 * 3600
        val epg = get<OqeeEpg>("https://api.oqee.net/api/v1/epg/all/$hour")
        val out = HashMap<Int, OqeeEntry>()
        epg.result?.entries?.forEach { (cid, progs) ->
            val id = cid.toIntOrNull() ?: return@forEach
            progs.firstOrNull { it.live != null && it.live.start <= epoch && epoch < it.live.end }?.let { out[id] = it }
        }
        return out
    }

    /** Découvre la version d'API de la box (ex. 16.1 → /api/v16) ; null si la box n'est pas joignable. */
    private suspend fun apiBase(): String? {
        apiBase?.let { return it }
        return runCatching {
            val version = get<ApiVersion>("$host/api_version")
            val major = version.apiVersion.substringBefore('.').ifBlank { "8" }
            "$host/api/v$major".also { apiBase = it }
        }.getOrNull() // Pas de Freebox sur le réseau : cas normal, rien à signaler.
    }

    private fun img(path: String?): String? = path?.takeIf { it.isNotBlank() }?.let { "$host$it" }

    private suspend inline fun <reified T> get(url: String): T {
        val body = http.text(Request.Builder().url(url).build())
        return withContext(Dispatchers.Default) { AppJson.decodeFromString<T>(body) }
    }

    companion object {
        private const val DEFAULT_HOST = "http://mafreebox.freebox.fr"
        private const val TTL_MS = 5 * 60 * 1000L

        /**
         * Grandes chaînes affichées dans la rangée « En ce moment à la TV », dans cet ordre, avec leur
         * identifiant Oqee (pour ouvrir le direct via https://oq.ee/channel/{id}/play). Ces identifiants
         * sont stables ; ils ont été relevés en recoupant l'EPG Oqee et l'EPG Freebox.
         */
        private val CURATED = listOf(
            "TF1" to 536, "France 2" to 270, "France 3" to 271, "France 5" to 272,
            "M6" to 537, "Arte" to 273, "W9" to 409, "TMC" to 517, "TFX" to 410,
            "BFM TV" to 429, "CNEWS" to 559, "Gulli" to 557,
        )
    }
}

/** Programme en cours sur une chaîne, prêt à afficher dans la rangée TV du launcher. */
@Serializable
data class FbxLiveItem(
    val channel: String,
    val logoUrl: String?,
    val title: String,
    val subtitle: String?,
    val startEpoch: Long,
    val durationSec: Int,
    val picture: String?,
    val oqeeChannelId: Int = 0,
    /** Direct de la chaîne sur le réseau local ; null si Free ne le diffuse pas en Multiposte. */
    val streamUrl: String? = null,
    /** Film ou série ; null pour tout le reste (journal, jeu, magazine…). */
    val kind: MediaKind? = null,
    val year: Int? = null,
) {
    /** Avancement du programme en cours, entre 0 et 1. */
    val progress: Float
        get() = if (durationSec > 0) {
            ((System.currentTimeMillis() / 1000 - startEpoch).toFloat() / durationSec).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/** La HD d'abord ; Arte n'a pas de « sd » mais un « ld ». */
internal fun pickStream(streams: List<FbxStream>): String? =
    listOf("hd", "auto", "sd", "ld").firstNotNullOfOrNull { quality -> streams.firstOrNull { it.quality == quality }?.rtsp }
        ?.takeIf { it.startsWith("rtsp://") }

/** Film ou série d'après la catégorie de la Freebox (« Film », « Téléfilm », « Série/Feuilleton »…), sinon null. */
internal fun programKind(category: String?): MediaKind? = plainWords(category.orEmpty()).let {
    when {
        it.startsWith("film") || it.startsWith("telefilm") -> MediaKind.MOVIE
        it.startsWith("serie") || it.startsWith("feuilleton") -> MediaKind.TV
        else -> null
    }
}

@Serializable
private data class ApiVersion(
    @SerialName("api_version") val apiVersion: String = "",
)

@Serializable
private data class ChannelsResult(val result: Map<String, FbxChannel>? = null)

@Serializable
private data class FbxChannel(
    val name: String = "",
    val available: Boolean = false,
    @SerialName("has_abo") val hasAbo: Boolean = false,
    @SerialName("logo_url") val logoUrl: String? = null,
)

@Serializable
private data class BouquetResult(val result: List<BouquetChannel>? = null)

@Serializable
private data class BouquetChannel(val uuid: String = "", val streams: List<FbxStream> = emptyList())

@Serializable
internal data class FbxStream(val quality: String = "", val rtsp: String? = null)

@Serializable
private data class EpgResult(val result: Map<String, Map<String, FbxProgram>>? = null)

@Serializable
private data class FbxProgram(
    val title: String? = null,
    @SerialName("sub_title") val subTitle: String? = null,
    val date: Long = 0,
    val duration: Int = 0,
    val picture: String? = null,
    @SerialName("picture_big") val pictureBig: String? = null,
    @SerialName("category_name") val category: String? = null,
)

@Serializable
private data class OqeeEpg(val result: OqeeResult? = null)

@Serializable
private data class OqeeResult(val entries: Map<String, List<OqeeEntry>> = emptyMap())

@Serializable
private data class OqeeEntry(val live: OqeeLive? = null, val pictures: OqeePictures? = null)

@Serializable
private data class OqeeLive(val start: Long = 0, val end: Long = 0, val year: Int? = null)

@Serializable
private data class OqeePictures(val main: String? = null)
