package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HomeRowPrefs
import io.github.gmalfray.homing.data.search.themeGenres
import io.github.gmalfray.homing.data.search.themedSelection
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.ui.LauncherFeed
import io.github.gmalfray.homing.ui.RAIL_SEASON
import io.github.gmalfray.homing.ui.RAIL_THEMED_FILMS
import io.github.gmalfray.homing.ui.RAIL_THEMED_SHOWS
import io.github.gmalfray.homing.ui.RAIL_WATCHLIST
import io.github.gmalfray.homing.ui.ThemedTitles
import io.github.gmalfray.homing.ui.allRails
import io.github.gmalfray.homing.ui.buildLaunchRows
import io.github.gmalfray.homing.ui.fullRailOrder
import io.github.gmalfray.homing.ui.themesSummary
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemesTest {
    private val day = LocalDate.of(2027, 1, 15)
    private fun films(ids: IntRange) = ids.map { TmdbItem(id = it, title = "Film $it") }

    @Test fun `chaque thème a sa part de la sélection, sans doublon`() {
        // Le film 60 est dans les deux thèmes.
        val picked = themedSelection(mapOf(SCI_FI to films(1..60), FANTASY to films(60..110)), day).map { it.id }
        assertEquals(16, picked.distinct().size)
        assertTrue(picked.count { it <= 60 } in 7..9)
        // Un seul film pour un thème : l'autre complète.
        assertEquals(16, themedSelection(mapOf(SCI_FI to films(1..60), FANTASY to films(100..100)), day).size)
        assertEquals(emptyList<TmdbItem>(), themedSelection(emptyMap(), day))
    }

    @Test fun `la sélection change chaque jour mais pas dans la journée`() {
        val films = films(1..60)
        val today = themedSelection(mapOf(SCI_FI to films), day)
        assertNotEquals(today.toSet(), themedSelection(mapOf(SCI_FI to films), day.plusDays(1)).toSet())
        // TMDb range ses films autrement quelques heures plus tard : rien ne bouge à l'écran.
        assertEquals(today, themedSelection(mapOf(SCI_FI to films.reversed()), day))
    }

    @Test fun `chaque thème est demandé à part, une seule fois`() = runTest {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val genre = request.requestUrl!!.queryParameter("with_genres")!!.toInt()
                    val first = request.requestUrl!!.queryParameter("page") == "1"
                    return MockResponse().setBody(
                        if (first) """{"results":[{"id":$genre,"title":"Film","poster_path":"/a.jpg"},{"id":5,"title":"Sans affiche"},{"id":640146,"title":"Autre","poster_path":"/b.jpg"},{"id":9769,"title":"Lolita","poster_path":"/c.jpg"}]}"""
                        else """{"results":[]}""",
                    )
                }
            }
            val client = TmdbClient(OkHttpClient(), server.url("/").toString().trimEnd('/')) { AppSettings(tmdbApiKey = "k") }
            val found = client.byGenre(MediaKind.MOVIE, setOf(SCI_FI, FANTASY))
            assertEquals(listOf(SCI_FI, 640146), found.getValue(SCI_FI).map { it.id })
            assertEquals(listOf(FANTASY, 640146), found.getValue(FANTASY).map { it.id })
            assertEquals(6, server.requestCount)
            // Un thème ajouté ne fait pas redemander les autres.
            client.byGenre(MediaKind.MOVIE, setOf(SCI_FI, FANTASY, 35))
            assertEquals(9, server.requestCount)
            // Même numéro de genre, mais des séries : une autre liste, et le film trop cru n'y est qu'un numéro.
            val shows = client.byGenre(MediaKind.TV, setOf(35)).getValue(35).map { it.id }
            assertEquals(12, server.requestCount)
            assertTrue(9769 in shows)
        }
    }

    @Test fun `la rangée n'existe qu'avec des films, et se voit sur un accueil déjà organisé`() {
        assertFalse(RAIL_THEMED_FILMS in buildLaunchRows(LauncherFeed()))
        val rows = buildLaunchRows(LauncherFeed(themedFilms = ThemedTitles(setOf(SCI_FI), films(1..3)), themedShows = ThemedTitles(setOf(SCI_FI), films(4..6))))
        assertEquals("Ma sélection de films", rows.getValue(RAIL_THEMED_FILMS).firstHero(AppSettings(), "")!!.source)
        assertEquals("Ma sélection de séries", rows.getValue(RAIL_THEMED_SHOWS).firstHero(AppSettings(), "")!!.source)
        val rails = allRails(emptyList(), launcherExtras = true)
        val before = rails.map { it.id } - RAIL_THEMED_FILMS - RAIL_THEMED_SHOWS - RAIL_SEASON
        val order = fullRailOrder(rails, HomeRowPrefs(order = before))
        val place = order.indexOf(RAIL_WATCHLIST)
        assertEquals(listOf(RAIL_WATCHLIST, RAIL_SEASON, RAIL_THEMED_FILMS, RAIL_THEMED_SHOWS), order.subList(place, place + 4))
    }

    @Test fun `les thèmes sans genre de série ne donnent que des films`() {
        assertEquals(setOf(SCI_FI, FANTASY, 27), themeGenres(MediaKind.MOVIE, setOf(SCI_FI, FANTASY, 27)))
        // TMDb réunit science-fiction et fantastique pour les séries, et n'a pas l'horreur.
        assertEquals(setOf(10765), themeGenres(MediaKind.TV, setOf(SCI_FI, FANTASY, 27)))
        assertEquals(emptySet<Int>(), themeGenres(MediaKind.TV, setOf(27)))
    }

    @Test fun `les thèmes choisis se résument en une ligne`() {
        assertEquals("Aucun thème choisi", themesSummary(emptySet()))
        assertEquals("Fantastique, Science-fiction", themesSummary(setOf(SCI_FI, FANTASY)))
        assertEquals("Animation, Comédie et 2 autres", themesSummary(setOf(SCI_FI, FANTASY, 35, 16)))
    }

    private companion object {
        const val SCI_FI = 878
        const val FANTASY = 14
    }
}
