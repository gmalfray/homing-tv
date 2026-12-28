package io.github.gmalfray.homing

import io.github.gmalfray.homing.ui.actionsPerLine
import io.github.gmalfray.homing.ui.breakable
import io.github.gmalfray.homing.ui.lifeLines
import io.github.gmalfray.homing.ui.shownYear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ScreenRulesTest {
    private val today = LocalDate.of(2026, 12, 28)

    @Test fun lifeDatesAreWrittenInFrench() {
        assertEquals("Naissance : 8 décembre 1861\nDécès : 21 janvier 1938 (76\u00A0ans)", lifeLines("1861-12-08", "1938-01-21", today))
        assertEquals("Naissance : 1er mai 1980 (46\u00A0ans)", lifeLines("1980-05-01", null, today))
        assertEquals("Naissance : 1er mai 1980 (46\u00A0ans)", lifeLines("1980-05-01", "", today))
        assertNull(lifeLines("", null, today))
        assertNull(lifeLines(null, "1938-01-21", today))
    }

    @Test fun aYearWithoutReleasesShowsThemAll() {
        assertEquals(2026, shownYear(2026, listOf(2026, 2024)))
        assertNull(shownYear(2027, listOf(2026, 2024)))
        assertNull(shownYear(null, listOf(2026, 2024)))
    }

    @Test fun noActionButtonIsLeftAlone() {
        assertEquals(listOf(1, 2, 3, 4, 3, 3), (1..6).map(::actionsPerLine))
    }

    @Test fun compoundWordsMayBreakAfterTheirHyphen() {
        assertEquals("Bande-\u200Bannonce", breakable("Bande-annonce"))
        assertEquals("Aucune B.-A.", breakable("Aucune B.-A."))
    }
}
