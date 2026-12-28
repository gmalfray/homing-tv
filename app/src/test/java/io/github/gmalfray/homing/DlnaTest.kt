package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.cast.CastDevice
import io.github.gmalfray.homing.data.cast.CastStep
import io.github.gmalfray.homing.data.cast.CastWay
import io.github.gmalfray.homing.data.cast.DlnaMoment
import io.github.gmalfray.homing.data.cast.DlnaPlayer
import io.github.gmalfray.homing.data.cast.DlnaReport
import io.github.gmalfray.homing.data.cast.DlnaTv
import io.github.gmalfray.homing.data.cast.DlnaVideo
import io.github.gmalfray.homing.data.cast.FoundRoute
import io.github.gmalfray.homing.data.cast.MediaRelay
import io.github.gmalfray.homing.data.cast.TRANSPORT
import io.github.gmalfray.homing.data.cast.clock
import io.github.gmalfray.homing.data.cast.dlnaPlan
import io.github.gmalfray.homing.data.cast.mimeOf
import io.github.gmalfray.homing.data.cast.parseClock
import io.github.gmalfray.homing.data.cast.parseFormats
import io.github.gmalfray.homing.data.cast.parseTv
import io.github.gmalfray.homing.data.cast.rendererLocation
import io.github.gmalfray.homing.data.cast.tvSubtitles
import io.github.gmalfray.homing.data.cast.videoDevices
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMedia
import io.github.gmalfray.homing.data.plex.PlexPart
import io.github.gmalfray.homing.data.plex.PlexStream
import java.net.InetAddress
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    private val http = OkHttpClient()
    private val settings = AppSettings(plexServerUrl = "https://plex.example:32400", plexServerToken = "vrai", clientId = "abc")
    private val samsung = DlnaTv(
        "dlna:uuid:1", "Samsung 7 Series (43)", "UE43TU7025KXXC", "192.168.0.14",
        "http://192.168.0.14:9197/upnp/control/AVTransport1".toHttpUrl(), null, setOf("video/x-mkv", "video/mp4", "video/hevc"),
    )

    // --- Recherche ---

    private val answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLOCATION: http://192.168.0.14:9197/dmr\r\n" +
        "SERVER: Samsung-Linux/4.1, UPnP/1.0, Samsung_UPnP_SDK/1.0\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nUSN: uuid:1\r\n\r\n"

    @Test
    fun `la reponse d'une tele donne l'adresse de sa description`() =
        assertEquals("http://192.168.0.14:9197/dmr", rendererLocation(answer, "192.168.0.14").toString())

    @Test
    fun `un autre genre d'appareil, ou une adresse qui n'est pas la sienne, est ignore`() {
        assertNull(rendererLocation(answer.replace("MediaRenderer", "InternetGatewayDevice"), "192.168.0.14"))
        assertNull(rendererLocation(answer, "192.168.0.66"))
        assertNull(rendererLocation("n'importe quoi", "192.168.0.14"))
    }

    private fun description(control: String = "/upnp/control/AVTransport1") = """<?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:sec="http://www.sec.co.kr/dlna"><device>
        <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>[TV] Samsung 7 Series (43)</friendlyName>
        <modelName>UE43TU7025KXXC</modelName><UDN>uuid:1</UDN><serviceList>
        <service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><controlURL>/upnp/control/ConnectionManager1</controlURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>$control</controlURL></service>
        </serviceList></device></root>"""

    @Test
    fun `la description donne le nom, le modele et les adresses de commande`() {
        val tv = parseTv(description(), "http://192.168.0.14:9197/dmr".toHttpUrl(), "192.168.0.14")!!
        assertEquals("Samsung 7 Series (43)", tv.name)
        assertEquals("UE43TU7025KXXC", tv.model)
        assertEquals(samsung.transport, tv.transport)
        assertEquals("http://192.168.0.14:9197/upnp/control/ConnectionManager1", tv.connections.toString())
    }

    @Test
    fun `une description qui renvoie les commandes ailleurs est refusee`() =
        assertNull(parseTv(description("http://exemple.org/x"), "http://192.168.0.14:9197/dmr".toHttpUrl(), "192.168.0.14"))

    @Test(expected = IllegalArgumentException::class)
    fun `une description avec des entites est refusee`() {
        parseTv("<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><root/>", "http://192.168.0.14/".toHttpUrl(), "192.168.0.14")
    }

    @Test
    fun `une enceinte n'est pas une tele`() {
        val formats = parseFormats("http-get:*:audio/mpeg:DLNA.ORG_PN=MP3,http-get:*:audio/x-flac:*")
        assertEquals(setOf("audio/mpeg", "audio/x-flac"), formats)
        assertFalse(samsung.copy(formats = formats).hasScreen)
        assertTrue(samsung.hasScreen)
        assertTrue(samsung.copy(formats = emptySet()).hasScreen)
    }

    @Test
    fun `une tele deja vue par Google Cast n'est listee qu'une fois`() {
        val freebox = FoundRoute("r1", "télé", "Freebox Player POP", "c1", true, "192.168.0.42")
        val again = samsung.copy(id = "dlna:uuid:2", name = "Freebox", host = "192.168.0.42")
        assertEquals(listOf(CastDevice(samsung.id, samsung.name), CastDevice("r1", "télé")), videoDevices(listOf(freebox), listOf(samsung, again)))
    }

    // --- Plan ---

    private val french = PlexStream(id = 1, streamType = PlexStream.AUDIO, languageTag = "fr", codec = "ac3")
    private val english = PlexStream(id = 2, streamType = PlexStream.AUDIO, languageTag = "en", codec = "ac3")
    private val forced = PlexStream(id = 3, streamType = PlexStream.TEXT, languageTag = "fr", codec = "srt", forced = true)
    private fun film(container: String, video: String, vararg streams: PlexStream) = PlexItem(
        ratingKey = "7", type = "movie", title = "Essai", duration = 7_200_000,
        media = listOf(PlexMedia(videoCodec = video, audioCodec = streams.first().codec, container = container, parts = listOf(PlexPart(id = 9, key = "/library/parts/9/film.$container", streams = streams.toList())))),
    )

    private fun plan(item: PlexItem, tv: DlnaTv = samsung) = dlnaPlan(item, settings, TrackChoice(), tv)
    private val file = CastStep(CastWay.FILE)
    private val copy = CastStep(CastWay.COPY, flow = "mkv")
    private val copies = listOf(copy, copy.copy(stereo = true))

    @Test
    fun `un MKV part tel quel, en 4K HEVC aussi`() {
        assertEquals(listOf(file) + copies, plan(film("mkv", "h264", french)).steps)
        assertEquals(listOf(file) + copies, plan(film("mkv", "hevc", french, english)).steps)
    }

    @Test
    fun `le DTS n'est jamais envoye, la tele le refuse`() =
        assertEquals(copies, plan(film("mkv", "h264", french.copy(codec = "dca"))).steps)

    @Test
    fun `le francais en deuxieme piste passe par une copie, le fichier reste en dernier recours`() {
        assertEquals(copies + file, plan(film("mkv", "h264", english, french)).steps)
        assertEquals(copies + file, plan(film("mkv", "h264", french, english.copy(default = true))).steps)
    }

    @Test
    fun `un vieux format que Plex ne recopie pas part quand meme tel quel`() =
        assertEquals(listOf(file), plan(film("avi", "mpeg4", french.copy(codec = "mp3"))).steps)

    @Test
    fun `les sous-titres en texte accompagnent tous les essais, ceux en images aucun`() {
        assertTrue(plan(film("mkv", "h264", french, forced)).steps.all { it.withText })
        val images = plan(film("mkv", "h264", french, forced.copy(codec = "pgs")))
        assertTrue(images.wantsText)
        assertTrue(images.steps.none { it.withText })
    }

    @Test
    fun `les sous-titres d'un MKV deviennent du SRT, cale sur le debut de la video envoyee`() {
        val ass = "[Script Info]\r\nTitle: x\r\n\r\n[Events]\r\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\r\n" +
            "Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Avant\r\nDialogue: 0,0:01:05.50,0:01:07.25,Default,,0,0,0,,{\\an8}Oui, bien sûr\\Net non\r\n" +
            "Dialogue: 0,0:01:08.00,0:01:09.00,Default,,0,0,0,,{\\p1}m 0 0 l 1 1\r\n"
        assertEquals("1\n00:00:05,500 --> 00:00:07,250\nOui, bien sûr\net non\n", tvSubtitles(ass, 60_000))
        assertNull(tvSubtitles(ass, 600_000))
    }

    @Test
    fun `un SRT est repris tel quel, ou decale`() {
        val srt = "1\r\n00:00:01,000 --> 00:00:03,000\r\nBonjour\r\n\r\n2\r\n00:01:00,000 --> 00:01:02,000\r\nDeux\r\nlignes\r\n"
        assertEquals("1\n00:00:01,000 --> 00:00:03,000\nBonjour\n\n2\n00:01:00,000 --> 00:01:02,000\nDeux\nlignes\n", tvSubtitles(srt, 0))
        assertEquals("1\n00:00:00,000 --> 00:00:01,000\nBonjour\n\n2\n00:00:58,000 --> 00:01:00,000\nDeux\nlignes\n", tvSubtitles(srt, 2_000))
    }

    @Test
    fun `une tele qui ne connait pas le MKV recoit du MPEG-TS`() =
        assertEquals("mpegts", plan(film("mkv", "h264", english, french), samsung.copy(formats = setOf("video/mp4", "video/mpeg"))).steps.first().flow)

    @Test
    fun `le type annonce est celui que la tele emploie`() {
        assertEquals("video/x-mkv", samsung.mimeOf("mkv"))
        assertEquals("video/x-matroska", samsung.copy(formats = emptySet()).mimeOf("mkv"))
        assertEquals("video/mp4", samsung.mimeOf("mp4"))
    }

    @Test
    fun `une copie est demandee en un seul flux, sans convertir l'image, a partir du bon moment`() {
        val url = PlexClient.castUrl(settings, film("mkv", "h264", english, french), copy, "sess", "t", offsetMs = 65_000).toHttpUrl()
        assertEquals("/video/:/transcode/universal/start", url.encodedPath)
        assertEquals("http", url.queryParameter("protocol"))
        assertEquals("65", url.queryParameter("offset"))
        assertNull(url.queryParameter("maxVideoBitrate"))
        assertTrue(url.queryParameter("X-Plex-Client-Profile-Extra")!!.contains("container=mkv&videoCodec=h264,hevc&audioCodec=ac3"))
    }

    // --- Lecture ---

    @Test
    fun `les durees vont et viennent au format de la tele`() {
        assertEquals("01:02:03", clock(3_723_900))
        assertEquals(3_723_500L, parseClock("1:02:03.500"))
        assertNull(parseClock("NOT_IMPLEMENTED"))
    }

    /** Fausse télé : répond l'état et la position qu'on lui donne, et note les commandes. */
    private class FakeTv : Dispatcher() {
        var state = "STOPPED"
        var at = "0:00:00"
        var status = "OK"
        var refuseSeeks = 0
        val asked = mutableListOf<String>()
        val bodies = mutableListOf<String>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val action = request.getHeader("SOAPACTION")!!.substringAfter('#').trim('"')
            if (!action.startsWith("Get")) { asked += action; bodies += request.body.readUtf8() }
            if (action == "Seek" && refuseSeeks-- > 0) return MockResponse().setResponseCode(500).setBody(
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0">
                <errorCode>701</errorCode><errorDescription>Transition not available</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>""")
            val values = when (action) {
                "GetTransportInfo" -> "<CurrentTransportState>$state</CurrentTransportState><CurrentTransportStatus>$status</CurrentTransportStatus>"
                "GetPositionInfo" -> "<RelTime>$at</RelTime>"
                else -> ""
            }
            return MockResponse().setBody("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:${action}Response xmlns:u="$TRANSPORT">$values</u:${action}Response></s:Body></s:Envelope>""")
        }
    }

    private var time = 0L
    private fun withTv(startMs: Long = 0, seekable: Boolean = true, test: suspend (FakeTv, DlnaPlayer) -> Unit) = runTest {
        MockWebServer().use { server ->
            val fake = FakeTv().also { server.dispatcher = it }
            val tv = samsung.copy(transport = server.url("/control"))
            val video = DlnaVideo("http://192.168.0.18:4000/a/video.mkv?x=1&y=2", "video/x-mkv", "L'été & <nous>", startMs, 600_000, seekable)
            test(fake, DlnaPlayer(http, tv, video) { time })
        }
    }

    private suspend fun FakeTv.says(player: DlnaPlayer, state: String, at: String = this.at): DlnaReport {
        this.state = state
        this.at = at
        time += 1_000
        return player.check()
    }

    @Test
    fun `une lecture complete, reprise au bon endroit`() = withTv(startMs = 120_000) { tv, player ->
        player.start()
        assertEquals(listOf("Stop", "SetAVTransportURI", "Play"), tv.asked)
        // La fiche est échappée deux fois : une fois pour elle-même, une fois dans la commande.
        assertTrue(tv.bodies[1].contains("L'été &amp;amp; &amp;lt;nous&amp;gt;"))
        assertTrue(tv.bodies[1].contains("http-get:*:video/x-mkv:DLNA.ORG_OP=01"))
        assertEquals(DlnaMoment.WAITING, tv.says(player, "STOPPED").moment)
        assertEquals(DlnaMoment.WAITING, tv.says(player, "TRANSITIONING").moment)
        tv.refuseSeeks = 1
        tv.says(player, "PLAYING")
        tv.says(player, "PLAYING")
        assertEquals(2, tv.asked.count { it == "Seek" })
        assertTrue(tv.bodies.last().contains("<Target>00:02:00</Target>"))
        tv.says(player, "PLAYING", "0:02:00")
        assertEquals(DlnaReport(DlnaMoment.PLAYING, 121_000), tv.says(player, "PLAYING", "0:02:01"))
        assertEquals(DlnaReport(DlnaMoment.PAUSED, 121_000), tv.says(player, "PAUSED_PLAYBACK"))
        tv.says(player, "PLAYING", "0:09:58")
        repeat(2) { assertEquals(DlnaMoment.WAITING, tv.says(player, "STOPPED").moment) }
        assertEquals(DlnaMoment.FINISHED, tv.says(player, "STOPPED").moment)
    }

    @Test
    fun `arretee avec la telecommande de la tele, la video n'est pas finie`() = withTv { tv, player ->
        player.start()
        tv.says(player, "PLAYING", "0:00:01")
        tv.says(player, "PLAYING", "0:01:00")
        repeat(2) { tv.says(player, "NO_MEDIA_PRESENT") }
        assertEquals(DlnaMoment.STOPPED, tv.says(player, "NO_MEDIA_PRESENT").moment)
    }

    @Test
    fun `une coupure en route se distingue d'un arret voulu`() = withTv { tv, player ->
        player.start()
        tv.says(player, "PLAYING", "0:00:01")
        tv.says(player, "PLAYING", "0:01:00")
        tv.status = "ERROR_OCCURRED"
        repeat(2) { tv.says(player, "STOPPED", "0:00:00") }
        assertEquals(DlnaMoment.BROKEN, tv.says(player, "STOPPED").moment)
    }

    @Test
    fun `une video jamais partie est un echec, sans confondre avec un demarrage lent`() = withTv { tv, player ->
        player.start()
        repeat(12) { assertEquals(DlnaMoment.WAITING, tv.says(player, "STOPPED").moment) }
        assertEquals(DlnaMoment.FAILED, tv.says(player, "STOPPED").moment)
    }

    @Test
    fun `un flux prepare par Plex compte a partir de son point de depart`() = withTv(startMs = 60_000, seekable = false) { tv, player ->
        player.start()
        tv.says(player, "PLAYING", "0:00:01")
        assertEquals(DlnaReport(DlnaMoment.PLAYING, 62_000), tv.says(player, "PLAYING", "0:00:02"))
        assertFalse("Seek" in tv.asked)
    }

    @Test
    fun `une tele eteinte finit par etre declaree perdue`() = runTest {
        val server = MockWebServer()
        val tv = samsung.copy(transport = server.url("/control"))
        server.shutdown()
        val player = DlnaPlayer(http, tv, DlnaVideo("http://a/", "video/mp4", "x", 0, 0, true))
        repeat(11) { assertEquals(DlnaMoment.WAITING, player.check().moment) }
        assertEquals(DlnaMoment.LOST, player.check().moment)
    }

    // --- Relais ---

    private val here = InetAddress.getByName("127.0.0.1")

    @Test
    fun `le relais fait suivre la video, sauts compris, sans montrer le jeton`() {
        MockWebServer().use { plex ->
            MediaRelay(http, here, here).use { relay ->
                val address = relay.publish(plex.url("/library/parts/9/film.mkv?X-Plex-Token=secret").toString(), "video/x-mkv", "video.mkv")
                assertFalse(address.contains("secret"))
                plex.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-9/100").setBody("suite"))
                http.newCall(Request.Builder().url(address).header("Range", "bytes=5-9").build()).execute().use {
                    assertEquals(206, it.code)
                    assertEquals("bytes 5-9/100", it.header("Content-Range"))
                    assertEquals("video/x-mkv", it.header("Content-Type"))
                    assertNotNull(it.header("contentFeatures.dlna.org"))
                    assertEquals("suite", it.body!!.string())
                }
                assertEquals("bytes=5-9", plex.takeRequest().getHeader("Range"))
                http.newCall(Request.Builder().url(address.replace("video.mkv", "autre")).build()).execute().use { assertEquals(404, it.code) }
                relay.clear()
                http.newCall(Request.Builder().url(address).build()).execute().use { assertEquals(404, it.code) }
            }
        }
    }

    @Test
    fun `une simple question ne lance pas la preparation chez Plex`() {
        MockWebServer().use { plex ->
            MediaRelay(http, here, here).use { relay ->
                val address = relay.publish(plex.url("/start").toString(), "video/x-mkv", "video.mkv", live = true)
                http.newCall(Request.Builder().url(address).head().build()).execute().use {
                    assertEquals(200, it.code)
                    assertEquals("none", it.header("Accept-Ranges"))
                }
                assertEquals(0, plex.requestCount)
            }
        }
    }

    @Test
    fun `le relais ne sert que la tele choisie`() {
        MediaRelay(http, here, InetAddress.getByName("127.0.0.2")).use { relay ->
            val address = relay.publish("http://127.0.0.1:1/", "video/mp4", "video.mp4")
            assertTrue(runCatching { http.newCall(Request.Builder().url(address).build()).execute().close() }.isFailure)
        }
    }
}
