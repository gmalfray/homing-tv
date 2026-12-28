package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexUsage
import io.github.gmalfray.homing.data.plex.parseServerInfo
import io.github.gmalfray.homing.data.plex.parseServerSettings
import io.github.gmalfray.homing.data.plex.parseSessions
import io.github.gmalfray.homing.data.plex.parseUsage
import io.github.gmalfray.homing.ui.bandwidthLabel
import io.github.gmalfray.homing.ui.settingGroups
import io.github.gmalfray.homing.ui.transcodeLabel
import io.github.gmalfray.homing.ui.usageLabel
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexServerStatusTest {
    @Test
    fun `lit l'identite du serveur et son abonnement`() {
        val info = parseServerInfo("""{"MediaContainer":{"friendlyName":"Salon","version":"1.42.1.10060-4e8b05daf","platform":"Linux","platformVersion":"6.8","myPlexSubscription":false}}""")
        assertEquals("Salon", info.name)
        assertEquals("1.42.1.10060", info.version)
        assertEquals("Linux 6.8", info.system)
        assertEquals(false, info.plexPass)
        assertEquals(true, parseServerInfo("""{"MediaContainer":{"myPlexSubscription":"1"}}""").plexPass)
        assertNull(parseServerInfo("""{"MediaContainer":{}}""").plexPass)
    }

    @Test
    fun `garde la derniere mesure, et rien quand le serveur n'en donne pas`() {
        val usage = parseUsage("""{"MediaContainer":{"StatisticsResources":[
            {"at":20,"hostCpuUtilization":42.4,"processCpuUtilization":12.0,"hostMemoryUtilization":61.2,"processMemoryUtilization":3.1},
            {"at":10,"hostCpuUtilization":1.0}]}}""")
        assertEquals(PlexUsage(42.4, 12.0, 61.2, 3.1), usage)
        assertEquals("42\u00A0% · Plex 12\u00A0%", usageLabel(usage!!.hostCpu, usage.plexCpu))
        assertNull(parseUsage("""{"MediaContainer":{"size":0}}"""))
    }

    @Test
    fun `une petite part garde une decimale`() = assertEquals("52\u00A0% · Plex 0,3\u00A0%", usageLabel(52.0, 0.31))

    @Test
    fun `decrit les lectures et leur transcodage`() {
        val sessions = parseSessions("""{"MediaContainer":{"Metadata":[
            {"type":"episode","title":"Pilote","grandparentTitle":"Une série","parentIndex":1,"index":2,"User":{"id":"1","title":"Alice"},
             "Player":{"title":"Télé","state":"playing"},"Session":{"bandwidth":8200,"location":"wan"},
             "TranscodeSession":{"videoDecision":"transcode","audioDecision":"copy","sourceVideoCodec":"hevc","videoCodec":"h264","height":1080,"speed":2.3,"transcodeHwFullPipeline":false}},
            {"type":"movie","title":"Un film","Player":{"product":"Plex Web","state":"paused"},"Session":{"location":"lan"}}]}}""")
        val (episode, film) = sessions
        assertEquals("Une série · S1 · E2", episode.title)
        assertEquals("Transcodage vidéo HEVC vers H264 1080p, par le processeur, vitesse 2,3x", transcodeLabel(episode.transcode))
        assertEquals("8,2 Mbit/s · à distance", bandwidthLabel(episode))
        assertEquals("Plex Web", film.player)
        assertTrue(film.paused)
        assertEquals("Lecture directe", transcodeLabel(film.transcode))
        assertEquals("réseau local", bandwidthLabel(film))
    }

    @Test
    fun `presente les reglages lisibles, transcodage d'abord, sans secrets`() {
        val settings = parseServerSettings("""{"MediaContainer":{"Setting":[
            {"id":"FriendlyName","label":"Nom","type":"text","value":"","group":"general","hidden":false},
            {"id":"TranscoderQuality","label":"Transcoder quality","type":"int","value":1,"group":"transcoder","enumValues":"0:Automatic|1:Prefer higher speed encoding"},
            {"id":"HardwareAcceleratedCodecs","label":"x","type":"bool","value":true,"group":"transcoder"},
            {"id":"TranscoderToneMapping","label":"x","type":"bool","value":"0","group":"transcoder"},
            {"id":"Cache","label":"Caché","type":"bool","value":true,"hidden":true},
            {"id":"PlexOnlineToken","label":"Jeton","type":"text","value":"abc"}]}}""")
        assertEquals(listOf("Non défini", "Priorité à la vitesse", "Activé", "Désactivé"), settings.map { it.value })
        assertEquals(listOf("transcoder", "general"), settingGroups(settings).map { it.first })
    }

    @Test
    fun `ne fait que lire, et laisse passer le refus du serveur`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"Setting":[]}}"""))
            server.enqueue(MockResponse().setResponseCode(403))
            val s = AppSettings(clientId = "c", plexServerUrl = server.url("/").toString().trimEnd('/'), plexServerToken = "tok")
            val plex = PlexClient(OkHttpClient()) { s }
            assertEquals(emptyList<Any>(), plex.serverSettings())
            assertEquals("GET /:/prefs HTTP/1.1", server.takeRequest().requestLine)
            assertEquals(403, (runCatching { plex.serverUsage() }.exceptionOrNull() as HttpException).code)
            assertEquals("GET /statistics/resources?timespan=6 HTTP/1.1", server.takeRequest().requestLine)
        }
    }
}
