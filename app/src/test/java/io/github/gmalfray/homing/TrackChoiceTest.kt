package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.MediaTrack
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.pickAudio
import io.github.gmalfray.homing.data.playback.pickText
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexPart
import io.github.gmalfray.homing.data.plex.PlexStream
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackChoiceTest {
    private val none = TrackChoice()
    private val english = MediaTrack("en", "English 5.1", selected = true)
    private val vff = MediaTrack("fr", "VFF")
    private val vfq = MediaTrack("fr-CA", "VFQ")
    private val full = MediaTrack("fr", "Français")
    private val forced = MediaTrack("fr", "Français forcés")
    private val englishText = MediaTrack("en", "English", selected = true)

    @Test fun `le francais passe devant la piste par defaut`() {
        assertEquals(1, pickAudio(listOf(english, vff), true, none))
        assertEquals(1, pickAudio(listOf(english, MediaTrack("fre", null)), true, none))
        assertEquals(1, pickAudio(listOf(english, MediaTrack("und", "TrueFrench DTS")), true, none))
    }

    @Test fun `sans francais ou reglage coupe, on garde le fichier`() {
        assertNull(pickAudio(listOf(english, MediaTrack("ja", null)), true, none))
        assertNull(pickAudio(listOf(english, vff), false, none))
        assertNull(pickAudio(listOf(english, vff.copy(supported = false)), true, none))
    }

    @Test fun `l'audiodescription ne passe pas devant la piste normale`() {
        val described = MediaTrack("fr", "Audiodescription", selected = true)
        assertEquals(1, pickAudio(listOf(described, vff), true, none))
        assertEquals(0, pickAudio(listOf(described, english), true, none))
    }

    @Test fun `la VFF passe devant la VFQ, meme deja lue`() {
        assertEquals(1, pickAudio(listOf(vfq.copy(selected = true), vff), true, none))
        assertEquals(1, pickAudio(listOf(MediaTrack("fr", "Français (Canada)", selected = true), MediaTrack("fr", null)), true, none))
        assertEquals(0, pickAudio(listOf(vfq, english), true, none))
    }

    @Test fun `sous-titres forces avec l'audio francais`() {
        assertEquals(2, pickText(listOf(englishText, full, forced), vff, SubtitleMode.FORCED, none))
        assertEquals(1, pickText(listOf(full, MediaTrack("fr", null, forced = true)), vff, SubtitleMode.FORCED, none))
        assertNull(pickText(listOf(englishText, full), vff, SubtitleMode.FORCED, none))
    }

    @Test fun `sous-titres complets sans audio francais`() {
        assertEquals(1, pickText(listOf(forced, full), english, SubtitleMode.FORCED, none))
        assertEquals(1, pickText(listOf(MediaTrack("fr", "SDH"), full), english, SubtitleMode.FORCED, none))
        assertEquals(0, pickText(listOf(forced), english, SubtitleMode.FORCED, none))
        assertNull(pickText(listOf(englishText), MediaTrack("ja", null), SubtitleMode.FORCED, none))
        // Langue de l'audio inconnue : seulement les forcés.
        assertEquals(0, pickText(listOf(forced, full), MediaTrack(null, null), SubtitleMode.FORCED, none))
    }

    @Test fun `modes toujours et jamais`() {
        assertEquals(1, pickText(listOf(forced, full), vff, SubtitleMode.ALWAYS, none))
        assertNull(pickText(listOf(forced, full), english, SubtitleMode.NEVER, none))
    }

    @Test fun `le choix de la serie passe devant le reglage`() {
        val vo = TrackChoice(audio = english.toPref())
        assertEquals(1, pickAudio(listOf(vff, MediaTrack("en", "Autre nom")), true, vo))
        // Épisode sans cette langue : retour au réglage.
        assertEquals(1, pickAudio(listOf(MediaTrack("ja", null), vff), true, vo))
        val quebec = TrackChoice(audio = vfq.toPref())
        assertEquals(1, pickAudio(listOf(vff.copy(selected = true), vfq), true, quebec))
        assertNull(pickText(listOf(forced, full), english, SubtitleMode.ALWAYS, TrackChoice(textOff = true)))
        assertEquals(0, pickText(listOf(englishText, full), english, SubtitleMode.FORCED, TrackChoice(text = englishText.toPref())))
    }

    @Test fun `avant une conversion, les pistes voulues sont notees sur Plex`() = runTest {
        MockWebServer().use { server ->
            val streams = listOf(
                PlexStream(1, 1), PlexStream(2, 2, languageCode = "eng", selected = true), PlexStream(3, 2, languageCode = "fra"),
                PlexStream(4, 3, languageCode = "fra"), PlexStream(5, 3, languageCode = "fra", forced = true),
            )
            fun item(streams: List<PlexStream>) = PlexItem(ratingKey = "7", type = "movie", media = listOf(PlexMedia(parts = listOf(PlexPart(id = 9, streams = streams)))))
            val settings = AppSettings(plexServerUrl = server.url("/").toString().trimEnd('/'), plexServerToken = "t")
            val plex = PlexClient(OkHttpClient()) { settings }

            server.enqueue(MockResponse())
            plex.selectTracks(item(streams), none)
            val french = server.takeRequest()
            assertEquals("PUT", french.method)
            assertEquals("/library/parts/9", french.requestUrl!!.encodedPath)
            assertEquals("3", french.requestUrl!!.queryParameter("audioStreamID"))
            assertEquals("5", french.requestUrl!!.queryParameter("subtitleStreamID"))

            // VO choisie pour la série : l'audio est déjà le bon, seuls les sous-titres changent.
            server.enqueue(MockResponse())
            plex.selectTracks(item(streams), TrackChoice(audio = english.toPref()))
            val original = server.takeRequest().requestUrl!!
            assertNull(original.queryParameter("audioStreamID"))
            assertEquals("4", original.queryParameter("subtitleStreamID"))

            // Plex a déjà les bonnes pistes : rien n'est écrit.
            plex.selectTracks(item(streams.map { it.copy(selected = it.id == 3L || it.id == 5L) }), none)
            assertEquals(2, server.requestCount)

            // Conversion refusée : les sous-titres notés juste avant sont retirés, l'audio reste demandé.
            server.enqueue(MockResponse())
            plex.selectTracks(item(streams), none, withText = false)
            val bare = server.takeRequest().requestUrl!!
            assertEquals("0", bare.queryParameter("subtitleStreamID"))
            assertEquals("3", bare.queryParameter("audioStreamID"))
        }
    }
}
