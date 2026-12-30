package io.github.gmalfray.homing.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tracking.SeriesEntry
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tracking.SharedList
import io.github.gmalfray.homing.data.tracking.SharedTitle
import io.github.gmalfray.homing.data.tracking.ShowTracker
import io.github.gmalfray.homing.data.tracking.TAKEN_PREFIX
import io.github.gmalfray.homing.data.tracking.Taken
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.data.tracking.TrackingRepository
import io.github.gmalfray.homing.data.tracking.awaitedLine
import io.github.gmalfray.homing.data.tracking.seasonToRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Nom du bouton. Abrégé sur téléphone, comme dans la barre du bas : le mot entier se coupe sous l'icône. */
@Composable
private fun trackLabel() = if (LocalIsPhone.current) "Téléch. auto" else "Téléchargement auto"

/** Bouton bascule « Téléchargement auto », relié au magasin de suivi. */
@Composable
fun TrackButton(trackKey: String, build: () -> TrackedShow, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val followed by app.trackingRepo.followedKeys.collectAsStateWithLifecycle(initialValue = emptySet())
    val isTracked = trackKey in followed
    val name = trackLabel()
    val known by remember(trackKey) { app.sharedLists.taken(trackKey) }.collectAsStateWithLifecycle(initialValue = Taken())
    // Redemandé à chaque ouverture de la fiche : l'autre compte a pu le désactiver depuis.
    LaunchedEffect(trackKey, isTracked) { if (!isTracked) app.sharedLists.check(trackKey) }
    val taken = known.takeIf { it.taken && !isTracked }
    if (taken != null) {
        CircleActionButton(
            Icons.Default.Bookmark,
            if (LocalIsPhone.current) shortTakenLabel(taken) else taken.label.orEmpty(),
            { Toast.makeText(app, takenMessage(taken), Toast.LENGTH_LONG).show() },
            modifier,
            dimmed = true,
        )
        return
    }
    CircleActionButton(
        Icons.Default.Bookmark,
        when {
            !isTracked -> name
            // Sur une seule ligne, comme l'autre libellé : la fiche ne bouge pas quand on appuie.
            LocalIsPhone.current -> "Auto activé"
            else -> "$name activé"
        },
        {
            app.scope.launch {
                if (isTracked) {
                    app.trackingRepo.unfollow(trackKey)
                } else {
                    val result = app.trackingRepo.follow(build())
                    val own = app.settings.current().trackingUrl.isNotBlank()
                    val message = when {
                        result == TrackingRepository.Follow.DONE -> followedMessage(trackKey)
                        result == TrackingRepository.Follow.TAKEN -> takenMessage(app.sharedLists.taken(trackKey).first())
                        result == TrackingRepository.Follow.OUTDATED -> "Le service en ligne doit être mis à jour pour les films."
                        own -> "Ton service en ligne est plein."
                        else -> "Le service par défaut est limité. Pour ajouter plus de titres, branche le tien dans les Réglages."
                    }
                    withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
                }
            }
        },
        modifier,
        active = isTracked,
    )
}

/** Ce que Homing va faire, dit au moment où on active le téléchargement auto. */
internal fun followedMessage(trackKey: String): String =
    if (TrackedShow.isMovieKey(trackKey)) "Homing le téléchargera dès qu'il sera disponible en français."
    else "Homing téléchargera les nouveaux épisodes en français."

/** Libellé du téléphone, sur une seule ligne pour que la fiche ne bouge pas : un nom long est laissé au message. */
internal fun shortTakenLabel(taken: Taken): String =
    taken.by?.let { "Pris par $it" }?.takeIf { it.length <= 14 } ?: TAKEN_PREFIX

/** Pourquoi le bouton est grisé. Une liste privée ne donne pas de nom. */
internal fun takenMessage(taken: Taken): String =
    "${taken.by ?: "Quelqu'un de ton serveur Plex"} a déjà ce titre en téléchargement auto. Il arrivera pour tout le monde."

/** Épisode attendu de chaque série, gardé d'une ouverture de l'écran à l'autre pour que les lignes ne bougent pas. */
private val awaitedLines = mutableStateMapOf<String, String?>()

/** Lit la fiche TMDb de chaque série : une date de sortie se décale souvent. */
/** Heure de la dernière lecture de chaque ligne « épisode attendu » : un retour sur l'écran ne les redemande pas. */
private val awaitedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

/** Une date de diffusion bouge rarement : la ligne est relue au plus toutes les 30 minutes. */
private const val AWAITED_FRESH_MS = 30 * 60_000L

private suspend fun loadAwaited(app: HomingApp, entries: List<SeriesEntry>) = coroutineScope {
    val now = System.currentTimeMillis()
    entries.forEach { entry ->
        val id = awaitedId(entry) ?: return@forEach
        if (entry.key in awaitedLines && now - (awaitedAt[entry.key] ?: 0L) < AWAITED_FRESH_MS) return@forEach
        awaitedAt[entry.key] = now
        launch {
            val item = runCatching { app.tmdb.detail(MediaKind.TV, id, fresh = true) }.reported("Téléchargement auto · épisode attendu").getOrNull()
                ?: app.tmdb.cachedDetail(MediaKind.TV, id)
            val season = item?.let { seasonToRead(entry, it) }?.let { app.tmdb.seasonEpisodes(id, it) }.orEmpty()
            awaitedLines[entry.key] = item?.let { awaitedLine(entry, it, season) }
        }
    }
}

private fun awaitedId(entry: SeriesEntry): Int? = if (TrackedShow.isMovieKey(entry.key)) null else TrackedShow.tmdbIdOf(entry.key)

private fun lastCheckLabel(entry: SeriesEntry, nowMs: Long): String {
    if (entry.lastCheck == 0L) return "jamais vérifié"
    val minutes = (nowMs - entry.lastCheck) / 60000
    val ago = when {
        minutes < 1 -> "à l'instant"
        minutes < 60 -> "il y a $minutes min"
        minutes < 1440 -> "il y a ${minutes / 60} h"
        else -> "il y a ${minutes / 1440} j"
    }
    return "vérifié $ago"
}

/** Ce que dit l'écran après « Tout vérifier » : un contrôle qui n'a pas pu se faire n'annonce pas « rien de nouveau ». */
internal fun checkSummary(outcome: ShowTracker.Outcome): String {
    val grabbed = if (outcome.grabbed > 0) "${outcome.grabbed} téléchargement(s) lancé(s)." else null
    return when {
        outcome.elsewhere -> "Un autre appareil s'occupe des téléchargements auto : le contrôle se fait là-bas."
        outcome.failures > 0 -> listOfNotNull(grabbed, "Contrôle incomplet.", outcome.cause?.readable()).joinToString(" ")
        else -> grabbed ?: "Contrôle terminé, rien de nouveau."
    }
}

@Composable
fun TrackingScreen(settings: AppSettings, scaffold: NavScaffoldFn, onOpenLibrary: (String) -> Unit, onOpenDiscover: (MediaKind, Int) -> Unit = { _, _ -> }) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    // Reflet local pour réagir aux bascules ; la liste affichée vient du repository (partagée si service prêt).
    val local by app.trackingRepo.localFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    // La dernière liste connue s'affiche aussitôt, puis se met à jour sur place.
    var entries by remember { mutableStateOf(app.trackingRepo.lastEntries) }
    var checking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeIsError by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val shared by app.sharedLists.view.collectAsStateWithLifecycle(initialValue = null)
    // Listes des autres dépliées, par nom : repliées au départ, l'écran reste lisible à plusieurs.
    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }

    // Ligne à sélectionner après un retrait : la sélection était sur la ligne disparue.
    var refocus by remember { mutableStateOf<String?>(null) }

    suspend fun reload(fresh: Boolean = false) { entries = app.trackingRepo.entries(fresh) }

    fun unfollow(key: String) {
        val keys = entries.orEmpty().map { it.key }
        val index = keys.indexOf(key)
        scope.launch {
            app.trackingRepo.unfollow(key)
            reload(fresh = true)
            if (entries.orEmpty().none { it.key == key }) refocus = keys.getOrNull(index + 1) ?: keys.getOrNull(index - 1)
        }
    }

    LaunchedEffect(local, settings.trackingReady) { reload() }
    LaunchedEffect(entries, settings.tmdbReady) { if (settings.tmdbReady) loadAwaited(app, entries.orEmpty()) }
    // Un film téléchargé depuis le dernier contrôle quitte la liste sans attendre le suivant.
    LaunchedEffect(Unit) { if (app.tracker.removeDownloaded()) reload() }

    LaunchedEffect(Unit) { app.sharedLists.refresh(fresh = false) }

    fun setHidden(hidden: Boolean) {
        scope.launch {
            if (!app.sharedLists.setHidden(hidden)) Toast.makeText(app, "Le service en ligne ne répond pas. Rien n'a changé.", Toast.LENGTH_LONG).show()
        }
    }

    fun openTitle(key: String) {
        TrackedShow.tmdbIdOf(key)?.let { onOpenDiscover(if (TrackedShow.isMovieKey(key)) MediaKind.MOVIE else MediaKind.TV, it) }
    }

    fun checkAll() {
        if (checking) return
        checking = true
        notice = null
        scope.launch {
            val outcome = runCatching { app.tracker.checkAll() }.getOrElse { ShowTracker.Outcome(failures = 1, cause = it) }
            notice = checkSummary(outcome)
            noticeIsError = outcome.failures > 0
            reload(fresh = true)
            checking = false
        }
    }

    val list = entries
    val listState = rememberLazyListState()
    val isPhone = LocalIsPhone.current
    HideClockWhen { listState.canScrollBackward }
    scaffold(Routes.TRACKING, true) {
        when {
            list == null -> CardListSkeleton(122.dp, Modifier.padding(top = 72.dp))
            list.isEmpty() && shared?.others.isNullOrEmpty() -> CenterMessage(
                "Aucun téléchargement auto. Ouvre la fiche d'une série ou d'un film à venir et choisis « ${trackLabel()} » : Homing le téléchargera en français sur la seedbox dès qu'il arrive.",
            )
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 12.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("header") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.returnsToTop(listState).padding(bottom = 8.dp)) {
                        PillButton(if (checking) "Vérification…" else "Tout vérifier maintenant", { checkAll() }, icon = Icons.Default.Refresh, enabled = !checking)
                        if (!isPhone) shared?.let { view -> SharingButton(view.hidden) { setHidden(!view.hidden) } }
                        notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (noticeIsError) Palette.Danger else Palette.Good, modifier = Modifier.weight(1f, fill = false)) }
                        if (!settings.indexerReady || !settings.delugeReady) {
                            Text("Indexeur ou Deluge non configuré", style = MaterialTheme.typography.bodyMedium, color = Palette.Danger)
                        }
                    }
                }
                // Téléphone : les deux boutons ne tiennent pas côte à côte.
                if (isPhone) shared?.let { view ->
                    item("sharing") { Box(Modifier.padding(bottom = 8.dp)) { SharingButton(view.hidden) { setHidden(!view.hidden) } } }
                }
                if (list.isEmpty()) item("none") {
                    Text("Tu n'as aucun téléchargement auto.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.padding(vertical = 12.dp))
                }
                items(list, key = { it.key }) { entry ->
                    TrackedRow(
                        entry, settings, now,
                        takenBy = shared?.handled?.takeIf { entry.key in it }?.let { Taken(true, it[entry.key]) },
                        onOpen = {
                            if (entry.plexRatingKey != null) onOpenLibrary(entry.plexRatingKey) else openTitle(entry.key)
                        },
                        onUnfollow = { unfollow(entry.key) },
                        takeFocus = refocus == entry.key,
                        onFocusTaken = { refocus = null },
                    )
                }
                val others = shared?.others.orEmpty()
                if (others.isNotEmpty()) item("others") {
                    Text("Sur le même serveur Plex", style = MaterialTheme.typography.titleMedium, color = Palette.Text, modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
                }
                others.forEachIndexed { index, other ->
                    // Deux comptes peuvent porter le même nom.
                    val id = "${other.name}#${others.take(index).count { it.name == other.name }}"
                    val open = id in opened
                    item("other:$id") { SharedListRow(other, open) { opened = if (open) opened - id else opened + id } }
                    if (open) items(other.titles.sortedBy { it.title.lowercase() }, key = { "other:$id:${it.key}" }) { title -> SharedTitleRow(title) { openTitle(title.key) } }
                }
            }
        }
    }
}

@Composable
private fun TrackedRow(
    entry: SeriesEntry,
    settings: AppSettings,
    now: Long,
    takenBy: Taken?,
    onOpen: () -> Unit,
    onUnfollow: () -> Unit,
    takeFocus: Boolean,
    onFocusTaken: () -> Unit,
) {
    val poster = TmdbClient.poster(entry.tmdbPoster, "w185")
        ?: PlexClient.imageUrl(settings, entry.plexThumb, 185, 278)
    val isPhone = LocalIsPhone.current
    val rowFocus = remember { FocusRequester() }
    LaunchedEffect(takeFocus) {
        if (!takeFocus) return@LaunchedEffect
        if (!isPhone) rowFocus.requestWhenReady()
        onFocusTaken()
    }
    // Télé : le bouton est à côté de la ligne et non dedans, sinon la télécommande ne peut pas l'atteindre.
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        FocusBox(onClick = onOpen, focusedScale = 1.01f, modifier = Modifier.weight(1f).focusRequester(rowFocus)) { focused ->
            Row(
                Modifier.fillMaxWidth().background(if (focused) Palette.Raised else Palette.Surface).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(60.dp).aspectRatio(2f / 3f)) {
                    AsyncImage(
                        model = poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Palette.Raised),
                    )
                    // Avatar Plex du propriétaire posé sur l'affiche : on voit tout de suite à qui est la série.
                    if (!entry.ownerAvatar.isNullOrBlank()) {
                        AsyncImage(
                            model = entry.ownerAvatar,
                            contentDescription = entry.ownerLabel,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(3.dp)
                                .width(24.dp)
                                .aspectRatio(1f)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .border(2.dp, Palette.Beacon, androidx.compose.foundation.shape.CircleShape)
                                .background(Palette.Raised),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val owner = entry.ownerLabel?.takeIf { it.isNotBlank() }
                    Text((if (TrackedShow.isMovieKey(entry.key)) "Film · " else "Série · ") + if (owner == null) "à toi" else "$owner · à toi", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                    // Un titre pas encore sorti n'est pas cherché : seule sa date compte.
                    if (entry.lastCheck > 0 || entry.lastMessage.isBlank()) Text(lastCheckLabel(entry, now), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                    val message = takenBy?.label ?: entry.lastMessage
                    if (message.isNotBlank()) {
                        Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    // La place est gardée pendant la lecture de la date.
                    val awaited = if (entry.key in awaitedLines) awaitedLines[entry.key] else " ".takeIf { settings.tmdbReady && awaitedId(entry) != null }
                    awaited?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                    // Téléphone : sous le texte, pour laisser sa largeur au titre.
                    if (isPhone) PillButton("Désactiver", onUnfollow, Modifier.padding(top = 8.dp))
                }
            }
        }
        if (!isPhone) PillButton("Désactiver", onUnfollow)
    }
}

/** Rend la liste privée, ou la partage avec les autres comptes du serveur Plex. Son libellé dit où on en est. */
@Composable
private fun SharingButton(hidden: Boolean, onToggle: () -> Unit) =
    PillButton(if (hidden) "Partager ma liste" else "Rendre ma liste privée", onToggle, icon = if (hidden) Icons.Default.Group else Icons.Default.Lock)

/** Un autre compte du serveur Plex : son nom et son nombre de titres. L'appui déplie sa liste. */
@Composable
private fun SharedListRow(list: SharedList, open: Boolean, onClick: () -> Unit) {
    FocusBox(onClick = onClick, focusedScale = 1.01f, modifier = Modifier.fillMaxWidth()) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) Palette.Raised else Palette.Surface).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Palette.Raised), contentAlignment = Alignment.Center) {
                Text(list.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                AsyncImage(model = list.avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val count = "${list.titles.size} titre${if (list.titles.size > 1) "s" else ""}"
                Text(if (list.active) count else "$count, sans téléchargement en ce moment", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (open) "Replier" else "Déplier", tint = Palette.Muted)
        }
    }
}

/** Un titre de la liste d'un autre : on peut ouvrir sa fiche, pas le désactiver. */
@Composable
private fun SharedTitleRow(title: SharedTitle, onOpen: () -> Unit) {
    FocusBox(onClick = onOpen, focusedScale = 1.01f, modifier = Modifier.fillMaxWidth().padding(start = 24.dp)) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) Palette.Raised else Palette.Surface).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = TmdbClient.poster(title.poster, "w185"),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(36.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(Palette.Raised),
            )
            Column(Modifier.weight(1f)) {
                Text(title.title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (TrackedShow.isMovieKey(title.key)) "Film" else "Série", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
    }
}
