package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.cast.CastDevice
import io.github.gmalfray.homing.data.cast.CastStep
import io.github.gmalfray.homing.data.cast.CastWay
import io.github.gmalfray.homing.data.cast.FoundRoute
import io.github.gmalfray.homing.data.cast.castPlan
import io.github.gmalfray.homing.data.cast.videoDevices
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.TrackPref
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexPart
import io.github.gmalfray.homing.data.plex.PlexStream
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPlanTest {
    private val settings = AppSettings(clientId = "client-1", plexServerUrl = "https://plex.test", plexServerToken = "vrai")
    private val french = PlexStream(id = 1, streamType = PlexStream.AUDIO, languageTag = "fr")
    private val english = PlexStream(id = 2, streamType = PlexStream.AUDIO, languageTag = "en")

    private fun film(container: String, video: String, audio: String, resolution: String, vararg streams: PlexStream) = PlexItem(
        ratingKey = "7", type = "movie",
        media = listOf(PlexMedia(resolution, video, audio, container, listOf(PlexPart(9, "/library/parts/9/film.$container", streams = streams.toList())))),
    )

    private val forcedSrt = PlexStream(id = 3, streamType = PlexStream.TEXT, languageTag = "fr", forced = true, codec = "srt")
    private val forcedPgs = forcedSrt.copy(codec = "pgs")
    private val ts = CastStep(CastWay.COPY)
    private val dashStereo = CastStep(CastWay.COPY, dash = true, stereo = true)

    private fun steps(item: PlexItem, choice: TrackChoice = TrackChoice(), s: AppSettings = settings) = castPlan(item, s, choice).steps

    @Test
    fun `un MP4 simple part tel quel, la copie ne sert que de secours`() = assertEquals(
        listOf(CastStep(CastWay.FILE), ts, dashStereo), steps(film("mp4", "h264", "aac", "1080", french)),
    )

    @Test
    fun `un MKV n'est jamais envoye tel quel`() = assertEquals(listOf(ts, dashStereo), steps(film("mkv", "h264", "ac3", "1080", french)))

    @Test
    fun `le francais en deuxieme piste interdit d'envoyer le fichier tel quel`() {
        val item = film("mp4", "h264", "aac", "1080", english, french)
        assertFalse(CastWay.FILE in steps(item).map { it.way })
        assertEquals(CastWay.FILE, steps(item, TrackChoice(audio = TrackPref("en")), settings.copy(subtitleMode = SubtitleMode.NEVER)).first().way)
    }

    @Test
    fun `le HEVC est recopie en DASH`() = assertEquals(
        listOf(CastStep(CastWay.COPY, dash = true), dashStereo), steps(film("mkv", "hevc", "eac3", "4k", french)),
    )

    @Test
    fun `des sous-titres en texte accompagnent la video, puis on s'en passe`() {
        val plan = castPlan(film("mkv", "h264", "ac3", "1080", french, forcedSrt), settings, TrackChoice())
        assertTrue(plan.wantsText)
        assertEquals(listOf(ts.copy(withText = true), ts, dashStereo), plan.steps)
    }

    @Test
    fun `des sous-titres en images ne font pas convertir la video`() {
        val plan = castPlan(film("mkv", "h264", "ac3", "1080", french, forcedPgs), settings, TrackChoice())
        assertTrue(plan.wantsText)
        assertEquals(listOf(ts, dashStereo), plan.steps)
    }

    @Test
    fun `un format qu'aucun appareil Cast ne lit n'est pas tente`() {
        assertTrue(steps(film("avi", "mpeg4", "mp3", "sd", french)).isEmpty())
        assertTrue(steps(PlexItem(ratingKey = "7", type = "movie")).isEmpty())
    }

    @Test
    fun `rien dans l'adresse ne pousse Plex a convertir l'image`() {
        val item = film("mkv", "h264", "ac3", "1080", french, forcedSrt)
        steps(item).forEach { step ->
            val url = PlexClient.castUrl(settings, item, step, "sess", "t").toHttpUrl()
            assertEquals(null, url.queryParameter("maxVideoBitrate"))
            assertEquals(null, url.queryParameter("videoResolution"))
            assertEquals(if (step.withText) "segmented" else "none", url.queryParameter("subtitles"))
        }
    }

    @Test
    fun `l'adresse porte le jeton provisoire, pas le vrai`() {
        val item = film("mkv", "hevc", "eac3", "4k", french)
        val step = steps(item).first()
        val url = PlexClient.castUrl(settings, item, step, "sess", "provisoire").toHttpUrl()
        assertEquals("/video/:/transcode/universal/start.mpd", url.encodedPath)
        assertEquals("provisoire", url.queryParameter("X-Plex-Token"))
        assertEquals("dash", url.queryParameter("protocol"))
        assertTrue(url.queryParameter("X-Plex-Client-Profile-Extra")!!.contains("videoCodec=hevc"))
        val file = PlexClient.castUrl(settings, item, CastStep(CastWay.FILE), "sess", "provisoire").toHttpUrl()
        assertEquals("/library/parts/9/film.mkv", file.encodedPath)
        assertEquals("provisoire", file.queryParameter("X-Plex-Token"))
    }

    @Test
    fun `le son est toujours demande en AAC, une Freebox refuse le MP3 de Plex`() {
        val item = film("mkv", "h264", "mp3", "1080", french)
        steps(item).forEach { step ->
            val profile = PlexClient.castUrl(settings, item, step, "sess", "t").toHttpUrl().queryParameter("X-Plex-Client-Profile-Extra")!!
            val wrapping = if (step.dash) "protocol=dash&container=mp4&videoCodec=hevc,h264" else "protocol=hls&container=mpegts&videoCodec=h264"
            assertTrue(profile.contains("$wrapping&audioCodec=aac&replace=true"))
        }
    }

    @Test
    fun `la reponse de Plex dit s'il refuse et s'il convertit l'image`() = runTest {
        MockWebServer().use { server ->
            val s = settings.copy(plexServerUrl = server.url("/").toString().trimEnd('/'))
            val client = PlexClient(OkHttpClient()) { s }
            val step = ts
            val item = film("mkv", "h264", "ac3", "1080", french)
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"generalDecisionCode":1001,"transcodeDecisionCode":1001,
                "Metadata":[{"Media":[{"Part":[{"Stream":[{"streamType":1,"decision":"copy"},{"streamType":2,"decision":"transcode"}]}]}]}]}}"""))
            val accepted = client.castDecision(item, step, "sess")
            assertFalse(accepted.refused)
            assertEquals(false, accepted.convertsVideo)
            assertTrue(server.takeRequest().path!!.startsWith("/video/:/transcode/universal/decision?"))

            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"generalDecisionCode":2000,"transcodeDecisionCode":4005,"transcodeDecisionText":"limite"}}"""))
            assertTrue(client.castDecision(item, step, "sess").refused)
        }
    }

    @Test
    fun `le jeton provisoire est demande au serveur`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"size":0,"token":"transient-1"}}"""))
            val s = settings.copy(plexServerUrl = server.url("/").toString().trimEnd('/'))
            assertEquals("transient-1", PlexClient(OkHttpClient()) { s }.temporaryToken())
            assertEquals("/security/token?type=delegation&scope=all", server.takeRequest().path)
        }
    }

    @Test
    fun `une enceinte n'est pas proposee, et un appareil annonce deux fois ne l'est qu'une`() {
        val speaker = FoundRoute("a", "Enceinte", "Google Home Mini", "id-1", video = false)
        val tv = FoundRoute("b", "télé", "Freebox Player POP", "id-2", video = true)
        val found = listOf(speaker, speaker.copy(id = "a2", deviceId = null, model = null, video = null), tv, tv.copy(id = "b2"))
        assertEquals(listOf(CastDevice("b", "télé")), videoDevices(found))
    }

    @Test
    fun `deux appareils de meme nom montrent leur modele`() = assertEquals(
        listOf(CastDevice("b", "télé", "Freebox Player POP"), CastDevice("c", "télé", "MiTV-AESP0")),
        videoDevices(listOf(FoundRoute("c", "télé", "MiTV-AESP0", "id-3", true), FoundRoute("b", "télé", "Freebox Player POP", "id-2", true))),
    )
}
