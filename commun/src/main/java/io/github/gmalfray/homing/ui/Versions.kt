package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexStream
import io.github.gmalfray.homing.formatSize
import java.util.Locale

/** « 1080p », « 4K ». */
internal fun PlexMedia.resolutionLabel(): String? = videoResolution?.takeIf { it.isNotBlank() }?.let { if (it.all(Char::isDigit)) "${it}p" else it.uppercase() }

/** Qualité d'image d'un fichier : « 4K HDR ». */
internal fun versionQuality(media: PlexMedia): String {
    val video = media.parts.firstOrNull()?.streams?.firstOrNull { it.streamType == PlexStream.VIDEO }
    val range = when {
        video?.dolbyVision == true -> "Dolby Vision"
        video?.colorTrc in HDR_CURVES -> "HDR"
        else -> null
    }
    return listOfNotNull(media.resolutionLabel(), range).joinToString(" ")
}

/** Première ligne du choix : qualité et taille. */
internal fun versionTitle(media: PlexMedia): String =
    listOf(versionQuality(media), formatSize(media.parts.sumOf { it.size ?: 0 })).filter { it.isNotEmpty() }.joinToString("  ·  ").ifEmpty { "Fichier ${media.id}" }

/** Seconde ligne : langues, canaux et format. */
internal fun versionDetails(media: PlexMedia): String {
    val languages = media.parts.firstOrNull()?.streams.orEmpty().filter { it.streamType == PlexStream.AUDIO }
        .mapNotNull { it.languageTag ?: it.languageCode }
        .map { Locale.forLanguageTag(it).getDisplayLanguage(Locale.FRENCH).replaceFirstChar(Char::uppercase) }
        .filter { it.isNotBlank() }.distinct()
    val codec = when (val name = media.videoCodec?.lowercase()) {
        null, "" -> null
        "h264" -> "H.264"
        else -> name.uppercase()
    }
    val spoken = if (languages.size > MAX_LANGUAGES) languages.take(MAX_LANGUAGES) + "+${languages.size - MAX_LANGUAGES}" else languages
    return listOfNotNull(spoken.joinToString(", ").ifEmpty { null }, channelsLabel(media.audioChannels), codec).joinToString("  ·  ")
}

private val HDR_CURVES = setOf("smpte2084", "arib-std-b67")
private const val MAX_LANGUAGES = 3
