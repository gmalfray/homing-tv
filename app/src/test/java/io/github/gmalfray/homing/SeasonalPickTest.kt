package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.search.SeasonalPick
import io.github.gmalfray.homing.data.search.seasonalPick
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.ui.SeasonSort
import io.github.gmalfray.homing.ui.festiveDay
import io.github.gmalfray.homing.ui.seasonGenres
import io.github.gmalfray.homing.ui.sortSeason
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class SeasonalPickTest {
    private fun on(month: Int, day: Int, year: Int = 2027) = seasonalPick(LocalDate.of(year, month, day))

    @Test fun `la sélection commence avant la fête et s'efface après`() {
        assertNull(on(11, 30))
        assertEquals(SeasonalPick.CHRISTMAS, on(12, 1))
        assertEquals(SeasonalPick.CHRISTMAS, on(12, 26))
        assertEquals(SeasonalPick.NEW_YEAR, on(12, 27))
        assertEquals(SeasonalPick.NEW_YEAR, on(1, 1))
        assertNull(on(1, 2))
        assertEquals(SeasonalPick.VALENTINE, on(2, 7))
        assertNull(on(2, 15))
        // Pâques 2027 : le 28 mars.
        assertNull(on(3, 19))
        assertEquals(SeasonalPick.EASTER, on(3, 20))
        assertEquals(SeasonalPick.EASTER, on(3, 29))
        assertNull(on(3, 30))
        assertNull(on(11, 1))
    }

    @Test fun `le bouton reprend le titre de la sélection`() {
        assertEquals("Sélection de Noël", SeasonalPick.CHRISTMAS.title)
        assertEquals("Voir la sélection d'Halloween", SeasonalPick.HALLOWEEN.invitation)
    }

    @Test fun `chaque jour de fête décoré a la sélection de sa fête`() {
        var date = LocalDate.of(2027, 1, 1)
        while (date.year < 2030) {
            festiveDay(date)?.let { assertEquals("$date", it.festivity.name, seasonalPick(date)?.name) }
            date = date.plusDays(1)
        }
    }

    @Test fun `les films hors sujet ou sans affiche sont écartés, et la liste est gardée`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"id":1,"title":"Maman, j'ai raté l'avion","genre_ids":[35,10751],"poster_path":"/a.jpg"},
                        {"id":2,"title":"L'Arme fatale","genre_ids":[28,35,53],"poster_path":"/b.jpg"},
                        {"id":3,"title":"Sans affiche","genre_ids":[35]},
                        {"id":9769,"title":"Lolita","genre_ids":[18,10749],"poster_path":"/c.jpg"}
                    ]}""",
                ),
            )
            repeat(4) { server.enqueue(MockResponse().setBody("""{"results":[]}""")) }
            val client = TmdbClient(OkHttpClient(), server.url("/").toString().trimEnd('/')) { AppSettings(tmdbApiKey = "k") }
            assertNull(client.cachedSeasonal(SeasonalPick.CHRISTMAS))
            assertEquals(listOf(1), client.seasonal(SeasonalPick.CHRISTMAS).map { it.id })
            assertEquals(listOf(1), client.seasonal(SeasonalPick.CHRISTMAS).map { it.id })
            assertEquals(5, server.requestCount)
            val url = server.takeRequest().requestUrl!!
            assertEquals("/discover/movie", url.encodedPath)
            assertEquals("207317", url.queryParameter("with_keywords"))
            assertEquals("false", url.queryParameter("include_adult"))
        }
    }

    @Test fun `la page se trie, et ne propose que les genres utiles`() {
        val films = listOf(
            TmdbItem(id = 1, title = "Klaus", voteAverage = 8.2, voteCount = 9, releaseDate = "2019-11-08", genreIds = listOf(35, 16)),
            TmdbItem(id = 2, title = "Élfe", voteAverage = 6.6, voteCount = 9, releaseDate = "2003-10-09", genreIds = listOf(35, 16)),
            TmdbItem(id = 3, title = "Zéro de conduite", voteAverage = 7.0, voteCount = 9, releaseDate = "2024-12-01", genreIds = listOf(35, 18)),
            TmdbItem(id = 4, title = "Fred Claus", voteAverage = 5.9, voteCount = 9, genreIds = listOf(35, 16)),
        )
        fun order(sort: SeasonSort) = sortSeason(films, sort).map { it.id }
        assertEquals(listOf(1, 2, 3, 4), order(SeasonSort.POPULAR))
        assertEquals(listOf(2, 4, 1, 3), order(SeasonSort.AZ))
        assertEquals(listOf(1, 3, 2, 4), order(SeasonSort.NOTE))
        assertEquals(listOf(3, 1, 2, 4), order(SeasonSort.YEAR))
        // Une meilleure note, mais de 250 personnes seulement : elle passe après.
        val rare = TmdbItem(id = 5, voteAverage = 8.8, voteCount = 250)
        val classic = TmdbItem(id = 6, voteAverage = 8.3, voteCount = 4000)
        assertEquals(listOf(6, 5), sortSeason(listOf(rare, classic), SeasonSort.NOTE).map { it.id })
        // La comédie est partout et le drame une seule fois : seule l'animation aide à choisir.
        assertEquals(listOf(16 to "Animation"), seasonGenres(films))
    }
}
