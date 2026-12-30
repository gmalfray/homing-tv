package io.github.gmalfray.homing.ui

import androidx.compose.foundation.layout.size
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.search.SeasonalPick
import io.github.gmalfray.homing.data.search.seasonalPick
import io.github.gmalfray.homing.data.search.themeGenres
import io.github.gmalfray.homing.data.search.themedSelection
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** Films de la sélection [pick] ; vide hors saison. */
@Serializable
internal data class SeasonFilms(val pick: SeasonalPick? = null, val items: List<TmdbItem> = emptyList())

/** Films de saison du jour, pour une rangée de l'accueil. */
internal suspend fun loadSeason(app: HomingApp): SeasonFilms =
    seasonalPick(LocalDate.now())?.let { SeasonFilms(it, app.tmdb.seasonal(it).take(16)) } ?: SeasonFilms()

/** Films ou séries de « Ma sélection », avec les [themes] pour lesquels ils ont été choisis. */
@Serializable
internal data class ThemedTitles(val themes: Set<Int> = emptySet(), val items: List<TmdbItem> = emptyList())

/** Titres du jour pour les thèmes choisis ; vide si aucun ne l'est, ou si TMDb n'a pas de genre de série pour eux. */
internal suspend fun loadThemed(app: HomingApp, kind: MediaKind, themes: Set<Int>): ThemedTitles =
    ThemedTitles(themes, themedSelection(app.tmdb.byGenre(kind, themeGenres(kind, themes)), LocalDate.now()))

/** La même liste avec [item] remis à sa [place], sauf s'il y est déjà. */
internal fun List<PlexItem>.putBack(item: PlexItem, place: Int): List<PlexItem> =
    if (any { it.ratingKey == item.ratingKey }) this else toMutableList().apply { add(place.coerceIn(0, size), item) }

/** Pourquoi un titre est resté dans « Continuer à regarder ». */
internal fun removalFailure(item: PlexItem, error: Throwable): String =
    if (error is HttpException && error.code == 404) {
        "Ton serveur Plex ne sait pas retirer un titre sans effacer sa progression."
    } else {
        "« ${item.displayTitle} » n'a pas été retiré. ${error.readable()}"
    }

/** Pourquoi l'accueil est vide : la cause réseau si elle est connue, jamais le message technique d'une exception. */
internal fun plexFailure(e: Throwable): String = when (e) {
    is UnknownHostException, is SocketTimeoutException, is ConnectException -> e.readable()
    else -> "Ton serveur Plex n'a pas répondu correctement."
}

internal fun recentTitle(library: PlexDirectory): String = when (library.type) {
    "movie" -> "Films"
    "show" -> "Séries TV"
    else -> library.title
}

internal fun interleave(a: List<TmdbItem>, b: List<TmdbItem>): List<TmdbItem> {
    val out = ArrayList<TmdbItem>(a.size + b.size)
    for (i in 0 until maxOf(a.size, b.size)) {
        if (i < a.size) out.add(a[i])
        if (i < b.size) out.add(b[i])
    }
    return out
}
