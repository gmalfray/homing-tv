package io.github.gmalfray.homing.data.cast

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Refus d'une télé, avec son numéro et ses mots. */
class DlnaException(val code: Int, message: String) : IOException(message)

/** Commande DLNA : renvoie les réponses de la télé par nom. */
internal suspend fun OkHttpClient.soap(url: HttpUrl, service: String, action: String, args: List<Pair<String, String>> = emptyList()): Map<String, String> = withContext(Dispatchers.IO) {
    val body = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
        append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$service">""")
        args.forEach { (name, value) -> append("<$name>${value.xml()}</$name>") }
        append("</u:$action></s:Body></s:Envelope>")
    }
    val request = Request.Builder().url(url).header("SOAPACTION", "\"$service#$action\"")
        // En octets : OkHttp n'ajoute alors rien au type, que certaines télés comparent lettre à lettre.
        .post(body.toByteArray().toRequestBody("text/xml; charset=\"utf-8\"".toMediaType())).build()
    newCall(request).execute().use { response ->
        val text = response.body?.string().orEmpty()
        val root = runCatching { xmlRoot(text) }.getOrNull()
        if (!response.isSuccessful) {
            val code = root?.all("errorCode")?.firstOrNull()?.textContent?.trim()?.toIntOrNull() ?: response.code
            throw DlnaException(code, "$action : ${root?.all("errorDescription")?.firstOrNull()?.textContent?.trim()?.ifBlank { null } ?: "refus"} ($code)")
        }
        val answer = root?.all("${action}Response")?.firstOrNull() ?: return@use emptyMap()
        answer.childNodes.let { list -> (0 until list.length).map { list.item(it) } }.filterIsInstance<org.w3c.dom.Element>()
            .associate { it.localName to it.textContent.trim() }
    }
}

internal fun String.xml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** « 1:02:03.500 » en millisecondes, ou null quand la télé ne sait pas (« NOT_IMPLEMENTED »). */
internal fun parseClock(text: String?): Long? {
    val parts = text?.trim()?.split(':')?.takeIf { it.size == 3 } ?: return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    val seconds = parts[2].toDoubleOrNull() ?: return null
    return ((hours * 3600 + minutes * 60) * 1000 + (seconds * 1000).toLong()).takeIf { it >= 0 }
}

internal fun clock(ms: Long): String = (ms / 1000).let { "%02d:%02d:%02d".format(java.util.Locale.ROOT, it / 3600, it / 60 % 60, it % 60) }

/**
 * Une vidéo à donner à la télé. [seekable] : la télé peut avancer dedans elle-même. Sinon la vidéo commence déjà à
 * [startMs], et avancer demande de la recharger. [subtitles] : adresse d'un fichier SRT.
 */
data class DlnaVideo(
    val url: String,
    val mime: String,
    val title: String,
    val startMs: Long,
    val durationMs: Long,
    val seekable: Boolean,
    val subtitles: String? = null,
)

/** Fiche de la vidéo au format DLNA. Beaucoup de télés refusent une adresse envoyée sans elle. */
internal fun DlnaVideo.didl(): String = buildString {
    append("""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" """)
    append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:sec="http://www.sec.co.kr/"><item id="0" parentID="-1" restricted="1">""")
    append("<dc:title>${title.xml()}</dc:title><upnp:class>object.item.videoItem</upnp:class>")
    val length = if (seekable && durationMs > 0) """ duration="${clock(durationMs)}.000"""" else ""
    append("""<res protocolInfo="http-get:*:$mime:${dlnaFeatures(seekable)}"$length>${url.xml()}</res>""")
    // Les Samsung lisent les sous-titres annoncés ainsi ; les autres les ignorent.
    subtitles?.let { append("""<sec:CaptionInfoEx sec:type="srt">${it.xml()}</sec:CaptionInfoEx><sec:CaptionInfo sec:type="srt">${it.xml()}</sec:CaptionInfo>""") }
    append("</item></DIDL-Lite>")
}

/** OP : saut possible par octets. CI : contenu transformé ou non. FLAGS : lecture en continu, pause permise. */
internal fun dlnaFeatures(seekable: Boolean) =
    "DLNA.ORG_OP=${if (seekable) "01" else "00"};DLNA.ORG_CI=${if (seekable) "0" else "1"};DLNA.ORG_FLAGS=01700000000000000000000000000000"

enum class DlnaMoment {
    WAITING, PLAYING, PAUSED, FINISHED, STOPPED, FAILED, LOST,

    /** Partie, puis arrêtée sur une erreur : l'envoi a été coupé en route. */
    BROKEN,
}

/** Où en est la télé. [positionMs] est null quand elle ne le dit pas encore. */
data class DlnaReport(val moment: DlnaMoment, val positionMs: Long? = null)

/** Fait lire [video] par [tv], et dit où elle en est. Une instance par vidéo chargée. */
class DlnaPlayer(private val http: OkHttpClient, private val tv: DlnaTv, private val video: DlnaVideo, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    // Une télé traite mal deux commandes à la fois.
    private val order = Mutex()
    private var since = 0L
    private var played = false
    private var stops = 0
    private var misses = 0
    private var seekTo = video.startMs.takeIf { video.seekable && it >= WORTH_SEEKING_MS }
    private var seekTries = 0
    private var firstMs: Long? = null
    private var lastMs = video.startMs

    private suspend fun send(action: String, vararg args: Pair<String, String>) =
        http.soap(tv.transport, TRANSPORT, action, listOf("InstanceID" to "0") + args)

    suspend fun start() = order.withLock {
        // Une vidéo en cours empêche certaines télés d'en prendre une autre. Rien en cours : le refus est normal.
        try { send("Stop") } catch (_: DlnaException) { }
        send("SetAVTransportURI", "CurrentURI" to video.url, "CurrentURIMetaData" to video.didl())
        send("Play", "Speed" to "1")
        since = now()
    }

    suspend fun resume() { order.withLock { send("Play", "Speed" to "1") } }
    suspend fun pause() { order.withLock { send("Pause") } }
    suspend fun stop() { order.withLock { send("Stop") } }

    suspend fun seek(ms: Long) = order.withLock {
        seekTo = null
        send("Seek", "Unit" to "REL_TIME", "Target" to clock(ms))
        lastMs = ms
    }

    /** À appeler chaque seconde environ. */
    suspend fun check(): DlnaReport = order.withLock {
        val transport = try {
            send("GetTransportInfo").also { misses = 0 }
        } catch (_: IOException) {
            // La télé s'est tue : éteinte, ou Wi-Fi coupé un instant.
            return@withLock DlnaReport(if (++misses >= MISSES_MAX) DlnaMoment.LOST else DlnaMoment.WAITING)
        }
        if (transport["CurrentTransportStatus"] == "ERROR_OCCURRED" && !played) return@withLock DlnaReport(DlnaMoment.FAILED)
        val state = transport["CurrentTransportState"]
        if (state != "STOPPED" && state != "NO_MEDIA_PRESENT") stops = 0
        when (state) {
            "PLAYING" -> playing()
            "PAUSED_PLAYBACK" -> DlnaReport(DlnaMoment.PAUSED, position())
            "STOPPED", "NO_MEDIA_PRESENT" -> stopped(transport["CurrentTransportStatus"] == "ERROR_OCCURRED")
            else -> waiting()
        }
    }

    private suspend fun playing(): DlnaReport {
        seekTo?.let { target ->
            // La télé refuse souvent d'avancer dans la première seconde : on insiste un peu.
            try {
                send("Seek", "Unit" to "REL_TIME", "Target" to clock(target))
                seekTo = null
            } catch (_: IOException) {
                if (++seekTries >= SEEK_TRIES) seekTo = null
            }
            return DlnaReport(DlnaMoment.WAITING)
        }
        val at = position() ?: return DlnaReport(DlnaMoment.PLAYING)
        val first = firstMs ?: at.also { firstMs = it }
        if (at > first) played = true
        return if (played) DlnaReport(DlnaMoment.PLAYING, at) else waiting()
    }

    private suspend fun position(): Long? {
        val told = try { parseClock(send("GetPositionInfo")["RelTime"]) } catch (_: IOException) { null } ?: return null
        return (if (video.seekable) told else video.startMs + told).also { lastMs = it }
    }

    private fun waiting() = DlnaReport(if (!played && now() - since > START_MS) DlnaMoment.FAILED else DlnaMoment.WAITING)

    private fun stopped(error: Boolean): DlnaReport {
        // Certaines télés passent par l'arrêt avant de démarrer, ou pendant un saut.
        if (++stops < STOPS) return waiting()
        if (!played) return DlnaReport(if (now() - since > REFUSED_MS) DlnaMoment.FAILED else DlnaMoment.WAITING)
        val over = video.durationMs > 0 && lastMs >= video.durationMs - END_MS
        return DlnaReport(if (over) DlnaMoment.FINISHED else if (error) DlnaMoment.BROKEN else DlnaMoment.STOPPED)
    }

    private companion object {
        const val WORTH_SEEKING_MS = 3_000L
        const val SEEK_TRIES = 8
        const val MISSES_MAX = 12
        const val STOPS = 3
        const val END_MS = 15_000L

        /** Temps laissé à la télé pour démarrer : elle peut demander l'accord de la personne la première fois. */
        const val START_MS = 45_000L
        const val REFUSED_MS = 12_000L
    }
}
