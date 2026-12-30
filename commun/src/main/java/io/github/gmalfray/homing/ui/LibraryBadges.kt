package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.search.TitleSearch
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tracking.TrackedShow
import kotlinx.coroutines.delay

/**
 * Reconnaît les titres suivis, sur cet appareil ou sur un autre du même compte : leur vignette porte l'horloge bleue.
 */
@Composable
internal fun rememberFollowed(): (MediaKind, Int) -> Boolean {
    val app = LocalApp.current
    val keys by app.trackingRepo.followedKeys.collectAsStateWithLifecycle(initialValue = emptySet())
    return remember(keys) { { kind, tmdbId -> TrackedShow.keyFor(kind, tmdbId) in keys } }
}

/** Une seule pastille par vignette : ce qu'on a déjà, puis ce qu'on peut prendre tout de suite, puis ce qu'on attend. */
internal fun libraryBadge(owned: Boolean, downloadable: Boolean, followed: Boolean): LibraryBadge? = when {
    owned -> LibraryBadge.IN_LIBRARY
    downloadable -> LibraryBadge.DOWNLOAD
    followed -> LibraryBadge.FOLLOWED
    else -> null
}

/**
 * Pastille là où la présence sur l'indexeur n'est pas vérifiée titre par titre (titres associés, filmographie,
 * recherche) : la flèche n'y est qu'une supposition, l'horloge d'un titre suivi passe donc avant.
 */
internal fun unverifiedBadge(owned: Boolean, indexer: Boolean, followed: Boolean): LibraryBadge? =
    libraryBadge(owned, downloadable = indexer && !followed, followed = followed)

/**
 * Pastille de chaque affiche TMDb : « dans ta bibliothèque », « à télécharger » si l'indexeur l'a, « suivi » si on
 * l'attend, rien sinon.
 *
 * [released] vient du flux de l'indexeur : disponible d'office. [others] y est cherché titre par titre, sauf ce
 * que la bibliothèque possède. Aucune pastille tant que la bibliothèque n'a pas répondu, pour ne pas annoncer
 * « à télécharger » à tort.
 */
@Composable
internal fun rememberLibraryBadges(
    settings: AppSettings,
    released: List<TmdbItem>,
    others: List<TmdbItem> = emptyList(),
): (TmdbItem) -> LibraryBadge? {
    val app = LocalApp.current
    var owned by remember(settings.plexServerUrl) { mutableStateOf<Set<Pair<MediaKind, Int>>?>(null) }
    val followed = rememberFollowed()
    val found by app.availability.found.collectAsStateWithLifecycle()
    // Relu à chaque retour sur l'écran, puis régulièrement : un téléchargement a pu rejoindre la bibliothèque
    // entre-temps, et l'accueil peut rester affiché des heures.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, released, others, settings.plexServerUrl, settings.plexReady, settings.indexerReady) {
        val titles = released + others
        if (titles.isEmpty()) return@LaunchedEffect
        val sure = released.mapTo(HashSet()) { it.kind to it.id }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val answer = app.titleSearch.ownedAmong(titles, settings)?.keys
                answer?.let { known ->
                    owned = known
                    app.availability.check(others.filter { (it.kind to it.id).let { id -> id !in known && id !in sure } }, settings)
                }
                // Plex muet : redemandé vite, pour que les pastilles reviennent avec lui.
                delay(if (answer == null) AUTO_RETRY_MS else TitleSearch.INDEX_TTL_MS)
            }
        }
    }
    return remember(owned, found, released, followed, settings.indexerReady) {
        val downloadable = found + released.map { it.kind to it.id }
        val badge: (TmdbItem) -> LibraryBadge? = { item ->
            val id = item.kind to item.id
            owned?.let {
                libraryBadge(id in it, settings.indexerReady && id in downloadable, followed(item.kind, item.id))
            }
        }
        badge
    }
}
