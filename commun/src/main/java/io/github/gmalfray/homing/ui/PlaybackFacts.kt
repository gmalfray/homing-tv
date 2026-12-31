package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.formatSize
import java.util.Locale

/** Ce que le lecteur reçoit et décode, à un instant donné. */
internal class PlayingFormat(
    val width: Int = 0,
    val height: Int = 0,
    val videoMime: String? = null,
    val audioMime: String? = null,
    val audioChannels: Int = 0,
    val audioLanguage: String? = null,
    val aheadMs: Long = 0,
    val lostFrames: Int = 0,
    /** Canaux après décodage, quand une option du son est active. 0 sinon. */
    val decodedChannels: Int = 0,
)

internal data class PlaybackFact(val label: String, val value: String)

/** Infos de lecture de [item]. [converted] : Plex envoie une version convertie, pas le fichier. */
internal fun playbackFacts(item: PlexItem, converted: Boolean, playing: PlayingFormat): List<PlaybackFact> {
    val file = item.media.firstOrNull()
    val quality = file?.let(::versionQuality)?.takeIf { it.isNotBlank() }
    val received = if (playing.width > 0 && playing.height > 0) "${playing.width} × ${playing.height}" else null
    val rate = item.frameRate?.let { String.format(Locale.FRANCE, "%.3f", it).trimEnd('0').trimEnd(',') + " images/s" }
    val language = playing.audioLanguage?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.FRENCH).replaceFirstChar(Char::uppercase) }
    fun line(vararg parts: String?) = parts.filterNot { it.isNullOrBlank() }.joinToString("  ·  ")
    return listOf(
        PlaybackFact("Lecture", if (converted) "Convertie par Plex" else "Directe, sans conversion"),
        PlaybackFact("Image", if (converted) line(received, videoName(playing.videoMime)) else line(quality ?: received, videoName(playing.videoMime), rate)),
        PlaybackFact("Son", line(language, audioName(playing.audioMime), channelsLabel(playing.audioChannels),
            channelsLabel(playing.decodedChannels)?.takeIf { playing.decodedChannels < playing.audioChannels }?.let { "rendu en $it" })),
        PlaybackFact("Fichier", line(if (converted) quality else null, formatSize(file?.parts.orEmpty().sumOf { it.size ?: 0 }), file?.bitrate?.takeIf { it > 0 }?.let { String.format(Locale.FRANCE, "%.1f Mb/s", it / 1000f) })),
        PlaybackFact("Préchargé", "${playing.aheadMs.coerceAtLeast(0) / 1000} s"),
        PlaybackFact("Images perdues", "${playing.lostFrames}"),
    ).filter { it.value.isNotEmpty() }
}

/** « stéréo », « 5.1 ». */
internal fun channelsLabel(channels: Int?): String? = when (channels) {
    null, 0, -1 -> null
    1 -> "mono"
    2 -> "stéréo"
    else -> "${channels - 1}.1"
}

private fun videoName(mime: String?): String? = when (mime) {
    null -> null
    "video/avc" -> "H.264"
    "video/hevc" -> "HEVC"
    "video/av01" -> "AV1"
    "video/dolby-vision" -> "Dolby Vision"
    "video/mp4v-es" -> "MPEG-4"
    else -> mime.substringAfter('/').uppercase()
}

private fun audioName(mime: String?): String? = when (mime) {
    null -> null
    "audio/ac3" -> "Dolby Digital"
    "audio/eac3" -> "Dolby Digital Plus"
    "audio/eac3-joc" -> "Dolby Atmos"
    "audio/true-hd" -> "Dolby TrueHD"
    "audio/mp4a-latm" -> "AAC"
    "audio/mpeg" -> "MP3"
    "audio/vnd.dts" -> "DTS"
    "audio/vnd.dts.hd", "audio/vnd.dts.hd;profile=lbr" -> "DTS-HD"
    else -> mime.substringAfter('/').uppercase()
}

/** Les infos de lecture, dans un coin de la vidéo. */
@Composable
internal fun PlaybackFacts(facts: List<PlaybackFact>, modifier: Modifier = Modifier) {
    if (facts.isEmpty()) return
    val phone = LocalIsPhone.current
    val style = if (phone) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    BoxWithConstraints(modifier) {
        Column(
            // Sur téléphone, entre la barre du haut et les boutons du milieu : serré, pour n'en couvrir aucun. Debout, la
            // place ne manque pas en hauteur, et la barre du haut est juste au-dessus.
            Modifier.statusBarsPadding().padding(top = if (!phone) 28.dp else if (maxWidth < 600.dp) 80.dp else 72.dp, end = LocalScreenPadding.current, start = LocalScreenPadding.current)
                .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(14.dp)).padding(horizontal = if (phone) 12.dp else 18.dp, vertical = if (phone) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (phone) 1.dp else 6.dp),
        ) {
            facts.forEach { fact ->
                Row(horizontalArrangement = Arrangement.spacedBy(if (phone) 6.dp else 14.dp)) {
                    Text(fact.label, Modifier.width(if (phone) 92.dp else 118.dp), style = style, color = Palette.Muted, maxLines = 1)
                    Text(fact.value, Modifier.widthIn(max = 320.dp), style = style, color = Palette.Text)
                }
            }
        }
    }
}
