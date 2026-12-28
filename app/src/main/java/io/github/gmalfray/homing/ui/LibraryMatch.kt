package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.TmdbItem

/** Normalise un titre pour comparer bibliothèque et TMDb : minuscules, sans accents ni ponctuation. */
fun normalizeTitle(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")
    .lowercase()
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()

/** Identifiants TMDb de ceux de [items] déjà dans la bibliothèque, pour leur pastille. Null si Plex n'a pas répondu. */
internal suspend fun libraryHits(app: HomingApp, items: List<TmdbItem>, settings: AppSettings): Set<Int>? =
    app.titleSearch.ownedAmong(items, settings)?.keys?.mapTo(HashSet()) { it.second }
