package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.tmdb.TmdbEpisode
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbNextEpisode
import io.github.gmalfray.homing.data.tracking.SeriesEntry
import io.github.gmalfray.homing.data.tracking.awaitedLine
import io.github.gmalfray.homing.data.tracking.seasonToRead
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AwaitedTest {
    private val today = LocalDate.of(2026, 12, 26)
    private fun ms(date: String) = LocalDate.parse(date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun entry(vararg known: String, added: String = "2026-12-23", checked: String = "2026-12-26", pending: Boolean = false) =
        SeriesEntry("tmdb:1", "S", null, null, null, ms(checked), "", null, null, known.toSet(), ms(added), pending)
    private fun ep(number: Int, date: String?, season: Int = 1) = TmdbNextEpisode(date, season, number)
    private fun show(last: TmdbNextEpisode?, next: TmdbNextEpisode?, status: String = "Returning Series", first: String? = "2026-12-25") =
        TmdbItem(name = "S", firstAirDate = first, lastEpisodeToAir = last, nextEpisodeToAir = next, status = status)
    private fun season(vararg dates: String) = dates.mapIndexed { i, d -> i + 1 to TmdbEpisode(episodeNumber = i + 1, airDate = d) }.toMap()

    @Test
    fun `annonce le prochain episode quand tout est pris`() {
        val item = show(ep(2, "2026-12-25"), ep(3, "2027-01-04"))
        assertNull(seasonToRead(entry("S00E00", "S01E01", "S01E02"), item, today))
        assertEquals("Prochain : S01E03, le 4 janvier", awaitedLine(entry("S00E00", "S01E01", "S01E02"), item, today = today))
        assertEquals("Prochain : S01E03, le 4 janvier", awaitedLine(entry("S00E00", "S01E00"), item, today = today))
        assertEquals("Prochain : S01E03, demain", awaitedLine(entry("S01E02"), show(ep(2, "2026-12-25"), ep(3, "2026-12-27")), today = today))
        assertEquals("Prochain : S01E03, le 1er novembre 2027", awaitedLine(entry("S01E02"), show(ep(2, "2026-12-25"), ep(3, "2027-11-01")), today = today))
    }

    @Test
    fun `un episode sorti mais pas trouve passe avant le prochain`() {
        val item = show(ep(3, "2027-01-04"), ep(4, "2027-01-11"))
        val later = LocalDate.of(2027, 1, 6)
        val known = arrayOf("S00E00", "S01E01", "S01E02")
        val episodes = season("2026-12-25", "2026-12-25", "2027-01-04", "2027-01-11")
        assertEquals(1, seasonToRead(entry(*known), item, later))
        assertEquals("Attendu : S01E03, sorti le 4 janvier, pas encore en VF", awaitedLine(entry(*known, checked = "2027-01-06"), item, episodes, later))
        // Aucun contrôle depuis la sortie, et épisodes de la saison illisibles.
        assertEquals("Attendu : S01E03, sorti le 4 janvier", awaitedLine(entry(*known, checked = "2027-01-03"), item, today = later))
        assertEquals("Attendu : 3 épisodes, S01E01 à S01E03, sortis, pas encore en VF", awaitedLine(entry("S00E00", checked = "2027-01-06"), item, episodes, later))
        // TMDb n'a pas encore fait avancer le prochain épisode.
        assertEquals("Attendu : S01E03, sorti le 4 janvier, pas encore en VF", awaitedLine(entry(*known, checked = "2027-01-06"), show(ep(2, "2026-12-25"), ep(3, "2027-01-04")), episodes, later))
    }

    @Test
    fun `les episodes d'avant l'activation ne sont pas attendus`() {
        val item = show(ep(8, "2026-05-01"), null, first = "2020-01-01")
        assertEquals("Prochain épisode : date inconnue", awaitedLine(entry("S01E07"), item, today = today))
        assertEquals("Série terminée", awaitedLine(entry("S01E07"), item.copy(status = "Ended"), today = today))
        assertEquals("Prochain : S01E09, date inconnue", awaitedLine(entry("S01E08"), item.copy(nextEpisodeToAir = ep(9, null)), today = today))
        assertNull(seasonToRead(entry(pending = true), show(ep(1, "2026-12-25"), null), today))
    }

    @Test
    fun `une serie pas encore commencee a deja sa date de sortie`() {
        assertNull(awaitedLine(entry("S00E00"), show(null, ep(1, "2027-03-01"), first = "2027-03-01"), today = today))
        assertNull(awaitedLine(entry("S00E00"), show(null, null, first = null), today = today))
    }
}
