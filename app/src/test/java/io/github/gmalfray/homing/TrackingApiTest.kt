package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.RemoteConfigServer
import io.github.gmalfray.homing.data.tmdb.TmdbReview
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.data.tracking.TrackingApi
import io.github.gmalfray.homing.ui.with
import io.github.gmalfray.homing.ui.withoutEmphasis
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TrackingApiTest {
    private fun connected(server: MockWebServer, session: String? = "s1") = AppSettings(
        plexAccountId = "42", plexAccountName = "Alice", plexAccountToken = "jeton-plex", clientId = "tv-1",
        trackingUrl = server.base(),
        trackingSession = session?.let { "${server.base()}|plex:42|$it" }.orEmpty(),
    )

    private fun MockWebServer.base() = url("/").toString().trimEnd('/')

    private var saved: String? = null
    private fun api() = TrackingApi(OkHttpClient()) { saved = it }

    private fun reply(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    @Test
    fun `list lit les series avec la session gardee`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"shows":[{"key":"tmdb:1399","title":"Le Trône de Fer","owner":"plex:42","known":["S01E01"],"baselinePending":false}]}"""))
            val shows = api().list(connected(server))
            assertEquals(setOf("S01E01"), shows.single().known)
            val request = server.takeRequest()
            assertEquals("/v2/shows", request.path)
            assertEquals("Bearer s1", request.getHeader("Authorization"))
        }
    }

    @Test
    fun `un avis par demande, chacun remplace le sien`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"translations":["Très bon film"]}"""))
            val french = api().translate(connected(server), "Great film")
            assertEquals("Très bon film", french)
            assertEquals("""{"texts":["Great film"]}""", server.takeRequest().body.readUtf8())
            val reviews = listOf(TmdbReview(id = "a", content = "Great film"), TmdbReview(id = "b", content = "Bad film"))
            assertEquals(listOf("Très bon film", "Bad film"), reviews.with(reviews[0].copy(content = french)).map { it.content })
        }
    }

    @Test
    fun `tous les avis d'une fiche partent en une demande, un avis non traduit reste entier`() = runTest {
        MockWebServer().use { server ->
            val long = "Long review. ".repeat(200)
            server.enqueue(reply("""{"translations":["Très bon film","${long.take(1600)}"]}"""))
            val french = api().translateAll(connected(server), listOf("Great film", long))
            assertEquals(1, server.requestCount)
            assertEquals("Très bon film", french[0])
            assertEquals("rendu tel qu'envoyé : le texte d'origine, pas sa version coupée", long, french[1])
        }
    }

    @Test
    fun `les asterisques autour d'un titre sont retires`() {
        assertEquals("Mieux qu'Insomnia, **** ou 3 * 2 * 1", "Mieux qu'*Insomnia*, **** ou 3 * 2 * 1".withoutEmphasis())
        assertEquals("Lent et vide", "**Lent et vide**".withoutEmphasis())
    }

    @Test
    fun `sans session, le jeton Plex en ouvre une, gardee ensuite`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"account":"plex:42","token":"s2"}"""))
            repeat(2) { server.enqueue(reply("""{"shows":[]}""")) }
            val api = api()
            val settings = connected(server, null)
            api.list(settings)
            api.list(settings)
            val login = server.takeRequest()
            assertEquals("/v2/session", login.path)
            assertEquals("""{"plexToken":"jeton-plex","clientId":"tv-1"}""", login.body.readUtf8())
            repeat(2) {
                val request = server.takeRequest()
                assertEquals("Bearer s2", request.getHeader("Authorization"))
                assertFalse(request.headers.toString().contains("jeton-plex"))
            }
            assertEquals("${server.base()}|plex:42|s2", saved)
        }
    }

    @Test
    fun `la session d'un autre compte ne sert pas`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"account":"plex:42","token":"s2"}"""))
            server.enqueue(reply("""{"shows":[]}"""))
            api().list(connected(server, null).copy(trackingSession = "${server.base()}|plex:7|autre"))
            assertEquals("/v2/session", server.takeRequest().path)
            assertEquals("Bearer s2", server.takeRequest().getHeader("Authorization"))
        }
    }

    @Test
    fun `une session expiree est rouverte une seule fois`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("{}", 401))
            server.enqueue(reply("""{"account":"plex:42","token":"s2"}"""))
            server.enqueue(reply("{}", 401))
            try {
                api().list(connected(server))
                fail("401 attendu")
            } catch (e: HttpException) {
                assertEquals(401, e.code)
            }
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun `des appels simultanes n'ouvrent qu'une session`() = runTest {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    if (request.path == "/v2/session") reply("""{"account":"plex:42","token":"s2"}""") else reply("""{"shows":[]}""")
            }
            val api = api()
            List(5) { async { api.list(connected(server, null)) } }.awaitAll()
            assertEquals(6, server.requestCount)
        }
    }

    @Test
    fun `follow envoie le titre sur la cle encodee, sans compte`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"show":{"key":"tmdb:1399","title":"GoT","owner":"plex:42"}}"""))
            api().follow(connected(server), TrackedShow(key = "tmdb:1399", title = "GoT", tmdbId = 1399, tmdbPoster = "/p.jpg"))
            val request = server.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/v2/shows/tmdb:1399", request.path)
            assertEquals("""{"title":"GoT","tmdbId":1399,"poster":"/p.jpg"}""", request.body.readUtf8())
        }
    }

    @Test
    fun `reportState poste l'etat sur la route state`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"show":{"key":"tmdb:1399","title":"GoT"}}"""))
            api().reportState(connected(server), "tmdb:1399", known = setOf("S01E02"), baselinePending = false, message = "à jour")
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/v2/shows/tmdb:1399/state", request.path)
            assertEquals("""{"known":["S01E02"],"baselinePending":false,"message":"à jour"}""", request.body.readUtf8())
        }
    }

    @Test
    fun `unfollow encode la cle a espace`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"ok":true}"""))
            api().unfollow(connected(server), "title:the americans")
            val request = server.takeRequest()
            assertEquals("DELETE", request.method)
            assertEquals("/v2/shows/title:the%20americans", request.path)
        }
    }

    @Test
    fun `appareil pilote, lecture, declaration et retrait`() = runTest {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(reply("""{"downloader":{"account":"plex:42","deviceId":"tv-1","deviceLabel":"Freebox Player"}}""")) }
            server.enqueue(reply("""{"ok":true}"""))
            val api = api()
            assertEquals("Freebox Player", api.downloader(connected(server))?.deviceLabel)
            api.registerDownloader(connected(server), "tv-1", "Freebox Player")
            api.clearDownloader(connected(server), "tv-1")
            assertEquals("/v2/downloader", server.takeRequest().path)
            assertEquals("""{"deviceId":"tv-1","deviceLabel":"Freebox Player"}""", server.takeRequest().body.readUtf8())
            val removal = server.takeRequest()
            assertEquals("DELETE", removal.method)
            assertTrue(removal.body.readUtf8().contains("tv-1"))
        }
    }

    @Test
    fun `la session d'un autre service n'y est pas envoyee`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"account":"plex:42","token":"s2"}"""))
            server.enqueue(reply("""{"shows":[]}"""))
            api().list(connected(server, null).copy(trackingSession = "https://autre.test|plex:42|s1"))
            assertEquals("/v2/session", server.takeRequest().path)
            assertEquals("Bearer s2", server.takeRequest().getHeader("Authorization"))
            // Les deux sessions restent, pour ne pas se reconnecter à chaque démarrage.
            assertEquals("${server.base()}|plex:42|s2\nhttps://autre.test|plex:42|s1", saved)
        }
    }

    @Test
    fun `adresse de service, https ajoute et http refuse`() {
        assertEquals("https://suivi.test", RemoteConfigServer.serviceAddress(" suivi.test/ "))
        assertEquals(null, RemoteConfigServer.serviceAddress("http://192.168.1.20:8787"))
        assertEquals(null, RemoteConfigServer.serviceAddress("http://suivi.test"))
        assertEquals(null, RemoteConfigServer.serviceAddress("pas une adresse"))
    }
}
