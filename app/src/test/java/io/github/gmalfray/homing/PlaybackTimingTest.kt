package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.ScreenMode
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.holdSpeed
import io.github.gmalfray.homing.data.playback.modeFor
import io.github.gmalfray.homing.data.playback.skippableAt
import io.github.gmalfray.homing.data.playback.upNextStart
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker
import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexPart
import io.github.gmalfray.homing.ui.subtitleDelayLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTimingTest {
    private val length = 1_440_000L
    private fun episode(vararg markers: PlexMarker) = PlexItem(ratingKey = "1", type = "episode", markers = markers.toList())
    private fun mode(id: Int, rate: Float, height: Int = 2160) = ScreenMode(id, height * 16 / 9, height, rate)

    @Test fun `la carte vient au générique de fin repéré par Plex`() {
        val ep = episode(PlexMarker("intro", 10_000, 70_000), PlexMarker("credits", 1_350_000, 1_439_000))
        assertEquals(1_350_000L, ep.upNextStart(length))
    }

    @Test fun `sans générique repéré, la carte vient vingt secondes avant la fin`() {
        assertEquals(1_420_000L, episode().upNextStart(length))
    }

    @Test fun `une scène après le générique n'est pas coupée`() {
        val ep = episode(PlexMarker("credits", 1_300_000, 1_380_000))
        assertNull(ep.finalCreditsStart(length))
        assertEquals(1_420_000L, ep.upNextStart(length))
        assertEquals(1_380_000L, ep.skippableAt(1_310_000, length)?.end)
        assertNull(ep.skippableAt(1_385_000, length))
    }

    @Test fun `le générique qui finit le fichier ne se passe pas`() {
        assertNull(episode(PlexMarker("credits", 1_350_000, 1_439_000)).skippableAt(1_360_000, length))
    }

    @Test fun `maintenir la touche accélère, sans traverser la vidéo d'un coup`() {
        val film = 7_200_000L
        assertTrue(holdSpeed(500, film) < holdSpeed(2_000, film) && holdSpeed(2_000, film) < holdSpeed(6_000, film))
        assertEquals(120L, holdSpeed(10_000, length))
        assertEquals(20L, holdSpeed(10_000, 60_000))
    }

    @Test fun `un film à 23,976 images prend le mode exact`() {
        val modes = listOf(mode(1, 60f), mode(2, 24f), mode(3, 23.976f), mode(4, 50f), mode(5, 23.976f, 1080))
        assertEquals(3, modeFor(23.976, modes[0], modes)?.id)
        assertEquals(4, modeFor(25.0, modes[0], modes)?.id)
    }

    @Test fun `la télé ne change pas pour rien`() {
        val modes = listOf(mode(1, 59.94f), mode(2, 24f))
        assertNull(modeFor(29.97, modes[0], modes))
        assertNull(modeFor(25.0, modes[0], modes))
        assertNull(modeFor(24.0, mode(1, 60f), listOf(mode(1, 60f))))
        assertNull(modeFor(0.0, modes[0], modes))
    }

    @Test fun `vignettes seulement si le serveur les prépare`() {
        val settings = AppSettings(plexServerUrl = "http://plex:32400", plexServerToken = "t")
        fun item(indexes: String?) = PlexItem(ratingKey = "1", media = listOf(PlexMedia(parts = listOf(PlexPart(id = 7, indexes = indexes)))))
        assertEquals("http://plex:32400/library/parts/7/indexes/sd/4000?X-Plex-Token=t", PlexClient.videoThumbUrl(settings, item("sd"), 4_000))
        assertNull(PlexClient.videoThumbUrl(settings, item(null), 4_000))
    }

    @Test fun `décalage des sous-titres en clair`() {
        assertEquals("Aucun", subtitleDelayLabel(0))
        assertEquals("Affichés 0,75 s plus tard", subtitleDelayLabel(750))
        assertEquals("Affichés 1 s plus tôt", subtitleDelayLabel(-1_000))
    }
}
