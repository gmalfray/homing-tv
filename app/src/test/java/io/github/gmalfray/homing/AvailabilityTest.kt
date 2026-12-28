package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.indexer.Availability
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.indexer.releasesOf
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AvailabilityTest {
    @get:Rule val folder = TemporaryFolder()

    private fun movie(id: Int, title: String, original: String = title) =
        TmdbItem(id = id, title = title, originalTitle = original, mediaType = "movie", releaseDate = "2026-01-01")

    private fun release(title: String, tmdb: String? = null, category: Int = 2000) =
        Release(title, "https://x/$title", 1L, 5, 0, category, null, false, tmdbId = tmdb)

    /** Un indexeur qui connaît [known] (recherche vers identifiant TMDb) et refuse les [refusals] premières. */
    private class Indexer(private val known: Map<String, Int>) : Dispatcher() {
        var refusals = 0
        val asked = CopyOnWriteArrayList<String>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            val query = request.requestUrl!!.queryParameter("q")!!
            asked += query
            if (refusals-- > 0) return MockResponse().setResponseCode(429)
            val item = known[query]?.let {
                """<item><title>$query.2026</title><link>https://x/$it</link><torznab:attr name="tmdbid" value="$it"/></item>"""
            }.orEmpty()
            return MockResponse()
                .setBody("""<rss xmlns:torznab="http://torznab.com/schemas/2015/feed"><channel>$item</channel></rss>""")
        }
    }

    private suspend fun withIndexer(indexer: Indexer, block: suspend (AppSettings, () -> Availability, (Long) -> Unit) -> Unit) =
        MockWebServer().use { server ->
            server.dispatcher = indexer
            val settings = AppSettings(clientId = "c", indexerUrl = server.url("/").toString().trimEnd('/'), indexerApiKey = "k")
            var time = 1_000_000L
            val file = File(folder.root, "availability.json")
            block(settings, { Availability(TorznabClient(OkHttpClient()), file, spacingMs = 0) { time } }, { time += it })
        }

    @Test
    fun `une reponse est gardee, meme apres un redemarrage`() = runTest {
        val indexer = Indexer(mapOf("Dune" to 1))
        withIndexer(indexer) { settings, open, advance ->
            open().check(listOf(movie(1, "Dune"), movie(2, "Absent")), settings)
            val again = open()
            again.check(listOf(movie(1, "Dune"), movie(2, "Absent")), settings)
            assertEquals(setOf(MediaKind.MOVIE to 1), again.found.value)
            assertEquals(listOf("Dune", "Absent"), indexer.asked.toList())
            // Un titre absent est cherché de nouveau après une demi-journée, pas un titre trouvé.
            advance(13 * 60 * 60 * 1000L)
            again.check(listOf(movie(1, "Dune"), movie(2, "Absent")), settings)
            assertEquals(listOf("Dune", "Absent", "Absent"), indexer.asked.toList())
        }
    }

    @Test
    fun `le titre original est essaye quand le titre francais ne donne rien`() = runTest {
        withIndexer(Indexer(mapOf("Runner" to 3))) { settings, open, _ ->
            val availability = open()
            availability.check(listOf(movie(3, "Le Transport", "Runner")), settings)
            assertEquals(setOf(MediaKind.MOVIE to 3), availability.found.value)
        }
    }

    @Test
    fun `apres un refus de l'indexeur, les recherches reprennent seules au meme titre`() = runTest {
        val indexer = Indexer(mapOf("Dune" to 1, "Autre" to 2)).apply { refusals = 2 }
        MockWebServer().use { server ->
            server.dispatcher = indexer
            val settings = AppSettings(clientId = "c", indexerUrl = server.url("/").toString().trimEnd('/'), indexerApiKey = "k")
            val availability = Availability(TorznabClient(OkHttpClient()), File(folder.root, "a.json")) { testScheduler.currentTime }
            availability.check(listOf(movie(1, "Dune"), movie(2, "Autre")), settings)
            assertEquals(listOf("Dune", "Dune", "Dune", "Autre"), indexer.asked.toList())
            assertEquals(setOf(MediaKind.MOVIE to 1, MediaKind.MOVIE to 2), availability.found.value)
            // Deux minutes, puis quatre, en plus de l'écart entre les quatre recherches.
            assertEquals(6 * 60_000L + 4 * 6_000L, testScheduler.currentTime)
        }
    }

    private fun kept(item: TmdbItem, vararg releases: Release) = releasesOf(releases.toList(), item).map { it.title }

    @Test
    fun `homonymes, autre type et annee differente ne comptent pas`() {
        val runner = movie(3, "Le Transport", "Runner")
        assertEquals(
            listOf("Autre.Nom.2026.FRENCH.1080p", "Runner.2026.FRENCH.1080p"),
            kept(
                runner,
                release("Autre.Nom.2026.FRENCH.1080p", tmdb = "3"),
                release("Runner.2026.FRENCH.1080p"),
                release("Runner.2026.FRENCH.720p", tmdb = "9"),
                release("Runner.2011.FRENCH.1080p"),
                release("Blade.Runner.2026.FRENCH.1080p"),
                release("Runner.S01.FRENCH.1080p", tmdb = "3", category = 5000),
            ),
        )
    }

    @Test
    fun `rien a proposer quand l'indexeur n'a que les films precedents de la saga`() {
        val dune3 = movie(30, "Dune : Troisième partie", "Dune: Part Three")
        assertEquals(
            emptyList<String>(),
            kept(dune3, release("Dune.2021.MULTI.1080p", tmdb = "10"), release("Dune.Part.Two.2024.MULTI.1080p", tmdb = "20"), release("Dune.Part.Two.2024.FRENCH.720p")),
        )
    }

    @Test
    fun `une serie garde ses saisons des annees suivantes`() {
        val show = TmdbItem(id = 7, name = "Tulsa King", mediaType = "tv", firstAirDate = "2022-11-13")
        assertEquals(listOf("Tulsa.King.2025.S03.MULTI.1080p"), kept(show, release("Tulsa.King.2025.S03.MULTI.1080p", category = 5000)))
    }

    @Test
    fun `sans identifiant TMDb connu, une release identifiee est reconnue a son titre`() {
        val found = releasesOf(listOf(release("Tulsa.King.S03.MULTI.1080p", tmdb = "7", category = 5000)), null, MediaKind.TV, listOf("Tulsa King"), 2022)
        assertEquals(1, found.size)
    }
}
