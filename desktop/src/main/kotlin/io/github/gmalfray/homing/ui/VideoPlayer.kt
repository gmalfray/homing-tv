package io.github.gmalfray.homing.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.gmalfray.homing.Folders
import io.github.gmalfray.homing.data.playback.MediaTrack
import io.github.gmalfray.homing.data.playback.SubtitleBackground
import io.github.gmalfray.homing.data.playback.SubtitleFont
import io.github.gmalfray.homing.data.playback.SubtitleLook
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.openani.mediamp.mpv.MPVHandle
import org.openani.mediamp.mpv.MpvMediampPlayer
import org.openani.mediamp.mpv.MpvMediampPlayerFactory

/** Une piste vue par mpv : [id] sert à la choisir. */
internal class VideoTrack(val id: Int, val type: String, val track: MediaTrack, val codec: String?, val channels: Int)

/** Le moteur est rangé une fois pour toutes : sinon, chaque lancement en laisse une copie dans le dossier temporaire. */
private val engine by lazy {
    MpvMediampPlayer.prepareLibraries(Folders.cache.resolve("lecteur").apply { mkdirs() }.path, extractRuntimeLibrary = true)
}

/** Le lecteur mpv et les réglages que MediaMP ne propose pas : pistes, sous-titres, volume. À fermer avec [close]. */
internal class VideoPlayer : AutoCloseable {
    init { engine }
    val player: MpvMediampPlayer = MpvMediampPlayerFactory().create(Any(), Dispatchers.Default)
    private val mpv = player.impl as MPVHandle

    /** Avant d'ouvrir un fichier : langue voulue, et aucun sous-titre tant que le choix n'est pas fait. */
    fun prepare(audioLanguages: List<String>) {
        mpv.setPropertyString("alang", audioLanguages.joinToString(","))
        mpv.setPropertyString("sid", "no")
    }

    fun tracks(): List<VideoTrack> = mpv.getPropertyString("track-list")?.let(::readTracks).orEmpty()

    fun pickAudio(id: Int) { mpv.setPropertyString("aid", "$id") }

    fun pickText(id: Int?) { mpv.setPropertyString("sid", id?.toString() ?: "no") }

    fun subtitleDelay(ms: Long) { mpv.setPropertyDouble("sub-delay", ms / 1000.0) }

    /** Hauteur des sous-titres, en pourcentage de l'image : 100 en bas. */
    fun subtitleHeight(percent: Int) { mpv.setPropertyInt("sub-pos", percent) }

    fun show(look: SubtitleLook) {
        fun color(c: Color) = "#%08X".format(c.toArgb())
        mpv.setPropertyDouble("sub-scale", look.size.scale.toDouble())
        mpv.setPropertyString("sub-color", color(Color(look.color.argb)))
        if (look.font == SubtitleFont.SERIF) mpv.setPropertyString("sub-font", "serif") else mpv.setPropertyString("sub-font", "sans-serif")
        val veil = when (look.background) {
            SubtitleBackground.OUTLINE -> null
            SubtitleBackground.VEIL -> Color.Black.copy(alpha = 0.55f)
            SubtitleBackground.BLACK -> Color.Black
        }
        mpv.setPropertyString("sub-border-style", if (veil == null) "outline-and-shadow" else "background-box")
        if (veil != null) mpv.setPropertyString("sub-back-color", color(veil))
    }

    /** Volume de 0 à 100, celui de Homing et non de l'ordinateur. */
    var volume: Int
        get() = mpv.getPropertyDoubleOrNull("volume")?.toInt() ?: 100
        set(value) { mpv.setPropertyDouble("volume", value.coerceIn(0, 100).toDouble()) }

    fun playing(tracks: List<VideoTrack>): PlayingFormat {
        val audio = tracks.firstOrNull { it.type == "audio" && it.track.selected }
        return PlayingFormat(
            width = mpv.getPropertyLongOrNull("width")?.toInt() ?: 0,
            height = mpv.getPropertyLongOrNull("height")?.toInt() ?: 0,
            videoMime = tracks.firstOrNull { it.type == "video" && it.track.selected }?.codec?.let(::mime),
            audioMime = audio?.codec?.let(::mime),
            audioChannels = audio?.channels ?: 0,
            audioLanguage = audio?.track?.language,
            aheadMs = ((mpv.getPropertyDoubleOrNull("demuxer-cache-duration") ?: 0.0) * 1000).toLong(),
            lostFrames = mpv.getPropertyLongOrNull("frame-drop-count")?.toInt() ?: 0,
        )
    }

    /** Part de la vidéo déjà téléchargée après la position lue. */
    fun aheadMs(): Long = ((mpv.getPropertyDoubleOrNull("demuxer-cache-duration") ?: 0.0) * 1000).toLong()

    override fun close() = player.close()
}

/** Les pistes d'un fichier, écrites en JSON par mpv. */
internal fun readTracks(json: String): List<VideoTrack> = runCatching { Json.parseToJsonElement(json).jsonArray }.getOrNull().orEmpty().mapNotNull { element ->
    val t = element.jsonObject
    VideoTrack(
        id = t.text("id")?.toIntOrNull() ?: return@mapNotNull null,
        type = t.text("type") ?: return@mapNotNull null,
        track = MediaTrack(t.text("lang"), t.text("title"), forced = t.text("forced") == "true", selected = t.text("selected") == "true"),
        codec = t.text("codec"),
        channels = t.text("demux-channel-count")?.toIntOrNull() ?: 0,
    )
}

private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

/** Nom de mpv vers celui que les infos de lecture savent écrire. */
private fun mime(codec: String): String = when (codec) {
    "h264" -> "video/avc"
    "hevc" -> "video/hevc"
    "av1" -> "video/av01"
    "mpeg4" -> "video/mp4v-es"
    "ac3" -> "audio/ac3"
    "eac3" -> "audio/eac3"
    "truehd" -> "audio/true-hd"
    "aac" -> "audio/mp4a-latm"
    "mp3" -> "audio/mpeg"
    "dts" -> "audio/vnd.dts"
    else -> "x/$codec"
}
