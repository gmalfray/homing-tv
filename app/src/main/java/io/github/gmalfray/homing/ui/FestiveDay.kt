package io.github.gmalfray.homing.ui

import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import java.time.Month

/** Fête que Homing décore, avec les couleurs des ampoules de sa guirlande. */
enum class Festivity(internal val bulbs: List<Color>) {
    CHRISTMAS(listOf(Color(0xFFFF5252), Color(0xFF69F0AE), Color(0xFF40C4FF), Color(0xFFFF8A65), Color(0xFFFFC107))),
    NEW_YEAR(listOf(Color(0xFFFFB23E), Color(0xFFFFE9B0))),
    VALENTINE(listOf(Color(0xFFFF4D6D), Color(0xFFFFB3C1))),
    EASTER(listOf(Color(0xFFFFF0A3), Color(0xFFB8F2C9), Color(0xFFBFD7FF), Color(0xFFFFC8DD))),
    MUSIC(listOf(Color(0xFFC79BFF), Color(0xFF40C4FF), Color(0xFFFFC107), Color(0xFFFF6BB5))),
    BASTILLE(listOf(Color(0xFF4D7CFF), Color(0xFFFFFFFF), Color(0xFFFF4D4D))),
    HALLOWEEN(listOf(Color(0xFFFF8A1F), Color(0xFFA259FF))),
}

/** Un jour décoré, et ce que Homing souhaite ce jour-là. */
data class FestiveDay(val festivity: Festivity, val greeting: String)

/** Décor du jour, null un jour ordinaire. */
internal fun festiveDay(date: LocalDate): FestiveDay? = when (date.month to date.dayOfMonth) {
    Month.DECEMBER to 24 -> FestiveDay(Festivity.CHRISTMAS, "Joyeux réveillon")
    Month.DECEMBER to 25 -> FestiveDay(Festivity.CHRISTMAS, "Joyeux Noël")
    Month.DECEMBER to 31 -> FestiveDay(Festivity.NEW_YEAR, "Bon réveillon")
    Month.JANUARY to 1 -> FestiveDay(Festivity.NEW_YEAR, "Bonne année ${date.year}")
    Month.FEBRUARY to 14 -> FestiveDay(Festivity.VALENTINE, "Joyeuse Saint-Valentin")
    Month.JUNE to 21 -> FestiveDay(Festivity.MUSIC, "Bonne Fête de la musique")
    Month.JULY to 14 -> FestiveDay(Festivity.BASTILLE, "Bon 14 juillet")
    Month.OCTOBER to 31 -> FestiveDay(Festivity.HALLOWEEN, "Joyeux Halloween")
    else -> easterSunday(date.year).let { easter ->
        // Le dimanche et le lundi de Pâques.
        if (date == easter || date == easter.plusDays(1)) FestiveDay(Festivity.EASTER, "Joyeuses Pâques") else null
    }
}

/** Dimanche de Pâques du calendrier grégorien (algorithme de Meeus). */
internal fun easterSunday(year: Int): LocalDate {
    val a = year % 19
    val b = year / 100
    val c = year % 100
    val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val n = h + l - 7 * m + 114
    return LocalDate.of(year, n / 31, n % 31 + 1)
}
