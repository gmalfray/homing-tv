package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.search.SearchResults
import io.github.gmalfray.homing.data.search.TitleSearch
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleSearchTest {
    /** Serveur unique pour Plex et TMDb ; [tmdb] donne la réponse de TMDb pour chaque recherche. */
    private class Fake(
        private val library: String = "",
        private val plexExact: String = "",
        private val tmdb: Map<String, String> = emptyMap(),
    ) : Dispatcher() {
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val url = request.requestUrl!!
            return MockResponse().setBody(
                when (url.encodedPath) {
                    "/library/sections" -> """{"MediaContainer":{"Directory":[{"key":"1","title":"Films","type":"movie"}]}}"""
                    "/library/sections/1/all" -> """{"MediaContainer":{"Metadata":[$library]}}"""
                    "/hubs/search" -> """{"MediaContainer":{"Hub":[{"type":"movie","Metadata":[$plexExact]}]}}"""
                    "/search/multi" -> {
                        val query = url.queryParameter("query")!!
                        asked += query
                        val body = if (url.queryParameter("page") == "1") tmdb[query].orEmpty() else ""
                        """{"results":[$body]}"""
                    }
                    else -> return MockResponse().setResponseCode(404)
                },
            )
        }
    }

    private suspend fun search(fake: Fake, query: String): List<SearchResults> = MockWebServer().use { server ->
        server.dispatcher = fake
        val base = server.url("/").toString().trimEnd('/')
        val settings = AppSettings(clientId = "c", plexServerUrl = base, plexServerToken = "t", tmdbApiKey = "k")
        val http = OkHttpClient()
        TitleSearch(PlexClient(http) { settings }, TmdbClient(http, base) { settings }).search(query, settings).toList()
    }

    private suspend fun owned(fake: Fake, titles: List<TmdbItem>) = MockWebServer().use { server ->
        server.dispatcher = fake
        val base = server.url("/").toString().trimEnd('/')
        val settings = AppSettings(clientId = "c", plexServerUrl = base, plexServerToken = "t", tmdbApiKey = "k")
        val http = OkHttpClient()
        TitleSearch(PlexClient(http) { settings }, TmdbClient(http, base) { settings }).ownedAmong(titles, settings)
    }

    private fun plex(key: String, title: String, tmdb: Int) =
        """{"ratingKey":"$key","type":"movie","title":"$title","Guid":[{"id":"tmdb://$tmdb"}]}"""

    private fun movie(id: Int, title: String, popularity: Double, original: String = title) =
        """{"id":$id,"media_type":"movie","title":"$title","original_title":"$original","poster_path":"/p.jpg","popularity":$popularity}"""

    @Test
    fun `un titre qui vient de rejoindre la bibliotheque est vu apres une relecture`() = runTest {
        MockWebServer().use { server ->
            val base = server.url("/").toString().trimEnd('/')
            val settings = AppSettings(clientId = "c", plexServerUrl = base, plexServerToken = "t", tmdbApiKey = "k")
            val http = OkHttpClient()
            val search = TitleSearch(PlexClient(http) { settings }, TmdbClient(http, base) { settings })
            val wanted = listOf(TmdbItem(id = 10, title = "Le Chat chapeauté", mediaType = "movie"))

            server.dispatcher = Fake(library = plex("2", "Le Chat du rabbin", 11))
            assertEquals(0, search.ownedAmong(wanted, settings)?.size)
            server.dispatcher = Fake(library = plex("2", "Le Chat du rabbin", 11) + "," + plex("1", "Le Chat chapeauté", 10))
            assertEquals("lue il y a peu : pas redemandée", 0, search.ownedAmong(wanted, settings)?.size)
            search.reread(settings)
            assertEquals("1", search.ownedAmong(wanted, settings)?.values?.single()?.ratingKey)
        }
    }

    @Test
    fun `le chat chap pote trouve Le Chat chapeaute dans la bibliotheque et sur TMDb`() = runTest {
        val fake = Fake(
            library = plex("1", "Le Chat chapeauté", 10) + "," + plex("2", "Le Chat du rabbin", 11),
            tmdb = mapOf("le chat" to movie(11, "Le Chat du rabbin", 90.0) + "," + movie(10, "Le Chat chapeauté", 20.0)),
        )
        val last = search(fake, "le chat chap pote").last()
        assertTrue(last.done)
        assertEquals(listOf("1"), last.library.map { it.ratingKey })
        assertEquals(listOf(10), last.tmdb!!.map { it.id })
    }

    @Test
    fun `billy trouve aussi Billie, sans perdre les autres Billy`() = runTest {
        val fake = Fake(
            library = plex("1", "Billie", 10),
            tmdb = mapOf(
                "billy" to movie(20, "Billy Elliot", 80.0) + "," + movie(21, "Billy", 5.0),
                "billie" to movie(10, "Billie", 9.0),
            ),
        )
        val last = search(fake, "billy").last()
        assertEquals(listOf("1"), last.library.map { it.ratingKey })
        assertEquals(listOf(20, 10, 21), last.tmdb!!.map { it.id })
        // Des titres correspondent déjà : pas de recherches élargies.
        assertTrue(fake.asked.none { it == "bil" })
    }

    @Test
    fun `ce que TMDb trouve par un autre titre est garde, les variantes sans rapport non`() = runTest {
        val fake = Fake(
            tmdb = mapOf(
                "titre etranger" to movie(1, "Tout autre chose", 1.0),
                "titre" to movie(2, "Sans rapport", 99.0),
            ),
        )
        assertEquals(listOf(1), search(fake, "titre etranger").last().tmdb!!.map { it.id })
    }

    @Test
    fun `un titre TMDb deja dans la bibliotheque y est rattache par son identifiant`() = runTest {
        val fake = Fake(library = plex("5", "Cinq", 50), tmdb = mapOf("5" to movie(50, "Cinq", 3.0)))
        assertEquals(listOf("5"), search(fake, "5").last().library.map { it.ratingKey })
    }

    @Test
    fun `un film trouve par un acteur passe apres les titres qui correspondent`() = runTest {
        val fake = Fake(library = plex("1", "Billie", 1), plexExact = plex("7", "Dune", 7) + "," + plex("2", "Billy Elliot", 2))
        assertEquals(listOf("2", "1", "7"), search(fake, "billy").last().library.map { it.ratingKey })
    }

    @Test
    fun `une suite de lettres sans aucun sens ne montre pas ce que Plex prend au hasard`() = runTest {
        val fake = Fake(library = plex("1", "Dune", 1), plexExact = plex("7", "Ted Lasso", 7) + "," + plex("8", "Avatar", 8))
        search(fake, "zzzzqq").forEach { assertEquals(emptyList<String>(), it.library.map { item -> item.ratingKey }) }
    }

    @Test
    fun `un film trouve par son seul acteur reste`() = runTest {
        val byActor = """{"ratingKey":"7","type":"movie","title":"Dune","reasonTitle":"Timothée Chalamet"}"""
        assertEquals(listOf("7"), search(Fake(plexExact = byActor), "chalamet").last().library.map { it.ratingKey })
    }

    @Test
    fun `Plex en panne est dit, et ce qu'on possede reste connu`() = runTest {
        MockWebServer().use { server ->
            val base = server.url("/").toString().trimEnd('/')
            val settings = AppSettings(clientId = "c", plexServerUrl = base, plexServerToken = "t", tmdbApiKey = "k")
            val http = OkHttpClient()
            val titles = TitleSearch(PlexClient(http) { settings }, TmdbClient(http, base) { settings })
            val normal = Fake(library = plex("1", "Dune", 1), tmdb = mapOf("dune" to movie(1, "Dune", 5.0)))
            val broken = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    if (request.requestUrl!!.encodedPath == "/search/multi") normal.dispatch(request) else MockResponse().setResponseCode(500)
            }
            server.dispatcher = broken
            val unknown = titles.search("dune", settings).toList().last()
            assertTrue(unknown.plexDown)
            assertEquals(null, titles.lastResults("dune", settings))
            server.dispatcher = normal
            titles.prepare(settings)
            server.dispatcher = broken
            val known = titles.search("dune", settings).toList().last()
            assertTrue(known.plexDown)
            assertEquals(listOf("1"), known.library.map { it.ratingKey })
        }
    }

    @Test
    fun `les reponses de Plex restent en tete et sans doublon`() = runTest {
        val fake = Fake(library = plex("1", "Avatar", 1) + "," + plex("2", "Avatars", 2), plexExact = plex("2", "Avatars", 2))
        assertEquals(listOf("2", "1"), search(fake, "avatar").last().library.map { it.ratingKey })
    }

    @Test
    fun `les derniers resultats se reprennent pour la meme recherche seulement`() = runTest {
        MockWebServer().use { server ->
            server.dispatcher = Fake(library = plex("1", "Billie", 1))
            val settings = AppSettings(clientId = "c", plexServerUrl = server.url("/").toString().trimEnd('/'), plexServerToken = "t")
            val http = OkHttpClient()
            val titles = TitleSearch(PlexClient(http) { settings }, TmdbClient(http) { settings })
            assertEquals(null, titles.lastResults("billy", settings))
            val last = titles.search("billy", settings).toList().last()
            assertEquals(last, titles.lastResults("billy", settings))
            assertEquals(null, titles.lastResults("dune", settings))
        }
    }

    @Test
    fun `les nouveautes deja dans la bibliotheque sont reconnues par identifiant, sinon par titre`() = runTest {
        val library = plex("1", "Titre français", 10) + "," + plex("2", "Dune", 11) + """,{"ratingKey":"3","type":"movie","title":"L'Été"}"""
        val titles = listOf(
            TmdbItem(id = 10, title = "Original title", mediaType = "movie"),
            TmdbItem(id = 12, title = "Dune", mediaType = "movie"),
            TmdbItem(id = 13, title = "L'été", mediaType = "movie"),
            TmdbItem(id = 11, name = "Autre série", mediaType = "tv"),
        )
        // « Original title » est dans Plex sous son titre français : c'est bien cette fiche-là qu'il faut ouvrir.
        val owned = owned(Fake(library = library), titles)!!
        assertEquals(mapOf((MediaKind.MOVIE to 10) to "1", (MediaKind.MOVIE to 13) to "3"), owned.mapValues { it.value.ratingKey })
    }

    @Test
    fun `un film mal identifie par Plex est reconnu a son titre et son annee`() = runTest {
        val library = """{"ratingKey":"1","type":"movie","title":"Gourou","year":2025,"Guid":[{"id":"tmdb://99"}]}"""
        val titles = listOf(
            TmdbItem(id = 10, title = "Gourou", mediaType = "movie", releaseDate = "2026-01-28"),
            TmdbItem(id = 11, title = "Gourou", mediaType = "movie", releaseDate = "1998-05-01"),
        )
        assertEquals(setOf(MediaKind.MOVIE to 10), owned(Fake(library = library), titles)!!.keys)
    }

    @Test
    fun `sans reponse de Plex, on ne dit rien de ce qui est possede`() = runTest {
        val titles = listOf(TmdbItem(id = 10, title = "Dune", mediaType = "movie"))
        assertNull(owned(Fake(library = "illisible"), titles))
    }
}
