package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.cast.CastCenter
import io.github.gmalfray.homing.data.cast.CastState
import io.github.gmalfray.homing.data.playback.MediaTrack
import io.github.gmalfray.homing.data.playback.SEEK_STEP_MS
import io.github.gmalfray.homing.data.playback.pickAudio
import io.github.gmalfray.homing.data.playback.pickText
import io.github.gmalfray.homing.data.playback.skippableAt
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexStream
import kotlinx.coroutines.delay

/** Icône de diffusion de la barre du haut. Absente sur une télé. */
@Composable
internal fun CastButton() {
    val cast = LocalApp.current.cast ?: return
    val state by cast.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(
            if (state.device != null) Icons.Default.CastConnected else Icons.Default.Cast,
            contentDescription = "Diffuser sur une télé",
            tint = if (state.device != null) Palette.Beacon else Palette.Text,
        )
    }
    if (open) CastPicker(cast) { open = false }
}

/** Choix de l'appareil, ou arrêt de la diffusion en cours. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CastPicker(cast: CastCenter, onClose: () -> Unit) {
    val state by cast.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(cast) {
        cast.startSearch()
        onStopOrDispose { cast.stopSearch() }
    }
    // Relié pendant que la feuille est ouverte : elle a fait son travail.
    val before = remember { state.device }
    LaunchedEffect(state.device) { if (state.device != before) onClose() }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Surface,
    ) {
        CastPickerContent(state, onPick = { cast.connect(it) }, onStop = { cast.disconnect() })
    }
}

@Composable
internal fun CastPickerContent(state: CastState, onPick: (io.github.gmalfray.homing.data.cast.CastDevice) -> Unit, onStop: () -> Unit) {
    // Un appareil met quelques secondes à répondre : on ne dit pas trop tôt qu'il n'y en a pas.
    var searchedLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(SEARCH_MS); searchedLong = true }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val device = state.device
        Text(if (device != null) "Diffusion sur $device" else "Diffuser sur une télé", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
        state.failure?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Danger) }
        if (device != null) {
            PillButton("Arrêter la diffusion", onStop, Modifier.padding(top = 8.dp), icon = Icons.Default.Stop)
            return@Column
        }
        state.devices.forEach { found ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = state.connecting == null) { onPick(found) }.padding(vertical = 14.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Default.Tv, null, tint = Palette.Muted)
                Column(Modifier.weight(1f)) {
                    Text(found.name, style = MaterialTheme.typography.bodyLarge, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    found.model?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (state.connecting == found.id) CircularProgressIndicator(Modifier.size(20.dp), color = Palette.Beacon, strokeWidth = 2.dp)
            }
        }
        if (state.devices.isNotEmpty() && !searchedLong) {
            // La première trouvée ne veut pas dire que la recherche est finie.
            Row(Modifier.padding(vertical = 14.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), color = Palette.Muted, strokeWidth = 2.dp)
                Text("Recherche d'autres télés", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
        if (state.devices.isEmpty()) {
            Text(
                if (searchedLong) "Aucune télé trouvée. Elle doit être allumée, et sur le même Wi-Fi que ce téléphone." else "Recherche des télés",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        }
    }
}

private const val SEARCH_MS = 6_000L

/** Commandes de la vidéo en cours de diffusion, en bas de chaque écran : un appui ailleurs ouvre la télécommande. */
@Composable
internal fun CastBar(modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    val app = LocalApp.current
    val cast = app.cast ?: return
    val state by cast.state.collectAsStateWithLifecycle()
    val settings = app.settings.latest ?: return
    val item = state.item?.takeIf { state.device != null } ?: return
    CastBarContent(
        state, item, PlexClient.imageUrl(settings, item.posterPath, 120, 180), modifier,
        onOpen = { onOpen(item.ratingKey) },
        onToggle = { cast.togglePlay() },
        onSeek = { cast.seekTo(state.positionMs + it) },
        onStop = { cast.disconnect() },
    )
}

@Composable
internal fun CastBarContent(
    state: CastState,
    item: PlexItem,
    poster: String?,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onStop: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Palette.Raised).clickable(onClickLabel = "Ouvrir les commandes", onClick = onOpen).then(modifier)) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(poster, null, Modifier.padding(end = 12.dp).size(32.dp, 48.dp).clip(RoundedCornerShape(4.dp)).background(Palette.Surface), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(item.displayTitle, style = MaterialTheme.typography.titleSmall, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.failure ?: "Sur ${state.device}", style = MaterialTheme.typography.bodySmall, color = if (state.failure != null) Palette.Danger else Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val ready = state.failure == null
            IconButton(onClick = { onSeek(-SEEK_STEP_MS) }, enabled = ready) { Icon(Icons.Default.Replay10, "Reculer de 10 secondes", tint = Palette.Text) }
            IconButton(onClick = onToggle, enabled = ready) {
                if (state.waiting) CircularProgressIndicator(Modifier.size(22.dp), color = Palette.Beacon, strokeWidth = 2.dp)
                else Icon(if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (state.playing) "Pause" else "Lecture", tint = Palette.Text)
            }
            IconButton(onClick = { onSeek(SEEK_STEP_MS) }, enabled = ready) { Icon(Icons.Default.Forward10, "Avancer de 10 secondes", tint = Palette.Text) }
            IconButton(onClick = onStop) { Icon(Icons.Default.Stop, "Arrêter la diffusion", tint = Palette.Text) }
        }
        if (state.durationMs > 0) ProgressLine(state.positionMs.toFloat() / state.durationMs, height = 2.dp)
    }
}

/** Le téléphone en télécommande : la vidéo est sur la télé. [opened] sert tant que la diffusion n'a pas commencé. */
@Composable
internal fun CastRemote(settings: AppSettings, cast: CastCenter, opened: PlexItem, onExit: () -> Unit) {
    val state by cast.state.collectAsStateWithLifecycle()
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(state.item) {
        // Finie, ou arrêtée depuis la télé : il n'y a plus rien à commander.
        if (state.item != null) started = true else if (started && state.device != null) onExit()
    }
    var showPicker by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    HideSystemBars()
    val item = state.item ?: opened
    val app = LocalApp.current
    val logo by produceState(app.knownRailLogo(item), item.ratingKey) { value = runCatching { app.railTitleLogo(item) }.getOrNull() }
    CastRemoteContent(
        settings, state, item, logo,
        PlayerActions(
            onBack = onExit,
            onToggle = { cast.togglePlay() },
            onRestart = { cast.seekTo(0) },
            onSeekBack = { cast.seekTo(state.positionMs - SEEK_STEP_MS) },
            onSeekForward = { cast.seekTo(state.positionMs + SEEK_STEP_MS) },
            onTracks = { showTracks = true },
            onNext = if (state.next != null) ({ cast.playNext() }) else null,
            onCast = { showPicker = true },
        ),
        onSeek = { cast.seekTo(it) },
        onRetry = { cast.retry() },
        onStop = { cast.disconnect() },
    )
    if (showPicker) CastPicker(cast) { showPicker = false }
    val playing = state.item
    if (showTracks && playing != null) {
        androidx.activity.compose.BackHandler { showTracks = false }
        CastTracks(settings, state, playing, onChoose = { showTracks = false; cast.choose(it) }, onClose = { showTracks = false })
    }
}

@Composable
internal fun CastRemoteContent(
    settings: AppSettings,
    state: CastState,
    item: PlexItem,
    logo: String?,
    actions: PlayerActions,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
) {
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val playFocus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(PlexClient.imageUrl(settings, item.backdropPath, 1280, 720), null, Modifier.fillMaxSize().alpha(0.35f), contentScale = ContentScale.Crop)
        val failure = state.failure
        if (failure != null) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 480.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(failure, style = MaterialTheme.typography.titleMedium, color = Palette.Text, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Réessayer", onRetry, icon = Icons.Default.Replay)
                    PillButton("Lire ici", onStop, icon = Icons.Default.Smartphone)
                }
                if (state.trace.isNotEmpty()) Text(state.trace.joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
            return@Box
        }
        PlayerControls(
            PlayerStatus(
                item.displayTitle, item.subtitle.takeIf { it.isNotBlank() }, logo,
                isPlaying = state.playing, waiting = state.waiting, positionMs = state.positionMs, scrubMs = scrubMs,
                durationMs = state.durationMs, loaded = 0f, preview = null, casting = true,
            ),
            PlayerActions(
                actions.onBack, actions.onToggle, actions.onRestart, actions.onSeekBack, actions.onSeekForward,
                onScrub = { scrubMs = it },
                onScrubEnd = { scrubMs?.let(onSeek); scrubMs = null },
                onTracks = actions.onTracks, onNext = actions.onNext, onCast = actions.onCast,
            ),
            playFocus, barFocused = false,
        )
        Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 76.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CastLine(Icons.Default.CastConnected, if (state.playing || state.positionMs > 0 && !state.waiting) "Diffusion sur ${state.device}" else "Préparation sur ${state.device}")
            if (state.textRefused) Text("Sous-titres indisponibles pour cette diffusion", style = MaterialTheme.typography.bodySmall, color = Palette.Muted, textAlign = TextAlign.Center)
            item.skippableAt(state.positionMs, state.durationMs)?.let { credits ->
                PillButton("Passer le générique", { onSeek(credits.end) }, icon = Icons.Default.Forward10)
            }
        }
    }
}

@Composable
private fun CastLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = Palette.Beacon, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pistes du fichier telles que Plex les connaît : c'est lui qui les prépare pour la télé. */
@Composable
private fun CastTracks(settings: AppSettings, state: CastState, item: PlexItem, onChoose: (io.github.gmalfray.homing.data.playback.TrackChoice) -> Unit, onClose: () -> Unit) {
    val streams = item.media.firstOrNull()?.parts?.firstOrNull()?.streams.orEmpty()
    val audios = streams.filter { it.streamType == PlexStream.AUDIO }.map { it.toTrack() }
    val texts = streams.filter { it.streamType == PlexStream.TEXT }.map { it.toTrack() }
    val choice = state.choice
    val heard = pickAudio(audios, settings.frenchAudio, choice) ?: audios.indexOfFirst { it.selected }.coerceAtLeast(0)
    val shown = pickText(texts, audios.getOrNull(heard), settings.subtitleMode, choice).takeUnless { state.textRefused }
    fun MediaTrack.name() = trackLabel(language, label)
    TrackSheet(
        audio = audios.mapIndexed { i, track -> TrackLine(track.name(), i == heard) { onChoose(choice.copy(audio = track.toPref())) } },
        text = texts.mapIndexed { i, track -> TrackLine(track.name(), i == shown) { onChoose(choice.copy(text = track.toPref(), textOff = false)) } },
        onNoText = { onChoose(choice.copy(text = null, textOff = true)) },
        onClose = onClose,
    )
}
