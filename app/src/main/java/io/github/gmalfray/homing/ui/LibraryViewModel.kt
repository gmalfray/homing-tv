package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.RecentMap
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Tri et filtres Plex d'une grille. */
internal data class LibraryQuery(val sort: LibrarySort, val genreKey: String?, val unwatched: Boolean)

/** Pages déjà chargées pour un tri et des filtres donnés. */
internal class LibraryPages {
    val items = mutableStateListOf<PlexItem>()
    var total by mutableIntStateOf(-1)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

/**
 * Contenu d'une bibliothèque, hors de la composition : au retour d'une fiche, la grille est déjà remplie et
 * garde sa position. Chaque combinaison de tri et de filtres a ses propres pages : une réponse en retard ne
 * se mélange pas à une autre grille.
 */
internal class LibraryViewModel(private val app: HomingApp, private val library: PlexDirectory) : ViewModel() {
    val genres = mutableStateListOf<PlexDirectory>()
    private val pages = RecentMap<LibraryQuery, LibraryPages>(4)

    init {
        viewModelScope.launch {
            genres.addAll(runCatching { app.plex.genres(library) }.reported("Bibliothèque · Plex genres").getOrDefault(emptyList()))
        }
    }

    fun pages(query: LibraryQuery): LibraryPages = pages.getOrPut(query) { LibraryPages() }

    fun loadMore(query: LibraryQuery) {
        val p = pages(query)
        if (p.loading || (p.total >= 0 && p.items.size >= p.total)) return
        p.loading = true
        viewModelScope.launch {
            val result = runCatching { app.plex.libraryPage(library, p.items.size, PAGE_SIZE, query.sort.token, query.filters()) }
                .reported("Bibliothèque · Plex libraryPage")
            ensureActive()
            result.onSuccess { (page, count) ->
                p.items.addAll(page)
                // Une page vide arrête le chargement même si le total annoncé est plus grand.
                p.total = if (page.isEmpty()) p.items.size else count
                p.error = null
            }.onFailure { p.error = it.readable() }
            p.loading = false
        }
    }

    /**
     * Au retour sur l'écran : remet à jour sur place l'état « vu » de ce qui est affiché, sans vider la grille.
     * Si la composition de la liste a changé (titre ajouté, ou sorti du filtre), elle est remplacée d'un bloc.
     */
    fun refresh(query: LibraryQuery) {
        val p = pages(query)
        val size = p.items.size
        if (p.loading || size == 0) return
        p.loading = true
        viewModelScope.launch {
            val result = runCatching { app.plex.libraryPage(library, 0, size, query.sort.token, query.filters()) }
                .reported("Bibliothèque · Plex mise à jour")
            ensureActive()
            result.onSuccess { (page, count) ->
                if (page.map { it.ratingKey } == p.items.map { it.ratingKey }) {
                    page.forEachIndexed { i, item -> if (p.items[i] != item) p.items[i] = item }
                } else {
                    androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                        p.items.clear()
                        p.items.addAll(page)
                        p.total = count
                    }
                }
            }
            p.loading = false
        }
    }

    private fun LibraryQuery.filters(): Map<String, String> = buildMap {
        genreKey?.let { put("genre", it) }
        if (unwatched) put("unwatched", "1")
    }

    private companion object {
        const val PAGE_SIZE = 120
    }
}
