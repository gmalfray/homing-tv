package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.FrenchTrailer
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.YoutubeTrailers
import io.github.gmalfray.homing.data.tmdb.YoutubeVideo
import io.github.gmalfray.homing.data.tmdb.rankFrenchTrailers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeTrailersTest {
    private fun kept(title: String, year: Int?, vararg names: String, seconds: Int? = 140): List<String> =
        rankFrenchTrailers(names.map { YoutubeVideo(it, it, seconds) }, title, year).map { it.title }

    private fun renderer(id: String, title: String, length: String = "2:21") =
        """{"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"lengthText":{"simpleText":"$length"}}}"""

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
            assertEquals(FrenchTrailer("VRAIE", teaser = false), client.trailer(MediaKind.MOVIE, 7))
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
            assertEquals(FrenchTrailer("TEASER", teaser = true), client.trailer(MediaKind.MOVIE, 7))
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
            server.enqueue(search(renderer("FILM", "Bluey, le film | Bande-annonce Officielle")))
            val base = server.url("/").toString().trimEnd('/')
            val client = TmdbClient(OkHttpClient(), base, YoutubeTrailers(OkHttpClient(), base)) { AppSettings(tmdbApiKey = "k") }
            assertNull(client.trailer(MediaKind.TV, "Bluey", 2018, null))
        }
    }

    @Test
    fun `aucune VF nulle part ne rend rien`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(search(renderer("EN", "The Cat in the Hat Official Trailer")))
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
