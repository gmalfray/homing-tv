package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HomeRowPrefs
import io.github.gmalfray.homing.data.freebox.FbxLiveItem
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.TmdbItem

internal sealed interface LaunchRow {
    /** Première carte de la rangée, telle qu'elle s'affiche dans le bandeau quand elle a le focus. */
    fun firstHero(settings: AppSettings, newsSource: String): HeroCard?
    val headKey: String

    /** Ce que la rangée écrit au-dessus d'elle quand le bandeau est à son nom : le complément, jamais une répétition. */
    val headingUnderBanner: String get() = ""

    data class Deck(val items: List<PlexItem>) : LaunchRow {
        override val headKey get() = items.first().ratingKey
        override fun firstHero(settings: AppSettings, newsSource: String) = hero(items.first(), settings)
        fun hero(item: PlexItem, settings: AppSettings) = item.toHeroCard(settings, "Continuer à regarder")
    }
    data class Top(val items: List<PlexItem>) : LaunchRow {
        override val headKey get() = items.first().ratingKey
        override fun firstHero(settings: AppSettings, newsSource: String) = hero(items.first(), settings)
        fun hero(item: PlexItem, settings: AppSettings) = item.toHeroCard(settings, "Les plus vus")
    }
    data class Library(val library: PlexDirectory, val items: List<PlexItem>) : LaunchRow {
        /** Nom complet, tant que le bandeau montre une autre rangée. */
        val title get() = "Récemment ajoutés · ${recentTitle(library)}"
        override val headKey get() = items.first().ratingKey
        override fun firstHero(settings: AppSettings, newsSource: String) = hero(items.first(), settings)
        fun hero(item: PlexItem, settings: AppSettings) = item.toHeroCard(settings, "Récemment ajoutés")
        override val headingUnderBanner get() = recentTitle(library)
    }
    data class Tmdb(val id: String, val title: String, val items: List<TmdbItem>) : LaunchRow {
        override val headKey get() = items.first().let { "${it.kind.path}:${it.id}" }
        override fun firstHero(settings: AppSettings, newsSource: String) = hero(items.first(), newsSource)
        // Badge du hero : la source réelle du feed (ex. « Aujourd'hui sur C411 »), pas forcément le titre
        // de la rangée, pour ne pas répéter « Nouveautés ».
        fun hero(item: TmdbItem, newsSource: String) =
            item.toHero(when (id) { RAIL_NOUVEAUTES -> newsSource; RAIL_SEASON -> SEASON_TITLE; else -> title }, logoRes = null, actionLabel = "") {}
        override val headingUnderBanner get() = when (id) { RAIL_NOUVEAUTES -> title; RAIL_SEASON -> title.substringAfter("$SEASON_TITLE · "); else -> "" }
    }
    data class Upcoming(val title: String, val items: List<UpcomingItem>) : LaunchRow {
        override val headKey get() = items.first().tmdbId.toString()
        override fun firstHero(settings: AppSettings, newsSource: String) = items.first().toHeroCard(title)
    }
    data class Live(val items: List<FbxLiveItem>) : LaunchRow {
        override val headKey get() = items.first().channel
        override fun firstHero(settings: AppSettings, newsSource: String) = items.first().toHeroCard()
    }
}

/** Rangées qui ont du contenu, par identifiant. Une rangée vide ne s'affiche pas, même cochée. */
internal fun buildLaunchRows(feed: LauncherFeed): Map<String, LaunchRow> = buildMap {
    // Les applis favorites sont passées dans la barre du haut : plus de rangée Applis ici.
    if (feed.onDeck.isNotEmpty()) put(RAIL_DECK, LaunchRow.Deck(feed.onDeck))
    if (feed.topWatched.isNotEmpty()) put(RAIL_TOP, LaunchRow.Top(feed.topWatched))
    if (feed.watchlist.isNotEmpty()) put(RAIL_WATCHLIST, LaunchRow.Tmdb(RAIL_WATCHLIST, WATCHLIST_TITLE, feed.watchlist))
    // Un seul rail par intitulé : deux bibliothèques « Films » ne font qu'une rangée.
    val seenTitles = HashSet<String>()
    feed.libraries.forEach { library ->
        if (feed.recents[library.key].orEmpty().isEmpty()) return@forEach
        val title = recentTitle(library)
        if (!seenTitles.add(title)) return@forEach
        val merged = feed.libraries.filter { recentTitle(it) == title }.flatMap { feed.recents[it.key].orEmpty() }
        put(railLib(library.key), LaunchRow.Library(library, merged))
    }
    // Rangées propres au launcher, configurables elles aussi.
    if (feed.nouveautes.isNotEmpty()) put(RAIL_NOUVEAUTES, LaunchRow.Tmdb(RAIL_NOUVEAUTES, "Nouveautés", feed.nouveautes))
    if (feed.live.isNotEmpty()) put(RAIL_LIVE, LaunchRow.Live(feed.live))
    if (feed.upcoming.isNotEmpty()) put(RAIL_UPCOMING, LaunchRow.Upcoming(UPCOMING_TITLE, feed.upcoming))
    if (feed.releases.isNotEmpty()) put(RAIL_RELEASES, LaunchRow.Upcoming(RELEASES_TITLE, feed.releases))
    if (feed.season.items.isNotEmpty()) put(RAIL_SEASON, LaunchRow.Tmdb(RAIL_SEASON, seasonRailTitle(feed.season.pick), feed.season.items))
    if (feed.themedFilms.items.isNotEmpty()) put(RAIL_THEMED_FILMS, LaunchRow.Tmdb(RAIL_THEMED_FILMS, THEMED_FILMS_TITLE, feed.themedFilms.items))
    if (feed.themedShows.items.isNotEmpty()) put(RAIL_THEMED_SHOWS, LaunchRow.Tmdb(RAIL_THEMED_SHOWS, THEMED_SHOWS_TITLE, feed.themedShows.items))
    if (feed.trending.isNotEmpty()) put(RAIL_TRENDING, LaunchRow.Tmdb(RAIL_TRENDING, "Tendances cette semaine", feed.trending))
    if (feed.cinema.isNotEmpty()) put(RAIL_CINEMA, LaunchRow.Tmdb(RAIL_CINEMA, "Au cinéma en ce moment", feed.cinema))
}

/** Une place dans la liste du launcher : la rangée, ou son emplacement vide ([row] null) si elle est attendue. */
internal data class LaunchSlot(val id: String, val row: LaunchRow?)

/**
 * Rangées à afficher, dans l'ordre et avec les masquages choisis dans « Organiser l'accueil ».
 *
 * Au premier chargement, une rangée n'est dévoilée qu'une fois toutes celles du dessus fixées : la page se
 * remplit de haut en bas et rien ne s'insère au-dessus de ce qu'on regarde. Passé le délai d'attente
 * ([LauncherState.late]), les emplacements encore vides s'effacent ; leurs rangées prendront leur place à leur arrivée.
 */
internal fun revealSlots(state: LauncherState, prefs: HomeRowPrefs?): List<LaunchSlot> {
    val rows = buildLaunchRows(state.feed)
    val order = orderedRailIds(allRails(state.feed.libraries, launcherExtras = true), prefs)
    // Bibliothèques inconnues : on ignore encore où tomberont leurs rangées, donc rien n'est fixé.
    var blocked = state.firstLoad && !state.late && SOURCE_LIBRARIES in state.pending
    return order.mapNotNull { id ->
        // Une rangée qui a déjà du contenu (réaffiché du cache) reste en place pendant que sa source répond.
        val waiting = rows[id] == null && (if (id.startsWith("lib:")) SOURCE_RECENTS else id) in state.pending
        when {
            waiting && state.late -> null
            waiting -> {
                if (state.firstLoad) blocked = true
                LaunchSlot(id, null)
            }
            else -> rows[id]?.let { LaunchSlot(id, it.takeUnless { blocked }) }
        }
    }
}
