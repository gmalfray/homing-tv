package io.github.gmalfray.homing.data.search

import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.time.LocalDate
import kotlin.random.Random

/** Genres de film de TMDb, par ordre alphabétique. Ce sont aussi les thèmes au choix de « Ma sélection ». */
internal val MovieGenres = listOf(
    28 to "Action", 16 to "Animation", 12 to "Aventure", 35 to "Comédie", 80 to "Crime", 99 to "Documentaire",
    18 to "Drame", 10751 to "Familial", 14 to "Fantastique", 10752 to "Guerre", 36 to "Histoire", 27 to "Horreur",
    10402 to "Musique", 9648 to "Mystère", 10749 to "Romance", 878 to "Science-fiction", 53 to "Thriller", 37 to "Western",
)

/**
 * Genre de série de TMDb pour chaque thème qui en a un. TMDb en réunit certains (action et aventure, science-fiction et
 * fantastique), et n'en a pas pour l'histoire, l'horreur, la musique, la romance et le thriller.
 */
private val SeriesGenres = mapOf(
    28 to 10759, 16 to 16, 12 to 10759, 35 to 35, 80 to 80, 99 to 99, 18 to 18, 10751 to 10751, 14 to 10765,
    10752 to 10768, 9648 to 9648, 878 to 10765, 37 to 37,
)

/** Genres de TMDb à demander pour ces [themes], en films ou en séries. */
internal fun themeGenres(kind: MediaKind, themes: Set<Int>): Set<Int> =
    if (kind == MediaKind.MOVIE) themes else themes.mapNotNull { SeriesGenres[it] }.toSet()

/** Noms des [themes], dans l'ordre où on les propose. */
internal fun themeNames(themes: Set<Int>): List<String> = MovieGenres.filter { it.first in themes }.map { it.second }

/**
 * Titres de « Ma sélection » pour [day], tirés de [byGenre] (ceux de chaque genre demandé). Chaque genre a sa part,
 * et le tirage change tous les jours, sans bouger dans la journée même si TMDb met ses listes à jour.
 */
internal fun themedSelection(byGenre: Map<Int, List<TmdbItem>>, day: LocalDate, size: Int = 16): List<TmdbItem> {
    fun draw(id: Int) = Random(day.toEpochDay() * 1_000_003 + id).nextInt()
    val piles = byGenre.toSortedMap().entries.sortedBy { draw(it.key) }.map { (_, titles) -> titles.sortedBy { draw(it.id) } }
    return (0 until (piles.maxOfOrNull { it.size } ?: 0)).asSequence()
        .flatMap { rank -> piles.mapNotNull { it.getOrNull(rank) } }
        .distinctBy { it.id }
        .take(size)
        .toList()
}
