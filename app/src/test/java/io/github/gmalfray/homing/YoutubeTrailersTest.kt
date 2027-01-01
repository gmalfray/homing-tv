package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.Trailer
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.YoutubeTrailers
import io.github.gmalfray.homing.data.tmdb.YoutubeVideo
import io.github.gmalfray.homing.data.tmdb.rankFrenchTrailers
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

class YoutubeTrailersTest {
    private fun kept(title: String, year: Int?, vararg names: String, seconds: Int? = 140): List<String> =
        rankFrenchTrailers(names.map { YoutubeVideo(it, it, seconds) }, title, year).map { it.title }

    private fun renderer(id: String, title: String, length: String = "2:21", channel: String = "Quelqu'un") =
        """{"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"lengthText":{"simpleText":"$length"},"ownerText":{"runs":[{"text":"$channel"}]}}}"""

    private fun search(vararg renderers: String) = MockResponse().setBody(
        """{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[${renderers.joinToString(",")}]}}]}}}""",
    )

    @Test
    fun `la VF passe devant et la version originale est ecartee`() {
        assertEquals(
            listOf("LE CHAT CHAPEAUTÉ Bande Annonce VF (2026)", "Le Chat Chapeauté - Bande-annonce officielle"),
            kept(
                "Le Chat chapeauté", 2026,
                "The Cat in the Hat | Official Trailer",
                "Le Chat Chapeauté - Bande-annonce officielle",
                "Le Chat Chapeauté Bande-annonce VOSTFR",
                "Le Chat Chapeauté | Official Trailer",
                "LE CHAT CHAPEAUTÉ Bande Annonce VF (2026)",
            ),
        )
    }

    @Test
    fun `une suite ou un remake n'est pas le film demande`() {
        assertEquals(
            listOf("Le Chat Potté - Bande annonce 2 VF"),
            kept("Le Chat potté", 2011, "Le Chat Potté 2 Bande Annonce VF", "Le Chat Potté - Bande annonce 2 VF"),
        )
        assertEquals(
            listOf("LE CHAT POTTÉ 2 : LA DERNIÈRE QUÊTE Bande Annonce VF (2022)"),
            kept("Le Chat potté 2 : La Dernière Quête", 2022, "LE CHAT POTTÉ 2 : LA DERNIÈRE QUÊTE Bande Annonce VF (2022)"),
        )
        // Une date de sortie en chiffres n'est pas un numéro de suite.
        assertEquals(1, kept("L'Odyssée", 2026, "L'ODYSSÉE | Bande-annonce officielle VF [Au cinéma le 15.07.26]").size)
        assertTrue(kept("Le Roi Lion", 1994, "LE ROI LION Bande Annonce VF (2019)").isEmpty())
    }

    @Test
    fun `un film dont le nom contient le titre demande est ecarte`() {
        assertEquals(
            listOf("Bande annonce VF du film Billie"),
            kept("Billie", 2020, "Billie, à la croisée des mondes | Bande-annonce VF", "Miss Billie Bande annonce VF", "Bande annonce VF du film Billie"),
        )
    }

    @Test
    fun `reactions et videos trop longues sont ecartees`() {
        assertTrue(kept("Matrix", 1999, "Matrix Bande annonce VF : ma réaction").isEmpty())
        assertTrue(kept("Matrix", 1999, "Matrix Bande annonce VF", seconds = 900).isEmpty())
        assertTrue(kept("Matrix", 1999, "Matrix Bande annonce VF", seconds = null).isEmpty())
    }

    @Test
    fun `sans VF sur TMDb on la cherche sur YouTube, une seule fois`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"key":"EN","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"en"}]}"""))
            server.enqueue(MockResponse().setBody("""{"id":7,"title":"Le Chat chapeauté","release_date":"2026-11-06"}"""))
            server.enqueue(search(renderer("BLOQUEE", "Le Chat Chapeauté Bande Annonce VF"), renderer("BONNE", "Le Chat Chapeauté Bande Annonce VF 2026")))
            // oEmbed refuse la première (lecture hors YouTube interdite), accepte la seconde.
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setBody("{}"))
            val base = server.url("/").toString().trimEnd('/')
            val client = TmdbClient(OkHttpClient(), base, YoutubeTrailers(OkHttpClient(), base)) { AppSettings(tmdbApiKey = "k") }

            assertEquals("BONNE", client.trailer(MediaKind.MOVIE, 7)?.key)
            assertEquals("BONNE", client.trailer(MediaKind.MOVIE, 7)?.key)
            assertEquals(5, server.requestCount)
            repeat(2) { server.takeRequest() }
            val request = server.takeRequest()
            assertEquals("/youtubei/v1/search", request.requestUrl!!.encodedPath)
            assertTrue(request.body.readUtf8().contains("Le Chat chapeauté 2026 bande annonce VF"))
        }
    }

    /** Répond aux recherches selon le filtre HD, accepte toute lecture intégrée sauf [refused]. */
    private fun serve(server: MockWebServer, tmdb: String, hd: MockResponse, any: MockResponse, refused: String? = null) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl!!.encodedPath) {
                "/movie/771/videos" -> MockResponse().setBody("""{"results":[$tmdb]}""")
                "/movie/771" -> MockResponse().setBody("""{"id":771,"title":"Maman, j'ai raté l'avion !","release_date":"1990-11-16"}""")
                "/youtubei/v1/search" -> if ("EgIgAQ==" in request.body.readUtf8()) hd else any
                else -> MockResponse().setResponseCode(if (refused != null && request.path!!.contains(refused)) 401 else 200).setBody("{}")
            }
        }
    }

    private fun client(server: MockWebServer): TmdbClient {
        val base = server.url("/").toString().trimEnd('/')
        return TmdbClient(OkHttpClient(), base, YoutubeTrailers(OkHttpClient(), base)) { AppSettings(tmdbApiKey = "k") }
    }

    private val blurry = renderer("FLOUE", "Maman, j'ai raté l'avion (1990) | Bande-annonce VF", "0:32")
    private val extract = renderer("EXTRAIT", "Maman, j'ai raté l'avion - La Bande Annonce VF", "2:06")
    private val restored = renderer("NETTE", "Maman, j'ai raté l'avion ! (1990) Bande annonce en VF (restaurée)", "0:32")

    @Test
    fun `la bande-annonce HD est choisie, en une seule recherche`() = runTest {
        MockWebServer().use { server ->
            serve(server, tmdb = "", hd = search(extract, restored), any = search(blurry, extract))
            assertEquals("NETTE", client(server).trailer(MediaKind.MOVIE, 771)?.key)
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun `sans HD lisible, la bande-annonce floue vaut mieux que rien`() = runTest {
        MockWebServer().use { server ->
            serve(server, tmdb = "", hd = search(), any = search(blurry))
            assertEquals("FLOUE", client(server).trailer(MediaKind.MOVIE, 771)?.key)
        }
        MockWebServer().use { server ->
            serve(server, tmdb = "", hd = search(restored), any = search(restored, blurry), refused = "NETTE")
            assertEquals("FLOUE", client(server).trailer(MediaKind.MOVIE, 771)?.key)
        }
    }

    @Test
    fun `une VF floue de TMDb cede a une VF en HD, puis a l'anglais, et ne coute qu'une recherche`() = runTest {
        val french = """{"key":"TMDB","site":"YouTube","type":"Trailer","iso_639_1":"fr","size":480}"""
        val english = """{"key":"EN","site":"YouTube","type":"Trailer","iso_639_1":"en","size":1080}"""
        suspend fun picked(tmdb: String, hd: MockResponse, requests: Int) = MockWebServer().use { server ->
            serve(server, tmdb, hd, any = search(blurry))
            client(server).trailer(MediaKind.MOVIE, 771)?.key.also { assertEquals(requests, server.requestCount) }
        }
        assertEquals("NETTE", picked("$french,$english", search(restored), 4))
        assertEquals("EN", picked("$french,$english", search(), 3))
        assertEquals("EN", picked(english, search(), 3))
        assertEquals("EN", picked(english, search(renderer("AGRANDIE", "Maman, j'ai raté l'avion Bande Annonce VF 1990 HD", channel = "Films Exclu")), 3))
        assertEquals("TMDB", picked(french, search(), 3))
        assertEquals("EN", picked("$french,$english", MockResponse().setResponseCode(503), 3))
    }

    @Test
    fun `l'annee departage les videos d'un film ancien, pas celles d'un film recent`() {
        assertEquals("MATRIX (1999) Bande annonce VF", kept("Matrix", 1999, "MATRIX Bande annonce VF", "MATRIX (1999) Bande annonce VF").first())
        assertEquals("Barbie Bande annonce VF", kept("Barbie", 2023, "Barbie Bande annonce VF", "Barbie (2023) Bande annonce VF").first())
    }

    private val teaserOnly = MockResponse().setBody("""{"results":[{"key":"TEASER","site":"YouTube","type":"Teaser","official":true,"iso_639_1":"fr"}]}""")
    private val bluey = MockResponse().setBody("""{"id":7,"title":"Bluey, le film","release_date":"2027-08-04"}""")

    @Test
    fun `un teaser passe derriere la vraie bande-annonce`() {
        assertEquals(
            listOf("Bluey, le film | Bande-annonce officielle", "Bluey, le film Bande Annonce Teaser VF (2027)"),
            kept("Bluey, le film", 2027, "Bluey, le film Bande Annonce Teaser VF (2027)", "Bluey, le film | Bande-annonce officielle"),
        )
    }

    @Test
    fun `un teaser sur TMDb cede la place a la vraie bande-annonce de YouTube`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(teaserOnly)
            server.enqueue(bluey)
            server.enqueue(search(renderer("T2", "Bluey, le film Bande Annonce Teaser VF (2027)"), renderer("VRAIE", "Bluey, le film Bande Annonce VF (2027)")))
            server.enqueue(MockResponse().setBody("{}"))
            val base = server.url("/").toString().trimEnd('/')
            val client = TmdbClient(OkHttpClient(), base, YoutubeTrailers(OkHttpClient(), base)) { AppSettings(tmdbApiKey = "k") }
            assertEquals(Trailer("VRAIE", teaser = false), client.trailer(MediaKind.MOVIE, 7))
        }
    }

    @Test
    fun `le teaser reste sans mieux ou si YouTube ne repond pas, puis la reponse expire`() = runTest {
        MockWebServer().use { server ->
            var now = 0L
            val hour = 60 * 60 * 1000L
            val base = server.url("/").toString().trimEnd('/')
            val client = TmdbClient(OkHttpClient(), base, YoutubeTrailers(OkHttpClient(), base), now = { now }) { AppSettings(tmdbApiKey = "k") }

            server.enqueue(teaserOnly)
            server.enqueue(bluey)
            server.enqueue(search(renderer("T2", "Bluey, le film Bande Annonce Teaser VF (2027)")))
            assertEquals(Trailer("TEASER", teaser = true), client.trailer(MediaKind.MOVIE, 7))
            now = 2 * hour
            assertEquals("TEASER", client.trailer(MediaKind.MOVIE, 7)?.key)
            assertEquals(3, server.requestCount)

            now = 4 * hour
            server.enqueue(teaserOnly)
            server.enqueue(MockResponse().setResponseCode(503))
            assertEquals("TEASER", client.trailer(MediaKind.MOVIE, 7)?.key)

            now = 8 * hour
            server.enqueue(MockResponse().setBody("""{"results":[{"key":"SORTIE","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"}]}"""))
            assertEquals("SORTIE", client.trailer(MediaKind.MOVIE, 7)?.key)
            assertEquals(6, server.requestCount)
        }
    }

    @Test
    fun `une serie sans fiche TMDb connue ne prend pas la bande-annonce du film`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            repeat(2) { server.enqueue(search(renderer("FILM", "Bluey, le film | Bande-annonce Officielle"))) }
            val base = server.url("/").toString().trimEnd('/')
            val client = TmdbClient(OkHttpClient(), base, YoutubeTrailers(OkHttpClient(), base)) { AppSettings(tmdbApiKey = "k") }
            assertNull(client.trailer(MediaKind.TV, "Bluey", 2018, null))
        }
    }

    @Test
    fun `aucune VF nulle part ne rend rien`() = runTest {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(search(renderer("EN", "The Cat in the Hat Official Trailer"))) }
            assertNull(YoutubeTrailers(OkHttpClient(), server.url("/").toString().trimEnd('/')).find("Le Chat chapeauté", 2026))
        }
    }

    @Test
    fun `une serie prend la bande-annonce de n'importe quelle saison, jamais celle d'une serie derivee`() {
        assertEquals(
            listOf("NCIS - Saison 21 - Bande annonce VF - Episode 1000 - M6+", "NCIS : bande-annonce saison 17 VF (M6)", "NCIS - Bande-annonce M6"),
            kept(
                "NCIS", null, "NCIS Sydney | Bande-annonce VF - Paramount+", "NCIS - Bande-annonce M6",
                "NCIS - Saison 21 - Bande annonce VF - Episode 1000 - M6+", "NCIS : Tony & Ziva sur M6",
                "NCIS : bande-annonce saison 17 VF (M6)", "NCIS Hawaï - bande annonce VF S01",
            ),
        )
    }

    @Test
    fun `une serie ne prend pas la bande-annonce d'un film au nom voisin`() {
        fun series(title: String, vararg names: String) =
            rankFrenchTrailers(names.mapIndexed { i, name -> YoutubeVideo("$i", name, 120) }, title, null, series = true).map { it.title }
        assertTrue(series("Sous le soleil", "Sous le soleil de Riccione | Bande-annonce VF | Netflix France").isEmpty())
        assertEquals(
            listOf("Kaamelott saison 1 (2005) bande annonce VF", "Kaamelott, la bande-annonce"),
            series("Kaamelott", "Kaamelott Bande Annonce VF (2021)", "Kaamelott le film : bande annonce", "Kaamelott, la bande-annonce", "Kaamelott saison 1 (2005) bande annonce VF"),
        )
    }
}
