package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.tmdb.TmdbEpisode
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.isoDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Saison dont il faut lire les épisodes pour savoir lesquels manquent, ou null si le dernier sorti est déjà pris. */
internal fun seasonToRead(entry: SeriesEntry, item: TmdbItem, today: LocalDate = LocalDate.now()): Int? =
    lastOut(item, today)?.takeIf { it.isMissing(entry) }?.season

/**
 * Ce que Homing attend pour une série : l'épisode sorti mais pas encore pris, sinon le prochain annoncé. [season] : les
 * épisodes de [seasonToRead]. Null si le message du téléchargement auto le dit déjà (série pas encore commencée).
 */
internal fun awaitedLine(entry: SeriesEntry, item: TmdbItem, season: Map<Int, TmdbEpisode> = emptyMap(), today: LocalDate = LocalDate.now()): String? {
    if (item.firstRelease?.isAfter(today) != false) return null
    val last = lastOut(item, today)?.takeIf { it.isMissing(entry) }
    if (last != null) {
        val missing = season.values.map { Aired(last.season, it.episodeNumber, isoDate(it.airDate)) }
            .filter { it.date != null && !it.date.isAfter(today) && it.isMissing(entry) }
            .sortedBy { it.episode }.ifEmpty { listOf(last) }
        // Rien ne dit qu'il manque tant qu'aucun contrôle n'a suivi la sortie.
        val searched = missing.all { it.date!!.isBefore(dayOf(entry.lastCheck)) }
        val several = missing.size > 1
        val names = if (missing.size > NAMED) "${missing.size} épisodes, ${missing.first().key} à ${missing.last().key}" else missing.joinToString(", ") { it.key }
        val out = if (several) "sortis" else "sorti le ${shortDate(missing.first().date!!, today)}"
        return "Attendu : $names, $out" + if (searched) ", pas encore en VF" else ""
    }
    val next = item.nextEpisodeToAir?.takeIf { it.seasonNumber > 0 && isoDate(it.airDate)?.isBefore(today) != true }
        ?: return if (item.status in OVER) "Série terminée" else "Prochain épisode : date inconnue"
    val date = isoDate(next.airDate)
    val day = when (date) {
        null -> "date inconnue"
        today -> "aujourd'hui"
        today.plusDays(1) -> "demain"
        else -> "le ${shortDate(date, today)}"
    }
    return "Prochain : ${episodeKey(next.seasonNumber, next.episodeNumber)}, $day"
}

private data class Aired(val season: Int, val episode: Int, val date: LocalDate?) {
    val key get() = episodeKey(season, episode)

    /** Un épisode d'avant l'activation n'est pas attendu, sauf pour une série suivie avant sa sortie. */
    fun isMissing(entry: SeriesEntry): Boolean = date != null && !entry.baselinePending &&
        key !in entry.known && episodeKey(season, 0) !in entry.known &&
        (TrackedShow.UNRELEASED in entry.known || (entry.addedAt > 0 && !date.isBefore(dayOf(entry.addedAt))))
}

/** Dernier épisode sorti. TMDb peut laisser un moment en « prochain » un épisode de la veille. */
private fun lastOut(item: TmdbItem, today: LocalDate): Aired? {
    val episode = item.nextEpisodeToAir?.takeIf { isoDate(it.airDate)?.isBefore(today) == true } ?: item.lastEpisodeToAir ?: return null
    return Aired(episode.seasonNumber, episode.episodeNumber, isoDate(episode.airDate)).takeIf { it.season > 0 && it.date?.isAfter(today) == false }
}

private fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/** L'année n'est dite que si elle peut tromper. */
private fun shortDate(date: LocalDate, today: LocalDate): String {
    val day = if (date.dayOfMonth == 1) "1er" else date.dayOfMonth.toString()
    val near = date.isAfter(today.minusMonths(6)) && date.isBefore(today.plusMonths(6))
    return "$day ${date.format(DateTimeFormatter.ofPattern(if (near) "MMMM" else "MMMM yyyy", Locale.FRENCH))}"
}

/** Au-delà, les épisodes manquants sont comptés au lieu d'être nommés. */
private const val NAMED = 2
private val OVER = setOf("Ended", "Canceled")
