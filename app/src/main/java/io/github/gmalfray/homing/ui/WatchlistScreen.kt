package io.github.gmalfray.homing.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.watchlist.WatchlistEntry
import io.github.gmalfray.homing.data.watchlist.WatchlistTitle
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Âge au-delà duquel une fiche ouverte relit la watchlist, modifiable depuis un autre appareil. */
private const val BUTTON_MAX_AGE_MS = 5 * 60_000L

/** Bouton bascule « Ma liste » d'une fiche : ajoute le titre à la watchlist Plex, ou l'en retire. */
@Composable
fun WatchlistButton(title: WatchlistTitle, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val context = LocalContext.current
    val list by app.watchlist.flow.collectAsStateWithLifecycle(initialValue = null)
    val saved = list.orEmpty().any(title::matches)
    var busy by remember { mutableStateOf(false) }
    // Hors de la composition : quitter la fiche n'interrompt pas la lecture en cours.
    LaunchedEffect(Unit) { app.scope.launch { app.watchlist.refresh(BUTTON_MAX_AGE_MS) } }
    CircleActionButton(
        if (saved) Icons.Default.PlaylistAddCheck else Icons.Default.PlaylistAdd,
        if (saved) "Dans ma liste" else "Ma liste",
        {
            if (!busy) {
                busy = true
                app.scope.launch(Dispatchers.Main) {
                    app.watchlist.set(title, wanted = !saved).onFailure { toast(context, it) }
                    busy = false
                }
            }
        },
        modifier,
        active = saved,
    )
}

private fun toast(context: Context, error: Throwable) =
    Toast.makeText(context, watchlistError(error), Toast.LENGTH_LONG).show()

private fun watchlistError(error: Throwable): String =
    if (error is HttpException) {
        if (error.code == 401) "Plex refuse l'accès à ta liste : relie ton compte dans les Réglages." else error.readable()
    } else {
        error.readable()
    }

/** « Ma liste » : la watchlist du compte Plex, que les titres soient sur le serveur ou non. */
@Composable
fun WatchlistScreen(
    settings: AppSettings,
    scaffold: NavScaffoldFn,
    onOpen: (route: String) -> Unit,
) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Null tant que la watchlist n'a jamais été lue : ne pas annoncer une liste vide avant de le savoir.
    val entries by app.watchlist.flow.collectAsStateWithLifecycle(initialValue = null)
    val followed = rememberFollowed()
    var error by remember { mutableStateOf<Throwable?>(null) }
    // Titre à retirer, via l'appui long : la watchlist est celle de tous les appareils, on demande avant.
    var removing by remember { mutableStateOf<WatchlistEntry?>(null) }
    // Titre qui vient d'être retiré, et sa place : sa carte emporte le focus, on le rend à celle qui la remplace.
    var removedAt by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val neighbour = removedAt?.takeIf { (id, _) -> entries.orEmpty().none { it.id == id } }
        ?.let { (_, index) -> entries.orEmpty().getOrNull(index.coerceAtMost(entries.orEmpty().lastIndex))?.id }
    val neighbourFocus = remember { FocusRequester() }
    LaunchedEffect(neighbour) {
        if (neighbour == null) return@LaunchedEffect
        neighbourFocus.requestWhenReady()
        removedAt = null
    }
    var opening by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(settings.plexAccountToken) { error = app.watchlist.refresh().exceptionOrNull() }
    // Liste encore affichée mais pas à jour : relue toute seule. Sans liste, le message d'échec s'en charge.
    AutoRetry(error != null) { error = app.watchlist.refresh().exceptionOrNull() }

    fun open(entry: WatchlistEntry) {
        if (opening?.isActive == true) return
        opening = scope.launch {
            val route = app.watchlistRoute(entry)
            if (route != null) onOpen(route)
            else Toast.makeText(context, "Pas de fiche disponible pour ce titre.", Toast.LENGTH_LONG).show()
        }
    }

    removing?.let { entry ->
        RemoveFromWatchlistPanel(
            title = entry.title,
            onConfirm = {
                removing = null
                removedAt = entries.orEmpty().indexOfFirst { it.id == entry.id }.takeIf { it >= 0 }?.let { entry.id to it }
                app.scope.launch(Dispatchers.Main) { app.watchlist.remove(entry).onFailure { toast(context, it) } }
            },
            onClose = { removing = null },
        )
    }

    scaffold(Routes.WATCHLIST, true) {
        Column(Modifier.fillMaxSize()) {
            // Au téléphone, le volet choisi au-dessus dit déjà où l'on est.
            if (!LocalIsPhone.current) Text(
                "Ma liste",
                style = MaterialTheme.typography.headlineMedium,
                color = Palette.Text,
                modifier = Modifier.padding(start = LocalScreenPadding.current, top = 12.dp, bottom = 4.dp),
            )
            val failure = error
            val list = entries
            if (failure != null && !list.isNullOrEmpty()) {
                Text(
                    "Liste non actualisée. ${watchlistError(failure)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                    modifier = Modifier.padding(start = LocalScreenPadding.current, bottom = 4.dp),
                )
            }
            Box(Modifier.fillMaxSize()) {
                if (list.isNullOrEmpty() && failure != null) {
                    FailureMessage(watchlistError(failure), autoRetry = false) { scope.launch { error = app.watchlist.refresh().exceptionOrNull() } }
                } else if (list == null) {
                    PosterGridSkeleton()
                } else if (list.isEmpty()) {
                    CenterMessage("Ta watchlist Plex est vide. Ajoute un film ou une série à voir depuis sa fiche.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(150.dp),
                        contentPadding = PaddingValues(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 8.dp, bottom = 40.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        items(list, key = { it.id }) { entry ->
                            WatchlistCard(
                                entry,
                                onClick = { open(entry) },
                                onRemove = { removing = entry },
                                followed = followed(entry.kind, entry.tmdbId ?: 0),
                                cardModifier = if (entry.id == neighbour) Modifier.focusRequester(neighbourFocus) else Modifier,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchlistCard(
    entry: WatchlistEntry,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    followed: Boolean,
    cardModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        FocusBox(onClick = onClick, onLongClick = onRemove, modifier = cardModifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Palette.Raised)) {
                AsyncImage(
                    model = entry.poster,
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (followed) LibraryBadgeView(LibraryBadge.FOLLOWED, Modifier.align(Alignment.BottomEnd))
            }
        }
        Text(
            entry.title,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        entry.year?.let {
            Text(it.toString(), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
}
