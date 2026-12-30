package io.github.gmalfray.homing

import java.util.Locale

fun formatSize(bytes: Long): String {
    if (bytes <= 0) return ""
    val units = listOf("o", "Ko", "Mo", "Go", "To")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit < 3) String.format(Locale.FRANCE, "%.0f %s", value, units[unit])
    else String.format(Locale.FRANCE, "%.1f %s", value, units[unit])
}

/** Durée d'un média, par exemple « 1 h 52 » ou « 47 min ». */
fun formatDuration(millis: Long?): String {
    val minutes = (millis ?: return "") / 60000
    if (minutes <= 0) return ""
    return if (minutes >= 60) "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}" else "$minutes min"
}

/**
 * Âge minimum d'une classification brute (TMDb ou Plex : « fr/tp », « 16 », « -12 », « PG-13 »…).
 * Renvoie 0 pour tout public, l'âge pour une restriction, ou null si inconnu.
 */
fun ageRatingOf(raw: String?): Int? {
    val c = raw?.substringAfterLast('/')?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
    return when {
        c in listOf("U", "TP", "G", "0", "TOUS PUBLICS", "TOUS", "TV-Y", "TV-G", "ALL", "E") -> 0
        c in listOf("X", "NC-17", "NC17", "R18", "TV-MA", "ADULTS") -> 18
        else -> c.filter { it.isDigit() }.toIntOrNull()
    }
}

/** Classification lisible pour une fiche : « Tous publics », « 10+ », « 16+ », « 18+ ». */
fun ageLabel(raw: String?): String? = ageRatingOf(raw)?.let { if (it <= 0) "Tous publics" else "$it+" }

/** Classification compacte pour un badge d'affiche : « 16+ »… (« Tous » pour le tout public). */
fun ageBadgeLabel(raw: String?): String? = ageRatingOf(raw)?.let { if (it <= 0) "Tous" else "$it+" }

/** Temps restant d'un téléchargement, par exemple « 12 min » ou « 2 h 05 ». */
fun formatEta(seconds: Long): String = when {
    seconds <= 0 -> ""
    seconds < 60 -> "moins d'une minute"
    seconds < 3600 -> "${seconds / 60} min"
    seconds < 86400 -> "${seconds / 3600} h ${((seconds % 3600) / 60).toString().padStart(2, '0')}"
    else -> "${seconds / 86400} j"
}

/** Date en toutes lettres : « 4 mars 2027 », « 1er mai 2027 ». */
fun longDate(date: java.time.LocalDate): String {
    val day = if (date.dayOfMonth == 1) "1er" else date.dayOfMonth.toString()
    return "$day ${date.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.FRENCH))}"
}
