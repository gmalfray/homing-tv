package io.github.gmalfray.homing.data.cast

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.pickAudio
import io.github.gmalfray.homing.data.playback.pickText
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexStream

/** Façon d'amener une vidéo à une télé. L'image n'est jamais convertie : trop lourd pour le serveur. */
enum class CastWay {
    /** Le fichier tel quel. */
    FILE,

    /** L'image du fichier, sans perte, dans un emballage que l'appareil sait lire. Seul le son est converti. */
    COPY,
}

/**
 * Un essai. [withText] : les sous-titres accompagnent la vidéo, à part de l'image. [dash] : image et son séparés, en
 * MP4 ; sinon ensemble, en MPEG-TS. [stereo] : son ramené à deux canaux, que tout appareil sait lire. [flow] : un seul
 * long flux, pour une télé DLNA, dans l'emballage nommé (« mkv » ou « mpegts »).
 */
data class CastStep(
    val way: CastWay, val withText: Boolean = false, val dash: Boolean = false, val stereo: Boolean = false, val flow: String? = null,
)

/** Les essais à faire dans l'ordre. [wantsText] : des sous-titres sont voulus, que les essais les portent ou non. */
data class CastPlan(val steps: List<CastStep>, val wantsText: Boolean)

private val MP4_NAMES = setOf("mp4", "m4v")

/** Sous-titres en texte. Ceux en images (Blu-ray, DVD) ne s'affichent qu'incrustés, donc en convertissant la vidéo. */
internal val WRITTEN_TEXT = setOf("srt", "subrip", "ass", "ssa", "mov_text", "webvtt", "vtt")

/**
 * Essais à faire dans l'ordre pour diffuser [item] : le suivant sert quand Plex refuse, ou quand l'appareil n'arrive
 * pas à lire. Un appareil Cast ne lit pas les MKV et ne dit pas d'avance s'il lit le HEVC : on essaie. Aucun essai :
 * l'image est dans un format qu'aucun appareil Cast ne lit.
 */
fun castPlan(item: PlexItem, settings: AppSettings, choice: TrackChoice): CastPlan {
    val media = item.media.firstOrNull()
    val (audio, _, text) = item.wantedTracks(settings, choice)
    val codec = media?.videoCodec?.lowercase()
    val large = media?.videoResolution?.lowercase() in setOf("4k", "2160", "1440")

    val steps = buildList {
        when (codec) {
            "h264" -> {
                if (text?.codec?.lowercase() in WRITTEN_TEXT) add(CastStep(CastWay.COPY, withText = true))
                // L'appareil lit la première piste audio du fichier, sans pouvoir en changer.
                if (media.container?.lowercase() in MP4_NAMES && !large && media.audioCodec?.lowercase() == "aac" && (audio ?: 0) == 0) add(CastStep(CastWay.FILE))
                add(CastStep(CastWay.COPY))
                add(CastStep(CastWay.COPY, dash = true, stereo = true))
            }
            // Le HEVC ne passe qu'en MP4 chez Cast, d'où le DASH. Plex n'y joint pas les sous-titres.
            "hevc" -> {
                add(CastStep(CastWay.COPY, dash = true))
                add(CastStep(CastWay.COPY, dash = true, stereo = true))
            }
        }
    }
    return CastPlan(steps, wantsText = text != null)
}

/** Pistes voulues : rang de la piste audio (null : celle du fichier), piste entendue, sous-titres. */
internal data class WantedTracks(val audioIndex: Int?, val heard: PlexStream?, val text: PlexStream?)

internal fun PlexItem.wantedTracks(settings: AppSettings, choice: TrackChoice): WantedTracks {
    val streams = media.firstOrNull()?.parts?.firstOrNull()?.streams.orEmpty()
    val audios = streams.filter { it.streamType == PlexStream.AUDIO }
    val texts = streams.filter { it.streamType == PlexStream.TEXT }
    val audio = pickAudio(audios.map { it.toTrack() }, settings.frenchAudio, choice)
    val heard = audio?.let(audios::get) ?: audios.firstOrNull { it.selected } ?: audios.firstOrNull()
    val text = pickText(texts.map { it.toTrack() }, heard?.toTrack(), settings.subtitleMode, choice)?.let(texts::get)
    return WantedTracks(audio, heard, text)
}
