package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.plex.parseServerId
import io.github.gmalfray.homing.data.tracking.SharedTitle
import io.github.gmalfray.homing.data.tracking.Taken
import io.github.gmalfray.homing.data.tracking.TrackingApi
import io.github.gmalfray.homing.data.tracking.downloadTarget
import io.github.gmalfray.homing.ui.shortTakenLabel
import io.github.gmalfray.homing.ui.takenMessage
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SharedListsTest {
    private fun MockWebServer.base() = url("/").toString().trimEnd('/')
    private fun reply(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    /** Compte qui héberge son propre service : le partage doit quand même passer par celui par défaut. */
    private fun settings(server: MockWebServer) = AppSettings(
        plexAccountId = "42", plexAccountToken = "jeton-plex", clientId = "tv-1",
        trackingUrl = "https://service-personnel.test", trackingSession = "${server.base()}|plex:42|s1",
    )

    private fun api(server: MockWebServer) = TrackingApi(OkHttpClient(), common = { it.copy(trackingUrl = server.base()) })

    @Test
    fun `les listes se lisent sur le service par defaut`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"hidden":false,"others":[{"name":"Marie","avatar":null,"active":true,"titles":[{"key":"tmdb:9","title":"Dark","poster":null,"addedAt":5}]}],"handled":{"tmdb:9":"Marie","movie:7":null}}"""))
            val view = api(server).sharedView(settings(server), "abcdef12")
            assertEquals("/v2/shared/abcdef12", server.takeRequest().path)
            assertEquals("Dark", view.others.single().titles.single().title)
            assertTrue("movie:7" in view.handled)
            assertNull(view.handled["movie:7"])
        }
    }

    @Test
    fun `seul l'appareil qui telecharge publie comme pilote`() = runTest {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(reply("""{"hidden":false,"others":[],"handled":{}}""")) }
            val titles = listOf(SharedTitle("movie:7", "Film", addedAt = 3))
            api(server).publishList(settings(server), "abcdef12", titles, "empreinte")
            api(server).publishList(settings(server), "abcdef12", titles, null)
            assertEquals("""{"titles":[{"key":"movie:7","title":"Film","addedAt":3}],"pilot":true,"target":"empreinte"}""", server.takeRequest().body.readUtf8())
            assertEquals("""{"titles":[{"key":"movie:7","title":"Film","addedAt":3}],"pilot":false}""", server.takeRequest().body.readUtf8())
        }
    }

    @Test
    fun `titre pris, liste privee et preuve d'acces`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"taken":true,"by":null}"""))
            server.enqueue(reply("""{"hidden":true}"""))
            server.enqueue(reply("""{"ok":true}"""))
            server.enqueue(reply("""{"error":"x"}""", 403))
            val api = api(server)
            assertEquals(Taken(true, null), api.titleTaken(settings(server), "abcdef12", "movie:7"))
            api.setListHidden(settings(server), true)
            api.joinServer(settings(server), "abcdef12")
            assertEquals("/v2/shared/abcdef12/titles/movie:7", server.takeRequest().path)
            assertEquals("""{"hidden":true}""", server.takeRequest().body.readUtf8())
            val join = server.takeRequest()
            assertEquals("/v2/shared/abcdef12/join", join.path)
            assertEquals("""{"plexToken":"jeton-plex","clientId":"tv-1"}""", join.body.readUtf8())
            try {
                api.sharedView(settings(server), "abcdef12")
                fail("403 attendu")
            } catch (e: HttpException) {
                assertEquals(403, e.code)
            }
        }
    }

    @Test
    fun `une liste privee ne donne pas de nom`() {
        assertEquals("Déjà pris", Taken(true, null).label)
        assertEquals("Déjà pris par Marie", Taken(true, "Marie").label)
        assertNull(Taken().label)
        assertEquals("Pris par Marie", shortTakenLabel(Taken(true, "Marie")))
        assertEquals("Déjà pris", shortTakenLabel(Taken(true, "Marie-Antoinette")))
        assertEquals("Déjà pris", shortTakenLabel(Taken(true, null)))
        assertEquals("Quelqu'un de ton serveur Plex a déjà ce titre en téléchargement auto. Il arrivera pour tout le monde.", takenMessage(Taken(true, null)))
    }

    @Test
    fun `meme Deluge, meme empreinte, sans son adresse`() {
        val target = downloadTarget("abcdef12", "https://Deluge.test/")
        assertEquals(target, downloadTarget("abcdef12", " http://deluge.test"))
        assertNotEquals(target, downloadTarget("abcdef12", "https://autre.test"))
        assertNotEquals(target, downloadTarget("abcdef13", "https://deluge.test"))
        assertFalse(target.contains("deluge"))
    }

    @Test
    fun `identifiant du serveur Plex`() {
        assertEquals("abcdef12", parseServerId("""{"MediaContainer":{"size":0,"claimed":true,"machineIdentifier":"abcdef12","version":"1.4"}}"""))
    }
}
