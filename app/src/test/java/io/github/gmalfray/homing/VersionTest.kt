package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.asksStillThere
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexPart
import io.github.gmalfray.homing.ui.versionDetails
import io.github.gmalfray.homing.ui.versionTitle
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    private fun file(id: Long, resolution: String, codec: String = "h264") =
        PlexMedia(id = id, videoResolution = resolution, videoCodec = codec, parts = listOf(PlexPart(id = id * 10, key = "/library/parts/${id * 10}/f.mkv")))

    private val film = PlexItem(ratingKey = "7", type = "movie", media = listOf(file(1, "1080"), file(2, "4k", "hevc"), file(3, "720")))
    private val settings = AppSettings(plexServerUrl = "http://plex.test:32400", plexServerToken = "t")

    @Test fun `le fichier choisi est lu, et l'ordre de Plex reste affiché`() {
        val chosen = film.withVersion(3)
        assertEquals("/library/parts/30/f.mkv", PlexClient.directPlayUrl(settings, chosen)!!.toHttpUrl().encodedPath)
        assertEquals(listOf(1L, 2L, 3L), chosen.versions.map { it.id })
        assertEquals(listOf(1L, 2L, 3L), chosen.withVersion(2).versions.map { it.id })
        assertEquals(film, chosen.withVersion(1))
    }

    @Test fun `une conversion vise le même fichier`() {
        assertEquals("1", PlexClient.transcodeUrl(settings, film.withVersion(2)).toHttpUrl().queryParameter("mediaIndex"))
        assertEquals("0", PlexClient.transcodeUrl(settings, film).toHttpUrl().queryParameter("mediaIndex"))
    }

    @Test fun `un fichier supprimé laisse celui de Plex`() {
        assertSame(film, film.withVersion(99))
        assertSame(film, film.withVersion(null))
    }

    @Test fun `l'épisode suivant garde la qualité choisie`() {
        val next = PlexItem(ratingKey = "8", type = "episode", media = listOf(file(11, "1080"), file(12, "4k"), file(13, "4k", "hevc")))
        assertEquals(13L, next.likeVersionOf(film.withVersion(2)).media.first().id)
        assertSame(next, next.likeVersionOf(film.withVersion(3)))
        assertSame(next, next.likeVersionOf(film.copy(media = listOf(file(9, "4k")))))
    }

    @Test fun `libellés tirés de la réponse de Plex`() {
        val item = AppJson.decodeFromString<PlexItem>("""{"ratingKey":"7","Media":[{"id":5,"videoResolution":"4k","videoCodec":"hevc","audioChannels":6,"Part":[{"id":50,"size":26091258265,
            "Stream":[{"id":1,"streamType":1,"colorTrc":"smpte2084"},{"id":2,"streamType":2,"languageTag":"fr"},{"id":3,"streamType":2,"languageTag":"en"},{"id":4,"streamType":2,"languageTag":"fr"},{"id":5,"streamType":3,"languageTag":"de"}]}]}]}""")
        assertEquals("4K HDR  ·  24,3 Go", versionTitle(item.media.first()))
        assertEquals("Français, Anglais  ·  5.1  ·  HEVC", versionDetails(item.media.first()))
    }

    @Test fun `toujours là, seulement après des épisodes partis seuls`() {
        val hour = 3_600_000L
        assertTrue(asksStillThere(chained = 2, idleMs = 2 * hour, hours = 2))
        assertFalse(asksStillThere(chained = 2, idleMs = 2 * hour - 1, hours = 2))
        assertFalse(asksStillThere(chained = 0, idleMs = 5 * hour, hours = 2))
        assertFalse(asksStillThere(chained = 9, idleMs = 9 * hour, hours = 0))
    }

    @Test fun `un fichier sans format connu n'a pas été reconnu par Plex`() {
        val healthy = PlexMedia(container = "mkv", id = 1)
        val empty = PlexMedia(id = 2)
        assertTrue(PlexItem(media = listOf(healthy)).analyzed)
        assertFalse(PlexItem(media = listOf(empty)).analyzed)
        // C'est le fichier choisi qui compte, pas les autres versions du titre.
        assertFalse(PlexItem(media = listOf(healthy, empty)).withVersion(2).analyzed)
    }
}
