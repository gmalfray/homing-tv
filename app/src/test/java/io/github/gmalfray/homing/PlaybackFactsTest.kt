package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexPart
import io.github.gmalfray.homing.data.plex.PlexStream
import io.github.gmalfray.homing.ui.PlayingFormat
import io.github.gmalfray.homing.ui.playbackFacts
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackFactsTest {
    private val film = PlexItem(ratingKey = "7", type = "movie", media = listOf(PlexMedia(videoResolution = "4k", bitrate = 18_400, parts = listOf(
        PlexPart(size = 26_091_258_265, streams = listOf(PlexStream(streamType = 1, colorTrc = "smpte2084", frameRate = 23.976))),
    ))))

    private fun facts(converted: Boolean, playing: PlayingFormat) = playbackFacts(film, converted, playing).associate { it.label to it.value }

    @Test fun `fichier lu tel quel`() {
        val shown = facts(false, PlayingFormat(3840, 1600, "video/hevc", "audio/eac3-joc", 6, "fr", 48_300, 2))
        assertEquals("Directe, sans conversion", shown["Lecture"])
        assertEquals("4K HDR  ·  HEVC  ·  23,976 images/s", shown["Image"])
        assertEquals("Français  ·  Dolby Atmos  ·  5.1", shown["Son"])
        assertEquals("24,3 Go  ·  18,4 Mb/s", shown["Fichier"])
        assertEquals("48 s", shown["Préchargé"])
        assertEquals("2", shown["Images perdues"])
    }

    @Test fun `conversion, l'image reçue n'est plus celle du fichier`() {
        val shown = facts(true, PlayingFormat(1920, 800, "video/avc", "audio/mp4a-latm", 2, "und"))
        assertEquals("Convertie par Plex", shown["Lecture"])
        assertEquals("1920 × 800  ·  H.264", shown["Image"])
        assertEquals("AAC  ·  stéréo", shown["Son"])
        assertEquals("4K HDR  ·  24,3 Go  ·  18,4 Mb/s", shown["Fichier"])
    }

    @Test fun `rien d'inventé avant la première image`() {
        val shown = playbackFacts(PlexItem(ratingKey = "1"), false, PlayingFormat()).map { it.label }
        assertEquals(listOf("Lecture", "Préchargé", "Images perdues"), shown)
    }

    @Test fun `un son 5_1 rendu en stéréo par une option du son est signalé`() {
        val shown = facts(false, PlayingFormat(audioMime = "audio/eac3", audioChannels = 6, audioLanguage = "fr", decodedChannels = 2))
        assertEquals("Français  ·  Dolby Digital Plus  ·  5.1  ·  rendu en stéréo", shown["Son"])
    }
}
