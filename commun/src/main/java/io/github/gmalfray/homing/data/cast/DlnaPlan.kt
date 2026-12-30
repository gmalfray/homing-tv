package io.github.gmalfray.homing.data.cast

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexStream

/** Sons qu'une télé lit. Pas le DTS ni le TrueHD : beaucoup, dont les Samsung, montrent alors l'image sans le son. */
private val TV_SOUNDS = setOf("aac", "ac3", "eac3", "mp3", "mp2")

/** Images que Plex sait recopier dans un autre emballage. */
private val WRAPPABLE = setOf("h264", "hevc")

/**
 * Essais à faire dans l'ordre pour une télé DLNA. Elle lit presque tous les fichiers tels quels, MKV compris, mais choisit
 * elle-même la piste audio : une autre langue, ou un son qu'elle ignore, demande à Plex de recopier la vidéo.
 */
fun dlnaPlan(item: PlexItem, settings: AppSettings, choice: TrackChoice, tv: DlnaTv): CastPlan {
    val media = item.media.firstOrNull() ?: return CastPlan(emptyList(), false)
    val (audio, heard, text) = item.wantedTracks(settings, choice)
    val audios = media.parts.firstOrNull()?.streams.orEmpty().filter { it.streamType == PlexStream.AUDIO }
    val soundRead = (heard?.codec ?: media.audioCodec)?.lowercase().let { it == null || it in TV_SOUNDS }
    // La télé prend la piste que le fichier désigne, ou la première : on ne lui laisse le choix que si c'est la même.
    val rightTrack = audio == null || audios.size < 2 || (audio == 0 && audios.drop(1).none { it.default })
    val flow = if (tv.formats.isEmpty() || tv.formats.any { it in MKV_TYPES }) "mkv" else "mpegts"

    val withText = text?.codec?.lowercase() in WRITTEN_TEXT
    val file = CastStep(CastWay.FILE, withText)
    val steps = buildList {
        if (soundRead && rightTrack) add(file)
        if (media.videoCodec?.lowercase() in WRAPPABLE) {
            add(CastStep(CastWay.COPY, withText, flow = flow))
            add(CastStep(CastWay.COPY, withText, stereo = true, flow = flow))
        }
        // Dans une autre langue plutôt que pas du tout : la télécommande de la télé sait en changer.
        if (soundRead && !rightTrack) add(file)
    }
    return CastPlan(steps, wantsText = text != null)
}

private val MKV_TYPES = listOf("video/x-mkv", "video/x-matroska", "video/matroska", "video/mkv")

/** Type à annoncer pour un emballage, avec le mot que la télé emploie elle-même : les Samsung ne connaissent que « x-mkv ». */
internal fun DlnaTv.mimeOf(container: String?): String {
    val names = when (container?.lowercase()) {
        "mkv" -> listOf("video/x-matroska") + MKV_TYPES
        "mp4", "m4v" -> listOf("video/mp4")
        "mov" -> listOf("video/quicktime", "video/mp4")
        "avi" -> listOf("video/x-msvideo", "video/avi", "video/x-avi", "video/x-divx")
        "mpegts", "ts", "m2ts" -> listOf("video/vnd.dlna.mpeg-tts", "video/mp2t", "video/mpeg")
        "webm" -> listOf("video/webm")
        "asf", "wmv" -> listOf("video/x-ms-wmv", "video/x-ms-asf")
        else -> listOf("video/mpeg")
    }
    return names.firstOrNull { it in formats } ?: names.first()
}
