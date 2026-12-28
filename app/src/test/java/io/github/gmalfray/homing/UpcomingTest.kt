package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.filmToGrab
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbNextEpisode
import io.github.gmalfray.homing.data.tmdb.isReadableTitle
import io.github.gmalfray.homing.data.tmdb.TmdbReleaseCountry
import io.github.gmalfray.homing.data.tmdb.TmdbReleaseDates
import io.github.gmalfray.homing.data.tmdb.TmdbReleaseEntry
import io.github.gmalfray.homing.data.tmdb.UpcomingReleases
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.data.tracking.newEpisodes
import io.github.gmalfray.homing.data.tracking.newSeasons
import io.github.gmalfray.homing.ui.nextRelease
import io.github.gmalfray.homing.ui.releaseLine
import io.github.gmalfray.homing.ui.releasesRail
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpcomingTest {
    private val today = LocalDate.of(2026, 12, 22)

    private fun rel(title: String, seeders: Int = 5) =
        Release(title, "https://x/${title.hashCode()}", 1L, seeders, 0, null, null, false)

    private fun film(vararg french: Pair<Int, String>, first: String? = null) = TmdbItem(
        id = 7, title = "Le Film", releaseDate = first,
        releaseDatesBlock = TmdbReleaseDates(listOf(TmdbReleaseCountry("FR", french.map { TmdbReleaseEntry("", it.first, it.second + "T00:00:00.000Z") }))),
    )

    @Test
    fun `un film suivi attend une vraie version francaise partagee`() {
        assertNull(filmToGrab(listOf(rel("Le.Film.2027.VOSTFR.1080p.WEB"), rel("Le.Film.2027.FRENCH.HDTS.1080p"), rel("Le.Film.2027.TRUEFRENCH.MD.1080p.WEB"))))
        assertNull(filmToGrab(listOf(rel("Le.Film.2027.MULTi.1080p.WEB", seeders = 0))))
        assertEquals("Le.Film.2027.MULTi.1080p.WEB", filmToGrab(listOf(rel("Le.Film.2027.FRENCH.TS"), rel("Le.Film.2027.MULTi.1080p.WEB")))?.title)
    }

    @Test
    fun `une serie suivie avant sa sortie prend la saison entiere, pas ses episodes en double`() {
        val releases = listOf(rel("Serie.S01.MULTi.1080p.WEB"), rel("Serie.S01.VOSTFR.1080p.WEB"), rel("Serie.S01E01.FRENCH.1080p.WEB"))
        val known = setOf(TrackedShow.UNRELEASED)
        val seasons = newSeasons(releases, known)
        assertEquals(mapOf("S01E00" to "Serie.S01.MULTi.1080p.WEB"), seasons.mapValues { it.value.title })
        assertTrue(newEpisodes(releases, known + seasons.keys).isEmpty())
        // La saison suivante arrive aussi d'un bloc.
        assertEquals(setOf("S02E00"), newSeasons(releases + rel("Serie.S02.FRENCH.1080p.WEB"), known + seasons.keys).keys)
    }

    @Test
    fun `une saison commencee continue episode par episode`() {
        val known = setOf(TrackedShow.UNRELEASED, "S01E01")
        assertTrue(newSeasons(listOf(rel("Serie.S01.FRENCH.1080p.WEB")), known).isEmpty())
        assertEquals(setOf("S01E02"), newEpisodes(listOf(rel("Serie.S01E02.FRENCH.1080p.WEB")), known).keys)
    }

    @Test
    fun `les anciennes saisons d'une serie deja diffusee ne partent jamais`() {
        assertTrue(newSeasons(listOf(rel("Serie.S01.FRENCH.1080p.WEB")), emptySet()).isEmpty())
        assertTrue(newSeasons(listOf(rel("Serie.S01.FRENCH.1080p.WEB")), setOf("S02E01")).isEmpty())
    }

    @Test
    fun `suivre distingue film, serie a venir et serie diffusee`() {
        val film = TrackedShow.of(film(3 to "2027-03-04"), today = today)
        assertEquals("movie:7", film.key)
        assertTrue(film.isMovie)
        assertEquals("Sortie le 4 mars 2027", film.lastMessage)
        val upcoming = TrackedShow.of(TmdbItem(id = 7, name = "Série", firstAirDate = "2027-01-01"), today = today)
        assertEquals("tmdb:7", upcoming.key)
        assertFalse(upcoming.baselinePending)
        assertEquals(setOf(TrackedShow.UNRELEASED), upcoming.known)
        assertEquals("Sortie le 1er janvier 2027", upcoming.lastMessage)
        val aired = TrackedShow.of(TmdbItem(id = 7, name = "Série", firstAirDate = "2020-01-01"), today = today)
        assertTrue(aired.baselinePending)
        assertTrue(aired.known.isEmpty())
    }

    @Test
    fun `la fiche annonce les dates utiles`() {
        assertEquals(
            "Cinéma 4 novembre 2026  ·  Numérique 4 mars 2027",
            releaseLine(film(4 to "2027-03-04", 3 to "2026-11-04", 1 to "2026-05-01"), today),
        )
        assertNull(releaseLine(film(3 to "2010-01-01", 5 to "2010-06-01"), today))
        assertEquals("Sortie le 2 mai 2027", releaseLine(film(first = "2027-05-02"), today))
        assertEquals("Première le 1er mai 2027", releaseLine(TmdbItem(name = "S", firstAirDate = "2027-05-01"), today))
        val back = TmdbItem(name = "S", firstAirDate = "2020-05-01", nextEpisodeToAir = TmdbNextEpisode("2027-01-10", 3, 1))
        assertEquals("Saison 3, épisode 1 le 10 janvier 2027", releaseLine(back, today))
    }

    @Test
    fun `la rangee a venir montre l'etape suivante d'un film`() {
        val item = film(3 to "2026-11-04", 4 to "2027-03-04", 5 to "2027-04-01")
        assertEquals("Numérique" to LocalDate.of(2027, 3, 4), nextRelease(item, today))
        assertNull(nextRelease(film(3 to "2026-11-04"), today))
    }

    @Test
    fun `un titre sans alphabet latin n'est pas propose`() {
        assertTrue(isReadableTitle("Année Zéro"))
        assertTrue(isReadableTitle("1917"))
        assertFalse(isReadableTitle("너의 그라운드"))
        assertFalse(isReadableTitle("幼稚園WARS"))
        assertFalse(isReadableTitle("死して生きるSSS級ハンター"))
        assertFalse(isReadableTitle("スピリットサークル"))
    }

    @Test
    fun `la rangee de l'accueil garde les plus attendus, une seule fois, par date`() {
        fun movie(id: Int, date: String, popularity: Double = 1.0) = TmdbItem(id = id, title = "F$id", releaseDate = date, popularity = popularity)
        val rail = releasesRail(
            UpcomingReleases(
                cinema = listOf(movie(1, "2026-12-30"), movie(2, "2026-12-20")),
                digital = listOf(movie(1, "2027-04-30")) + (100..130).map { movie(it, "2026-12-25", popularity = 0.1) },
                shows = listOf(TmdbItem(id = 1, name = "S1", firstAirDate = "2026-12-24", popularity = 1.0)),
            ),
            today,
        )
        assertEquals(20, rail.size)
        assertEquals("tv-1-null-null" to "Première", rail.first().let { it.key to it.label })
        assertEquals(LocalDate.of(2026, 12, 30) to "Cinéma", rail.last().let { it.date to it.label })
        assertEquals(1, rail.count { it.kind == MediaKind.MOVIE && it.tmdbId == 1 })
    }

    @Test
    fun `les sorties a venir viennent de trois listes rangees par date`() = runTest {
        val now = LocalDate.now()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    // La fiche donne la date française ; les autres n'en ont pas.
                    if (url.encodedPath.endsWith("/movie/21")) return MockResponse().setBody(
                        """{"id":21,"title":"Tard","release_dates":{"results":[{"iso_3166_1":"FR","release_dates":[
                            {"type":3,"release_date":"${now.plusDays(2)}T00:00:00.000Z"},{"type":4,"release_date":"${now.plusDays(90)}T00:00:00.000Z"}]}]}}""",
                    )
                    if ("/discover/" !in url.encodedPath) return MockResponse().setResponseCode(404)
                    if (url.queryParameter("page") != "1") return MockResponse().setBody("""{"results":[]}""")
                    val field = if (url.encodedPath.endsWith("/tv")) "first_air_date" else "release_date"
                    if (field == "release_date") assertEquals("FR", url.queryParameter("region"))
                    val base = if (url.queryParameter("with_release_type") == "4") 10 else 20
                    return MockResponse().setBody(
                        """{"results":[
                            {"id":${base + 1},"title":"Tard","poster_path":"/a.jpg","$field":"${now.plusDays(40)}"},
                            {"id":${base + 2},"title":"Tôt","poster_path":"/a.jpg","$field":"${now.plusDays(4)}"},
                            {"id":${base + 3},"title":"Déjà sorti","poster_path":"/a.jpg","$field":"${now.minusDays(4)}"}]}""",
                    )
                }
            }
            val client = TmdbClient(OkHttpClient(), server.url("/").toString().trimEnd('/')) { AppSettings(tmdbApiKey = "k") }
            val upcoming = client.upcoming()
            assertEquals(listOf(21, 22), upcoming.cinema.map { it.id })
            assertEquals(now.plusDays(2).toString(), upcoming.cinema.first().releaseDate)
            assertEquals(listOf(12, 11), upcoming.digital.map { it.id })
            assertEquals(listOf(22, 21), upcoming.shows.map { it.id })
            val asked = server.requestCount
            client.upcoming()
            assertEquals(asked, server.requestCount)
        }
    }
}
