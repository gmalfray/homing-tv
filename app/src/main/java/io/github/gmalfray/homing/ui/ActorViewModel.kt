package io.github.gmalfray.homing.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.RecentMap
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Contenu de la page d'un acteur. */
internal class ActorState {
    var person by mutableStateOf<TmdbPerson?>(null)
    var credits by mutableStateOf<List<TmdbItem>>(emptyList())
    /** Titres déjà dans la bibliothèque ; null tant que la recherche n'a pas abouti. */
    var inLibrary by mutableStateOf<Set<Int>?>(null)
    var error by mutableStateOf<String?>(null)
}

/** Page d'un acteur, hors de la composition : au retour d'une fiche, tout est déjà là. */
internal class ActorViewModel(private val app: HomingApp, private val name: String) : ViewModel() {
    val state = memory.getOrPut(name) { ActorState() }
    private var job: Job? = null

    fun load(settings: AppSettings) {
        if ((state.person != null && state.inLibrary != null) || job?.isActive == true) return
        if (!settings.tmdbReady) {
            state.error = "Ajoute ta clé API TMDb dans Réglages pour voir les acteurs."
            return
        }
        job = viewModelScope.launch {
            if (state.person == null) runCatching {
                val id = app.tmdb.personId(name) ?: throw IllegalStateException("Acteur introuvable sur TMDb")
                coroutineScope {
                    val person = async { app.tmdb.person(id) }
                    val credits = async { app.tmdb.personCredits(id) }
                    // Portrait et filmographie d'un bloc : la page ne se remplit pas en deux temps.
                    val loaded = person.await() to credits.await()
                    state.person = loaded.first
                    state.credits = loaded.second
                    state.error = null
                }
            }.onFailure {
                if (it is CancellationException) throw it
                state.error = it.readable()
            }
            // Repère ce que la bibliothèque Plex possède déjà, pour pastiller chaque affiche sans clic.
            if (settings.plexReady && state.credits.isNotEmpty() && state.inLibrary == null) {
                runCatching { libraryHits(app, state.credits, settings) }.reported("Acteur · Bibliothèque")
                    .onSuccess { state.inLibrary = it }
            }
        }
    }

    private companion object {
        val memory = RecentMap<String, ActorState>(12)
    }
}
