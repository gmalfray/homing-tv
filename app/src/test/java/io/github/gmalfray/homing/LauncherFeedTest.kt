package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HomeRowPrefs
import io.github.gmalfray.homing.data.freebox.FbxLiveItem
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexGuid
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbNextEpisode
import io.github.gmalfray.homing.ui.LauncherFeed
import io.github.gmalfray.homing.ui.LauncherState
import io.github.gmalfray.homing.ui.RAIL_CINEMA
import io.github.gmalfray.homing.ui.RAIL_DECK
import io.github.gmalfray.homing.ui.RAIL_LIVE
import io.github.gmalfray.homing.ui.RAIL_NOUVEAUTES
import io.github.gmalfray.homing.ui.RAIL_TOP
import io.github.gmalfray.homing.ui.RAIL_SEASON
import io.github.gmalfray.homing.ui.RAIL_TRENDING
import io.github.gmalfray.homing.ui.SeasonFilms
import io.github.gmalfray.homing.data.search.SeasonalPick
import io.github.gmalfray.homing.ui.RAIL_WATCHLIST
import io.github.gmalfray.homing.ui.allRails
import io.github.gmalfray.homing.ui.fullRailOrder
import io.github.gmalfray.homing.ui.SOURCE_LIBRARIES
import io.github.gmalfray.homing.ui.UpcomingItem
import io.github.gmalfray.homing.ui.autoTrailer
import io.github.gmalfray.homing.ui.buildLaunchRows
import io.github.gmalfray.homing.ui.forDisk
import io.github.gmalfray.homing.ui.plexFailure
import io.github.gmalfray.homing.ui.restoredState
import io.github.gmalfray.homing.ui.revealSlots
import io.github.gmalfray.homing.ui.toHeroCard
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ordre d'apparition des rangées du launcher, et contenu réaffiché à l'ouverture. */
class LauncherFeedTest {
    private val prefs = HomeRowPrefs(
        order = listOf(RAIL_DECK, "lib:1", RAIL_LIVE, RAIL_CINEMA),
        hidden = listOf("season", "nouveautes", "top", "upcoming", "releases", "trending"),
    )
    private val deck = listOf(PlexItem(ratingKey = "10", type = "movie"))
    private val cinema = listOf(TmdbItem(id = 5))
    private val live = listOf(FbxLiveItem("TF1", null, "Journal", null, startEpoch = 1_000, durationSec = 600, picture = null))
    private val full = LauncherFeed(
        libraries = listOf(PlexDirectory("1", "Films", "movie")),
        onDeck = deck,
        recents = mapOf("1" to deck),
        live = live,
        cinema = cinema,
    )

    /** « + » : rangée affichée, « . » : emplacement vide. */
    private fun shown(state: LauncherState) =
        revealSlots(state, prefs).map { (if (it.row != null) "+" else ".") + it.id }

    @Test fun rowsStayHiddenUntilEverythingAboveIsSettled() {
        val state = LauncherState(full.copy(onDeck = emptyList()), pending = setOf(RAIL_DECK))
        assertEquals(listOf(".deck", ".lib:1", ".live", ".cinema"), shown(state))
        assertEquals(listOf("+deck", "+lib:1", "+live", "+cinema"), shown(LauncherState(full)))
    }

    @Test fun nothingIsRevealedWhileLibrariesAreUnknown() {
        val state = LauncherState(LauncherFeed(onDeck = deck), pending = setOf(SOURCE_LIBRARIES, RAIL_CINEMA))
        assertTrue(revealSlots(state, prefs).all { it.row == null })
    }

    @Test fun watchlistRowIsConfigurableLikeTheOthers() {
        val feed = full.copy(watchlist = cinema)
        val row = buildLaunchRows(feed).getValue(RAIL_WATCHLIST)
        assertEquals("Ma liste", row.firstHero(AppSettings(), "")!!.source)
        assertFalse(RAIL_WATCHLIST in buildLaunchRows(full))
        // Ordre par défaut : juste après « Reprendre », dans l'app comme dans le launcher.
        listOf(true, false).forEach { launcher ->
            val ids = allRails(feed.libraries, launcherExtras = launcher).map { it.id }
            assertEquals(ids.indexOf(RAIL_DECK) + 1, ids.indexOf(RAIL_WATCHLIST))
        }
        // Accueil déjà organisé avant l'arrivée de la rangée : elle s'ajoute, et peut être déplacée ou masquée.
        assertTrue(RAIL_WATCHLIST in revealSlots(LauncherState(feed), prefs).map { it.id })
        assertEquals(RAIL_WATCHLIST, fullRailOrder(allRails(feed.libraries, true), HomeRowPrefs(order = listOf(RAIL_WATCHLIST))).first())
        assertFalse(RAIL_WATCHLIST in revealSlots(LauncherState(feed), prefs.copy(hidden = prefs.hidden + RAIL_WATCHLIST)).map { it.id })
    }

    @Test fun seasonRowComesAndGoesWithTheCalendar() {
        val christmas = LocalDate.of(2026, 12, 24)
        val feed = full.copy(season = SeasonFilms(SeasonalPick.CHRISTMAS, cinema))
        val row = buildLaunchRows(feed).getValue(RAIL_SEASON)
        assertEquals("C'est de saison", row.firstHero(AppSettings(), "")!!.source)
        assertEquals("Sélection de Noël", row.headingUnderBanner)
        assertFalse(RAIL_SEASON in buildLaunchRows(full))
        // Contenu relu du disque : la sélection de la veille ne réapparaît pas une fois la fête passée.
        val saved = AppJson.decodeFromString<LauncherFeed>(AppJson.encodeToString(feed.forDisk()))
        assertEquals(feed.season, restoredState(saved, christmas, nowSec = 1_100).feed.season)
        assertEquals(SeasonFilms(), restoredState(saved, christmas.plusDays(3), nowSec = 1_100).feed.season)
    }

    @Test fun seasonRowIsNotLeftAtTheBottomOfAnOrganizedHome() {
        val rails = allRails(full.libraries, launcherExtras = true)
        assertEquals("Actualité", rails.single { it.id == RAIL_SEASON }.label)
        val before = rails.map { it.id } - RAIL_SEASON
        val order = fullRailOrder(rails, HomeRowPrefs(order = before))
        assertEquals(order.indexOf(RAIL_WATCHLIST) + 1, order.indexOf(RAIL_SEASON))
        assertEquals(before, order - RAIL_SEASON)
        // Déplacée ensuite à la main : elle reste où on l'a mise.
        assertEquals(RAIL_SEASON, fullRailOrder(rails, HomeRowPrefs(order = before + RAIL_SEASON)).last())
        assertEquals(rails.map { it.id }, fullRailOrder(rails, null))
    }

    @Test fun rowNameHeadsTheBannerAndIsNotRepeatedBelow() {
        val rows = buildLaunchRows(full.copy(topWatched = deck, nouveautes = cinema, trending = cinema))
        fun titles(id: String) = rows.getValue(id).let { it.firstHero(AppSettings(), newsSource = "Aujourd'hui sur C411")!!.source to it.headingUnderBanner }
        assertEquals("Continuer à regarder" to "", titles(RAIL_DECK))
        assertEquals("Les plus vus" to "", titles(RAIL_TOP))
        assertEquals("Récemment ajoutés" to "Films", titles("lib:1"))
        assertEquals("Aujourd'hui sur C411" to "Nouveautés", titles(RAIL_NOUVEAUTES))
        assertEquals("En ce moment à la TV" to "", titles(RAIL_LIVE))
        assertEquals("Tendances cette semaine" to "", titles(RAIL_TRENDING))
        assertEquals("Au cinéma en ce moment" to "", titles(RAIL_CINEMA))
        assertEquals("TF1", rows.getValue(RAIL_LIVE).firstHero(AppSettings(), "")!!.meta)
    }

    @Test fun trailersPlayOnEveryRowUnlessSwitchedOff() {
        assertTrue(autoTrailer(RAIL_DECK, null))
        // Réglage enregistré avant l'arrivée de l'interrupteur : rien ne change.
        val saved = AppJson.decodeFromString<HomeRowPrefs>("""{"order":["deck"],"hidden":["top"]}""")
        assertTrue(autoTrailer(RAIL_DECK, saved))
        val off = AppJson.decodeFromString<HomeRowPrefs>(AppJson.encodeToString(saved.copy(noTrailer = listOf(RAIL_DECK))))
        assertFalse(autoTrailer(RAIL_DECK, off))
        assertTrue(autoTrailer(RAIL_CINEMA, off))
    }

    @Test fun episodeIdIsNeverTakenForItsShow() {
        fun banner(type: String) = PlexItem(ratingKey = "7", type = type, guids = listOf(PlexGuid("tmdb://42"))).toHeroCard(AppSettings(), "")
        assertEquals(listOf(42, 42, null, null), listOf("movie", "show", "season", "episode").map { banner(it).tmdbId })
        assertEquals("7", banner("season").plex?.ratingKey)
    }

    @Test fun lateRowsGiveWay() {
        val state = LauncherState(full.copy(onDeck = emptyList()), pending = setOf(RAIL_DECK), late = true)
        assertEquals(listOf("+lib:1", "+live", "+cinema"), shown(state))
    }

    @Test fun restoredRowsStayWhileTheirSourceIsLate() {
        val sources = setOf(SOURCE_LIBRARIES, "recents", RAIL_DECK, RAIL_LIVE, RAIL_CINEMA)
        val all = listOf("+deck", "+lib:1", "+live", "+cinema")
        assertEquals(all, shown(LauncherState(full, pending = sources, firstLoad = false, late = true)))
        assertEquals(all, shown(LauncherState(full, pending = setOf(RAIL_DECK), firstLoad = false, late = true)))
    }

    @Test fun expiredTvRowKeepsItsPlaceWithoutHidingTheOthers() {
        val state = restoredState(full, LocalDate.of(2026, 12, 21), nowSec = 5_000)
        assertEquals(listOf("+deck", "+lib:1", ".live", "+cinema"), shown(state))
        assertEquals(full.live, restoredState(full, LocalDate.of(2026, 12, 21), nowSec = 1_100).feed.live)
    }

    @Test fun diskCopyRoundTripsAndNeverHoldsThePlexToken() {
        val today = LocalDate.of(2026, 12, 21)
        fun upcoming(id: Int, date: LocalDate, image: String) =
            UpcomingItem(id, null, "Série $id", TmdbNextEpisode(seasonNumber = 1, episodeNumber = 2), date, image)
        val feed = full.copy(
            upcoming = listOf(
                upcoming(1, today.minusDays(1), "https://image.tmdb.org/a.jpg"),
                upcoming(2, today, "http://192.168.0.10:32400/photo?X-Plex-Token=secret"),
            ),
        )
        val json = AppJson.encodeToString(feed.forDisk())
        assertFalse(json.contains("secret"))
        val restored = restoredState(AppJson.decodeFromString<LauncherFeed>(json), today, nowSec = 1_100).feed
        assertEquals(listOf(2), restored.upcoming.map { it.tmdbId })
        assertEquals(full.copy(upcoming = restored.upcoming), restored)
    }

    @Test fun onlyAFeedWithoutAnyContentIsBlank() {
        assertTrue(LauncherFeed(serverUrl = "https://plex").isBlank)
        assertFalse(LauncherFeed(libraries = full.libraries).isBlank)
        assertFalse(LauncherFeed(cinema = cinema).isBlank)
    }

    @Test fun plexFailureNeverShowsATechnicalMessage() {
        assertEquals("Le serveur ne répond pas.", plexFailure(java.net.SocketTimeoutException("timeout")))
        assertEquals("Ton serveur Plex n'a pas répondu correctement.", plexFailure(IllegalStateException("Expected start of the object")))
    }
}
