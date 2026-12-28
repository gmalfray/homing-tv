package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.deluge.DelugeClient
import io.github.gmalfray.homing.data.deluge.DownloadFailure
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.deluge.failureOf
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.indexer.matchingDownload
import io.github.gmalfray.homing.data.tracking.OtherVersions
import io.github.gmalfray.homing.data.tracking.otherVersions
import io.github.gmalfray.homing.data.tracking.replacementOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val HOUR_S = 3600L

class OtherVersionsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun torrent(
        name: String = "Serie.S01E04.MULTi.1080p.WEB-A", state: String = "Downloading", progress: Float = 12f, rate: Long = 0,
        active: Long = 30 * HOUR_S, idle: Long = 25 * HOUR_S, tracker: String = "Announce OK", wasComplete: Boolean = false, added: Double = 1.0,
    ) = Torrent(
        name, name, progress, state, rate, 0, 0, 100, 12, 0, 0, 0, 0, 0f, "", added,
        trackerStatus = tracker, activeSeconds = active, idleSeconds = idle, wasComplete = wasComplete,
    )

    private fun release(title: String, seeders: Int = 10, tmdb: String? = null) = Release(title, "http://x/$title", 1, seeders, 0, 5000, null, false, tmdbId = tmdb)

    @Test
    fun `bloque apres un jour sans rien recevoir`() {
        assertEquals(DownloadFailure.STALLED, failureOf(torrent()))
        assertEquals(DownloadFailure.STALLED, failureOf(torrent(idle = -1)))
        assertNull(failureOf(torrent(idle = 23 * HOUR_S)))
        assertNull(failureOf(torrent(rate = 10)))
        // Ajouté en pause il y a longtemps, lancé depuis peu.
        assertNull(failureOf(torrent(active = HOUR_S, idle = 100 * HOUR_S)))
    }

    @Test
    fun `retire du tracker est un echec immediat`() {
        listOf("Error: Unregistered torrent", "Error: torrent not registered with this tracker", "Error: Torrent introuvable", "Error: Torrent has been deleted", "Error: Ce torrent n'existe pas")
            .forEach { assertEquals(it, DownloadFailure.REFUSED, failureOf(torrent(active = 60, idle = -1, tracker = it))) }
    }

    @Test
    fun `ni une purge ni une panne ni une pause ne sont un echec`() {
        assertNull(failureOf(torrent(wasComplete = true)))
        assertNull(failureOf(torrent(progress = 100f, state = "Error")))
        assertNull(failureOf(torrent(state = "Error")))
        assertNull(failureOf(torrent(state = "Paused")))
        assertNull(failureOf(torrent(state = "Queued")))
        assertNull(failureOf(torrent(tracker = "Error: Host not found (authoritative)")))
        assertNull(failureOf(torrent(tracker = "Error: Connection timed out")))
    }

    @Test
    fun `autre version du meme episode seulement, sans perdre au change`() {
        val name = "Serie.S01E04.MULTi.1080p.WEB-A"
        val good = release("Serie S01E04 FRENCH 720p WEB-B", tmdb = "7")
        val found = listOf(
            release(name, tmdb = "7"), good,
            release("Serie.S01E05.MULTi.1080p.WEB-A"), release("Serie.S01.MULTi.1080p.WEB-A"), release("Autre.Serie.S01E04.MULTi.1080p-A"),
            release("Serie.S01E04.VOSTFR.1080p-C"), release("Serie.S01E04.FRENCH.HDCAM-D"), release("Serie.S01E04.FRENCH.1080p-E", seeders = 0),
            release("Serie.S01E04.FRENCH.1080p-F", tmdb = "8"), release("Serie.S01E04.FRENCH.1080p-G"),
        )
        assertEquals(listOf(good), otherVersions(name, found, listOf(name, "Serie.S01E04.FRENCH.1080p-G.mkv")))
    }

    @Test
    fun `un film garde son annee`() {
        val name = "Runner.2024.MULTi.1080p-A"
        val same = release("Runner.2024.FRENCH.1080p-B").copy(category = 2000)
        val found = listOf(same, release("Runner.2011.FRENCH.1080p-B").copy(category = 2000), release("Runner.INTEGRALE.FRENCH.1080p-B"))
        assertEquals(listOf(same), otherVersions(name, found, listOf(name)))
    }

    @Test
    fun `la fiche suit la version active, pas celle mise en pause`() {
        val old = torrent("Runner.2024.MULTi.1080p-A", state = "Paused", added = 1.0)
        val new = torrent("Runner.2024.FRENCH.1080p-B", progress = 100f, state = "Seeding", added = 2.0)
        assertEquals(new, matchingDownload(listOf(old, new), listOf("Runner"), 2024))
        assertEquals(new, replacementOf(old, listOf(old, new)))
        assertNull(replacementOf(new, listOf(old, new)))
    }

    /** Faux Deluge et faux indexeur : les torrents ajoutés n'avancent jamais. */
    private inner class Fake(private val titles: List<String>) : Dispatcher() {
        val names = linkedMapOf("0" to titles.first())
        val paused = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var searches = 0
        var tracker = "Announce OK"
        var purged = false

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl!!.encodedPath
            if (path.startsWith("/file")) return MockResponse().setBody("d4:infoe")
            if (path == "/api/torznab") {
                searches++
                val items = titles.mapIndexed { i, t -> """<item><title>$t</title><enclosure url="http://${request.headers["Host"]}/file/$i"/><torznab:attr name="seeders" value="${50 - i}"/></item>""" }
                return MockResponse().setBody("""<rss xmlns:torznab="t"><channel>${items.joinToString("")}</channel></rss>""")
            }
            val rpc = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val params = rpc["params"]!!.jsonArray
            val result = when (rpc["method"]!!.jsonPrimitive.content) {
                "core.get_torrents_status" -> names.entries.joinToString(",", "{", "}") { (id, name) ->
                    """"$id":{"name":"$name","progress":0,"state":"${if (id in paused) "Paused" else "Downloading"}","time_added":$id,"total_size":100,
                        "active_time":100000,"time_since_download":-1,"tracker_status":"$tracker","all_time_download":${if (purged) 100 else 0}}"""
                }
                "core.add_torrent_file" -> names.size.toString().let { id ->
                    names[id] = params[0].jsonPrimitive.content.removeSuffix(".torrent")
                    "\"$id\""
                }
                "core.pause_torrent" -> "null".also { paused += params[0].jsonArray[0].jsonPrimitive.content }
                "core.remove_torrent" -> "true".also { removed += "x" }
                else -> "true"
            }
            return MockResponse().setBody("""{"result":$result,"error":null,"id":1}""")
        }
    }

    private val versions = ('A'..'F').map { "Serie.S01E04.MULTi.1080p.WEB-$it" }

    private fun scenario(block: suspend (Fake, AppSettings, () -> OtherVersions, (Long) -> Unit) -> Unit) = runTest {
        MockWebServer().use { server ->
            val fake = Fake(versions)
            server.dispatcher = fake
            val base = server.url("/").toString().removeSuffix("/")
            val settings = AppSettings(indexerUrl = base, indexerApiKey = "k", delugeUrl = base, delugePassword = "p")
            var clock = 0L
            val file = folder.newFile()
            val http = OkHttpClient()
            block(fake, settings, { OtherVersions(TorznabClient(http), DelugeClient(http) { settings }, file) { clock } }, { clock += it * HOUR_S * 1000 })
        }
    }

    @Test
    fun `trois versions au plus, l'ancienne en pause, rien de retire`() = scenario { fake, s, create, advance ->
        create().sent("0", versions[0])
        assertEquals(0, create().replaceFailed(s)) // premier constat
        advance(1)
        assertEquals(0, create().replaceFailed(s)) // trop tôt
        advance(6)
        assertEquals(1, create().replaceFailed(s))
        assertEquals(listOf("0"), fake.paused)
        repeat(10) { advance(6); create().replaceFailed(s) } // chaque fois relu du disque
        assertEquals(versions.take(3), fake.names.values.toList())
        assertEquals(listOf("0", "1"), fake.paused)
        assertTrue(fake.removed.isEmpty())
    }

    @Test
    fun `rien pour un torrent que le suivi n'a pas envoye, ni pour un fichier purge`() = scenario { fake, s, create, advance ->
        repeat(3) { create().replaceFailed(s); advance(6) }
        assertEquals(1, fake.names.size)
        create().sent("0", versions[0])
        fake.purged = true
        repeat(3) { create().replaceFailed(s); advance(6) }
        assertEquals(1, fake.names.size)
        assertEquals(0, fake.searches)
    }

    @Test
    fun `une panne passagere remet le compteur a zero`() = scenario { fake, s, create, advance ->
        create().sent("0", versions[0])
        create().replaceFailed(s); advance(6)
        fake.tracker = "Error: Connection timed out"
        create().replaceFailed(s); advance(6)
        fake.tracker = "Announce OK"
        assertEquals(0, create().replaceFailed(s))
        assertEquals(0, fake.searches)
        advance(6)
        assertEquals(1, create().replaceFailed(s))
    }

    @Test
    fun `une version relancee a la main n'est pas doublee`() = scenario { fake, s, create, advance ->
        create().sent("0", versions[0])
        create().replaceFailed(s); advance(6)
        fake.names["1"] = versions[4]
        assertEquals(0, create().replaceFailed(s))
        assertEquals(2, fake.names.size)
        assertNotNull(create().find(s, torrent(versions[0]), emptyList()))
    }
}
