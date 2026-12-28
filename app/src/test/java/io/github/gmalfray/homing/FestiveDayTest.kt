package io.github.gmalfray.homing

import io.github.gmalfray.homing.ui.Festivity
import io.github.gmalfray.homing.ui.easterSunday
import io.github.gmalfray.homing.ui.festiveDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FestiveDayTest {
    private fun on(month: Int, day: Int, year: Int = 2026) = festiveDay(LocalDate.of(year, month, day))

    @Test fun `Noël dure les 24 et 25 décembre, chacun avec son souhait`() {
        assertEquals(Festivity.CHRISTMAS to "Joyeux réveillon", on(12, 24)?.let { it.festivity to it.greeting })
        assertEquals(Festivity.CHRISTMAS to "Joyeux Noël", on(12, 25)?.let { it.festivity to it.greeting })
    }

    @Test fun `le Nouvel An passe d'une année à l'autre`() {
        assertEquals(Festivity.NEW_YEAR to "Bon réveillon", on(12, 31)?.let { it.festivity to it.greeting })
        assertEquals(Festivity.NEW_YEAR to "Bonne année 2027", on(1, 1, 2027)?.let { it.festivity to it.greeting })
    }

    @Test fun `chaque autre fête a son jour`() {
        assertEquals(Festivity.VALENTINE, on(2, 14)?.festivity)
        assertEquals(Festivity.MUSIC, on(6, 21)?.festivity)
        assertEquals(Festivity.BASTILLE, on(7, 14)?.festivity)
        assertEquals(Festivity.HALLOWEEN, on(10, 31)?.festivity)
    }

    @Test fun `Pâques change de date chaque année, et dure jusqu'au lundi`() {
        val sundays = mapOf(2024 to (3 to 31), 2025 to (4 to 20), 2026 to (4 to 5), 2027 to (3 to 28), 2028 to (4 to 16), 2038 to (4 to 25))
        sundays.forEach { (year, day) -> assertEquals(LocalDate.of(year, day.first, day.second), easterSunday(year)) }
        assertEquals(Festivity.EASTER, on(3, 28, 2027)?.festivity)
        assertEquals(Festivity.EASTER, on(3, 29, 2027)?.festivity)
        assertNull(on(3, 27, 2027))
        assertNull(on(3, 30, 2027))
    }

    @Test fun `aucun décor les autres jours`() {
        listOf(12 to 23, 12 to 26, 12 to 30, 1 to 2, 11 to 24, 1 to 25).forEach { (m, d) -> assertNull("$d/$m", on(m, d)) }
    }
}
