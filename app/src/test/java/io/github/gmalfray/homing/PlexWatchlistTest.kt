package io.github.gmalfray.homing

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexWatchlistClient
import io.github.gmalfray.homing.data.watchlist.WatchlistStore
import io.github.gmalfray.homing.data.watchlist.WatchlistTitle
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlexWatchlistTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val calls = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var down = false
    private var token = "compte"

    private fun item(id: String, title: String, year: Int, tmdb: Int? = null) =
        """{"ratingKey":"$id","type":"movie","title":"$title","year":$year,"thumb":"https://image.tmdb.org/t/p/original/$id.jpg"""" +
            (tmdb?.let { ""","Guid":[{"id":"imdb://tt1"},{"id":"tmdb://$it"}]""" } ?: "") + "}"

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                calls += "${request.method} ${url.encodedPath}" + (url.queryParameter("ratingKey")?.let { " $it" } ?: "")
                if (down) return MockResponse().setResponseCode(503)
                if (request.getHeader("X-Plex-Token") != "compte") return MockResponse().setResponseCode(401)
                val body = when (url.encodedPath) {
                    "/library/sections/watchlist/all" ->
                        if (url.queryParameter("X-Plex-Container-Start") == "0") """{"MediaContainer":{"totalSize":2,"Metadata":[${item("a", "Dune", 2021)}]}}"""
                        else """{"MediaContainer":{"totalSize":2,"Metadata":[${item("b", "Alien", 1979)}]}}"""
                    "/library/search" ->
                        """{"MediaContainer":{"SearchResults":[{"id":"external","SearchResult":[{"Metadata":${item("x", "Heat", 1986)}},{"Metadata":${item("c", "Heat", 1995)}}]}]}}"""
                    "/library/metadata/a" -> """{"MediaContainer":{"Metadata":[${item("a", "Dune", 2021, 438631)}]}}"""
                    "/library/metadata/b" -> """{"MediaContainer":{"Metadata":[${item("b", "Alien", 1979, 348)}]}}"""
                    "/library/metadata/c" -> """{"MediaContainer":{"Metadata":[${item("c", "Heat", 1995, 949)}]}}"""
                    "/library/metadata/x" -> """{"MediaContainer":{"Metadata":[${item("x", "Heat", 1986, 1)}]}}"""
                    else -> ""
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun client() = PlexWatchlistClient(OkHttpClient(), server.url("/").toString().trimEnd('/')) {
        AppSettings(plexAccountToken = token, plexServerToken = "serveur")
    }

    private fun store() = WatchlistStore(PreferenceDataStoreFactory.create { File(folder.root, "w.preferences_pb") }, client())

    private fun writes() = calls.filter { it.startsWith("PUT") }

    @Test fun `la liste est lue page par page avec le jeton du compte, sans rien ecrire`() = runBlocking {
        val store = store()
        assertNull(store.flow.first())
        assertTrue(store.refresh().isSuccess)
        val list = store.flow.first()!!
        assertEquals(listOf("a", "b"), list.map { it.id })
        assertEquals(listOf(438631, 348), list.map { it.tmdbId })
        assertEquals("https://image.tmdb.org/t/p/w500/a.jpg", list.first().poster)
        assertTrue(writes().isEmpty())
    }

    @Test fun `un titre TMDb est ajoute par son identifiant, pas par homonymie`() = runBlocking {
        val store = store()
        store.refresh()
        val heat = WatchlistTitle("movie", listOf("Heat"), 1995, tmdbId = 949)
        assertTrue(store.set(heat, wanted = true).isSuccess)
        assertTrue(store.set(heat, wanted = true).isSuccess)
        assertEquals(listOf("PUT /actions/addToWatchlist c"), writes())
        assertEquals(listOf("c", "a", "b"), store.flow.first()!!.map { it.id })
        assertTrue(store.set(heat.copy(tmdbId = 12345), wanted = true).isFailure)
        assertEquals(1, writes().size)
    }

    @Test fun `le retrait vise le bon titre et ne cherche pas un titre absent`() = runBlocking {
        val store = store()
        store.refresh()
        assertTrue(store.set(WatchlistTitle("movie", listOf("Alien"), 1979, tmdbId = 348), wanted = false).isSuccess)
        assertTrue(store.set(WatchlistTitle("show", listOf("Dune"), tmdbId = 438631), wanted = false).isSuccess)
        assertEquals(listOf("PUT /actions/removeFromWatchlist b"), writes())
        assertEquals(listOf("a"), store.flow.first()!!.map { it.id })
    }

    @Test fun `plex en panne garde la derniere liste et n'annonce pas un ajout`() = runBlocking {
        val store = store()
        store.refresh()
        down = true
        assertTrue(store.refresh().isFailure)
        assertTrue(store.set(WatchlistTitle("movie", listOf("Heat"), 1995, tmdbId = 949), wanted = true).isFailure)
        assertEquals(listOf("a", "b"), store.flow.first()!!.map { it.id })
    }

    @Test fun `sans compte relie, rien n'est demande a Plex`() = runBlocking {
        token = ""
        assertTrue(store().refresh().isFailure)
        assertTrue(calls.isEmpty())
    }

    @Test fun `identifiant de catalogue lu dans le guid`() {
        assertEquals("5d77", WatchlistTitle.plexIdOf("plex://movie/5d77"))
        assertNull(WatchlistTitle.plexIdOf("com.plexapp.agents.imdb://tt0111161?lang=fr"))
        assertNull(WatchlistTitle.plexIdOf(null))
    }
}
