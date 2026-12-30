package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.TmdbItem

/** Identifiants TMDb de ceux de [items] déjà dans la bibliothèque, pour leur pastille. Null si Plex n'a pas répondu. */
internal suspend fun libraryHits(app: HomingApp, items: List<TmdbItem>, settings: AppSettings): Set<Int>? =
    app.titleSearch.ownedAmong(items, settings)?.keys?.mapTo(HashSet()) { it.second }
