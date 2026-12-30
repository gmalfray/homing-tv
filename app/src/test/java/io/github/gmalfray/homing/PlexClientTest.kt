package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexAuth
import io.github.gmalfray.homing.data.plex.PlexClient
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexClientTest {
    private fun settings(server: MockWebServer) = AppSettings(
        clientId = "client-1", plexServerUrl = server.url("/").toString().trimEnd('/'), plexServerToken = "tok",
    )

    @Test
    fun `ne garde que les bibliotheques de films et de series`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"size":3,"Directory":[
                {"key":"1","title":"Films","type":"movie","agent":"x"},
                {"key":"2","title":"Musique","type":"artist"},
                {"key":"3","title":"Séries","type":"show"}]}}"""))
            val s = settings(server)
            val libraries = PlexClient(OkHttpClient()) { s }.libraries()
            assertEquals(listOf("Films", "Séries"), libraries.map { it.title })
            val request = server.takeRequest()
            assertEquals("/library/sections", request.path)
            assertEquals("tok", request.getHeader("X-Plex-Token"))
            assertEquals("client-1", request.getHeader("X-Plex-Client-Identifier"))
            assertEquals("application/json", request.getHeader("Accept"))
        }
    }

    @Test
    fun `un episode au hasard, hors speciaux et sans repasser les derniers`() = runTest {
        MockWebServer().use { server ->
            val body = """{"MediaContainer":{"Metadata":[
                {"ratingKey":"1","type":"episode","parentIndex":0},{"ratingKey":"2","type":"episode","parentIndex":1},{"ratingKey":"3","type":"episode","parentIndex":2}]}}"""
            repeat(3) { server.enqueue(MockResponse().setBody(body)) }
            val s = settings(server)
            val client = PlexClient(OkHttpClient()) { s }
            assertTrue(client.randomEpisode("9")?.ratingKey in setOf("2", "3"))
            assertEquals("3", client.randomEpisode("9", linkedSetOf("2"))?.ratingKey)
            assertEquals("tous passés : on recommence, sauf par le dernier", "2", client.randomEpisode("9", linkedSetOf("2", "3"))?.ratingKey)
        }
    }

    @Test
    fun `un retrait refuse de Continuer a regarder n'efface pas la progression`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            val s = settings(server)
            val result = runCatching { PlexClient(OkHttpClient()) { s }.removeFromContinueWatching("7") }
            assertTrue(result.isFailure)
            assertEquals("aucun « marquer non vu » derrière", 1, server.requestCount)
            assertEquals("/actions/removeFromContinueWatching?ratingKey=7", server.takeRequest().path)
        }
    }

    @Test
    fun `la recherche ignore les acteurs et les episodes`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"Hub":[
                {"type":"movie","title":"Films","Metadata":[{"ratingKey":"10","type":"movie","title":"Un film","year":2020,"duration":6720000,"viewOffset":3360000}]},
                {"type":"actor","title":"Acteurs","Metadata":[{"ratingKey":"99","type":"actor","title":"Quelqu'un"}]},
                {"type":"show","title":"Séries","Metadata":[{"ratingKey":"20","type":"show","title":"Une série","leafCount":8}]},
                {"type":"episode","title":"Épisodes"}]}}"""))
            val s = settings(server)
            val results = PlexClient(OkHttpClient()) { s }.search("un")
            assertEquals(listOf("10", "20"), results.map { it.ratingKey })
            assertEquals(0.5f, results[0].progress)
            assertEquals("2020", results[0].subtitle)
            assertNull(results[1].progress)
            assertEquals("un", server.takeRequest().requestUrl!!.queryParameter("query"))
        }
    }

    @Test
    fun `un episode se presente sous le titre et l'affiche de sa serie`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"Metadata":[{"ratingKey":"31","type":"episode","title":"Pilote",
                "grandparentTitle":"Une série","parentIndex":1,"index":2,"thumb":"/e.jpg","grandparentThumb":"/s.jpg","grandparentArt":"/a.jpg",
                "Media":[{"videoResolution":"1080","Part":[{"key":"/library/parts/5/file.mkv","size":123}]}]}]}}"""))
            val s = settings(server)
            val episode = PlexClient(OkHttpClient()) { s }.metadata("31")
            assertEquals("Une série", episode.displayTitle)
            assertEquals("S1 · E2 · Pilote", episode.subtitle)
            assertEquals("/s.jpg", episode.posterPath)
            assertEquals("/a.jpg", episode.backdropPath)
            assertTrue(episode.isPlayable)

            val direct = PlexClient.directPlayUrl(s, episode)!!.toHttpUrl()
            assertEquals("/library/parts/5/file.mkv", direct.encodedPath)
            assertEquals("tok", direct.queryParameter("X-Plex-Token"))

            val image = PlexClient.imageUrl(s, episode.posterPath, 300, 450)!!.toHttpUrl()
            assertEquals("/photo/:/transcode", image.encodedPath)
            assertEquals("/s.jpg", image.queryParameter("url"))

            val transcode = PlexClient.transcodeUrl(s, episode, "sess").toHttpUrl()
            assertEquals("/library/metadata/31", transcode.queryParameter("path"))
            assertEquals("hls", transcode.queryParameter("protocol"))
        }
    }

    @Test
    fun `la position de lecture est envoyee au serveur`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(""))
            val s = settings(server)
            val item = io.github.gmalfray.homing.data.plex.PlexItem(ratingKey = "31")
            PlexClient(OkHttpClient()) { s }.reportTimeline(item, "paused", 61_000, 120_000)
            val url = server.takeRequest().requestUrl!!
            assertEquals("/:/timeline", url.encodedPath)
            assertEquals("31", url.queryParameter("ratingKey"))
            assertEquals("paused", url.queryParameter("state"))
            assertEquals("61000", url.queryParameter("time"))
        }
    }

    @Test
    fun `liaison par code puis decouverte du serveur joignable`() = runTest {
        MockWebServer().use { plexTv ->
            MockWebServer().use { media ->
                val auth = PlexAuth(OkHttpClient(), plexTv.url("/").toString().trimEnd('/'))
                plexTv.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":77,"code":"AB12","authToken":null}"""))
                plexTv.enqueue(MockResponse().setBody("""{"id":77,"code":"AB12","authToken":null}"""))
                plexTv.enqueue(MockResponse().setBody("""{"id":77,"code":"AB12","authToken":"account-token"}"""))
                val pin = auth.createPin("client-1")
                assertEquals("AB12", pin.code)
                assertNull(auth.pollPin(pin.id, "client-1"))
                assertEquals("account-token", auth.pollPin(pin.id, "client-1"))
                assertEquals("POST", plexTv.takeRequest().method)
                assertEquals("/api/v2/pins/77", plexTv.takeRequest().path)
                plexTv.takeRequest()

                val dead = MockWebServer().apply { start(); shutdown() }
                plexTv.enqueue(MockResponse().setBody("""[
                    {"name":"Lecteur salon","provides":"player","accessToken":"p","connections":[]},
                    {"name":"Seedbox","provides":"server","accessToken":"server-token","connections":[
                        {"uri":"${dead.url("/")}","local":false,"relay":false},
                        {"uri":"${media.url("/")}","local":false,"relay":true}]}]"""))
                val servers = auth.servers("account-token", "client-1")
                assertEquals(listOf("Seedbox"), servers.map { it.name })
                assertEquals("account-token", plexTv.takeRequest().getHeader("X-Plex-Token"))

                media.enqueue(MockResponse().setBody("{}"))
                // L'adresse directe ne répond pas : on retombe sur la suivante.
                assertEquals(media.url("/").toString().trimEnd('/'), auth.reachableUrl(servers[0], "client-1"))
                val probe = media.takeRequest()
                assertEquals("/identity", probe.path)
                assertEquals("server-token", probe.getHeader("X-Plex-Token"))
            }
        }
    }

    @Test
    fun `une meme liste demandee coup sur coup ne part qu'une fois, et une ecriture l'oublie`() = runTest {
        MockWebServer().use { server ->
            val deck = """{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"movie","title":"A"}]}}"""
            repeat(3) { server.enqueue(MockResponse().setBody(deck)) }
            val s = settings(server)
            var now = 1_000_000L
            val client = PlexClient(OkHttpClient(), { now }) { s }
            client.onDeck()
            client.onDeck()
            assertEquals("gardée quelques secondes", 1, server.requestCount)
            client.markWatched("1")
            client.onDeck()
            assertEquals("un « vu » change la rangée : elle est redemandée", 3, server.requestCount)
            server.enqueue(MockResponse().setBody(deck))
            now += PlexClient.LIST_MEMO_MS
            client.onDeck()
            assertEquals("passé le délai, elle est redemandée", 4, server.requestCount)
        }
    }

    @Test
    fun `deux demandes identiques en meme temps n'en font qu'une`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"MediaContainer":{"Metadata":[]}}""").setBodyDelay(200, java.util.concurrent.TimeUnit.MILLISECONDS))
            val s = settings(server)
            val client = PlexClient(OkHttpClient()) { s }
            kotlinx.coroutines.coroutineScope {
                val a = async(kotlinx.coroutines.Dispatchers.IO) { client.onDeck() }
                val b = async(kotlinx.coroutines.Dispatchers.IO) { client.onDeck() }
                a.await(); b.await()
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `une fiche est toujours redemandee, sa progression doit etre celle du moment`() = runTest {
        MockWebServer().use { server ->
            val item = """{"MediaContainer":{"Metadata":[{"ratingKey":"5","type":"movie","title":"A"}]}}"""
            repeat(2) { server.enqueue(MockResponse().setBody(item)) }
            val s = settings(server)
            val client = PlexClient(OkHttpClient()) { s }
            client.metadata("5")
            client.metadata("5")
            assertEquals(2, server.requestCount)
        }
    }
}
