package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lecture arrêtée par un échec : ce qu'on en dit, et de quoi la reprendre là où elle en était. */
internal class PlayerFailure(val message: String, val item: PlexItem?, val positionMs: Long?, val retryAlone: Boolean)

/** Dit ce qui bloque la lecture. Plex coupé, elle repart toute seule dès qu'il répond, pendant quelques minutes. */
@Composable
internal fun PlayerFailureMessage(failure: PlayerFailure, onRetry: () -> Unit, onExit: () -> Unit) {
    val app = LocalApp.current
    val focus = remember { FocusRequester() }
    val currentOnRetry by rememberUpdatedState(onRetry)
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    WhileVisibleEffect(failure) {
        if (!failure.retryAlone) return@WhileVisibleEffect
        repeat(RETRY_CHECKS) {
            delay(RETRY_CHECK_MS)
            if (runCatching { app.plex.libraries() }.isSuccess) { currentOnRetry(); return@WhileVisibleEffect }
        }
    }
    val resume = failure.positionMs?.takeIf { it > 0 }?.let { " La lecture reprendra à ${clock(it)}." }.orEmpty()
    CenterMessage(failure.message + resume) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PillButton("Réessayer", onRetry, Modifier.focusRequester(focus), icon = Icons.Default.Replay)
            PillButton("Retour", onExit)
        }
    }
}

internal const val RETRY_CHECK_MS = 5_000L

internal const val RETRY_CHECKS = 60

/** Position d'arrêt que Plex n'a pas encore reçue. */
internal var pendingStop: Job? = null

/** Dit à Plex où la lecture s'est arrêtée. S'il est coupé, on insiste quelques minutes : la reprise en dépend. */
internal fun reportStop(app: HomingApp, item: PlexItem, positionMs: Long, durationMs: Long) {
    pendingStop?.cancel()
    pendingStop = app.scope.launch {
        repeat(STOP_TRIES) {
            if (runCatching { app.plex.reportTimeline(item, "stopped", positionMs, durationMs) }.reported("Lecteur · Plex reportTimeline").isSuccess) return@launch
            delay(STOP_RETRY_MS)
        }
    }
}

internal const val STOP_TRIES = 20

internal const val STOP_RETRY_MS = 15_000L

/** En deçà, une mise en tampon passe inaperçue. */
internal const val SPINNER_DELAY_MS = 500L

/** Contrôles cachés : écart de position au-delà duquel l'écran du lecteur est mis à jour. */
internal const val HIDDEN_POSITION_MS = 5_000L

/** Temps laissé à la lecture avant de chercher la fin des dialogues. */
internal const val SPEECH_END_DELAY_MS = 8_000L

/** Gros rond translucide côté tapé, avec le cumul de secondes (« 10 s », « 20 s »…). */
@Composable
internal fun SeekFeedback(side: Int, amount: Int) {
    if (side == 0) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (side < 0) Arrangement.Start else Arrangement.End) {
            Box(
                Modifier.padding(horizontal = 48.dp).size(120.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        if (side < 0) Icons.Default.Replay10 else Icons.Default.Forward10,
                        contentDescription = null, tint = Palette.Text, modifier = Modifier.size(40.dp),
                    )
                    Text("$amount s", style = MaterialTheme.typography.labelLarge, color = Palette.Text)
                }
            }
        }
    }
}

/** Libellé lisible d'une piste : langue en français, complétée du label du flux s'il apporte autre chose. */
internal fun trackLabel(language: String?, name: String?): String {
    val lang = language?.takeIf { it.isNotBlank() && it != "und" }?.let { code ->
        java.util.Locale(code).getDisplayLanguage(java.util.Locale.FRENCH)
            .replaceFirstChar { it.uppercase() }
            .takeIf { it.isNotBlank() }
    }
    val label = name?.takeIf { it.isNotBlank() }
    return when {
        label != null && lang != null && !label.contains(lang, ignoreCase = true) -> "$lang · $label"
        else -> label ?: lang ?: "Piste"
    }
}

/** Une piste proposée au choix. */
internal class TrackLine(val label: String, val selected: Boolean, val onPick: () -> Unit)

/** Feuille latérale de choix des pistes audio et des sous-titres, façon lecteur TV. Sans [onSubtitleDelay], pas de décalage. */
@Composable
internal fun TrackSheet(
    audio: List<TrackLine>,
    text: List<TrackLine>,
    onNoText: () -> Unit,
    onClose: () -> Unit,
    subtitleDelayMs: Long = 0,
    onSubtitleDelay: ((Long) -> Unit)? = null,
    sound: List<TrackLine> = emptyList(),
) {
    val textDisabled = text.none { it.selected }
    val firstRow = remember { FocusRequester() }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            // Retour ferme du premier coup : sans cela, le premier appui ne ferait qu'enlever la sélection.
            .onKeyEvent { ev ->
                if (ev.key != Key.Back) return@onKeyEvent false
                if (ev.type == KeyEventType.KeyUp) onClose()
                true
            }
            // La sélection ne sort pas de la feuille vers les contrôles du dessous : Retour la ferme.
            .focusProperties { onExit = { if (requestedFocusDirection in ARROWS) cancelFocusChange() } }
            .focusGroup()
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            Modifier.fillMaxHeight().widthIn(max = 440.dp)
                .background(Palette.Surface.copy(alpha = 0.98f))
                .padding(horizontal = 24.dp, vertical = 28.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Audio et sous-titres", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            Spacer(Modifier.height(10.dp))
            if (audio.isNotEmpty()) {
                TrackSectionTitle("Audio")
                audio.forEachIndexed { i, line ->
                    TrackRow(line.label, line.selected, if (i == 0) Modifier.focusRequester(firstRow) else Modifier, line.onPick)
                }
                Spacer(Modifier.height(14.dp))
                if (sound.isNotEmpty()) {
                    TrackSectionTitle("Son")
                    sound.forEach { TrackRow(it.label, it.selected, Modifier, it.onPick) }
                    Spacer(Modifier.height(14.dp))
                }
            }
            TrackSectionTitle("Sous-titres")
            TrackRow("Désactivés", textDisabled, if (audio.isEmpty()) Modifier.focusRequester(firstRow) else Modifier, onNoText)
            text.forEach { TrackRow(it.label, it.selected, Modifier, it.onPick) }
            if (!textDisabled && onSubtitleDelay != null) {
                Spacer(Modifier.height(14.dp))
                TrackSectionTitle("Décalage des sous-titres")
                Text(subtitleDelayLabel(subtitleDelayMs), Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyLarge, color = Palette.Text)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Plus tôt", { onSubtitleDelay(subtitleDelayMs - SUBTITLE_STEP_MS) })
                    PillButton("Plus tard", { onSubtitleDelay(subtitleDelayMs + SUBTITLE_STEP_MS) })
                }
            }
        }
    }
    LaunchedEffect(Unit) { firstRow.requestWhenReady() }
}

/** « Affichés 0,75 s plus tard ». */
internal fun subtitleDelayLabel(delayMs: Long): String {
    if (delayMs == 0L) return "Aucun"
    val seconds = "%.2f".format(java.util.Locale.FRENCH, kotlin.math.abs(delayMs) / 1000f).trimEnd('0').trimEnd(',')
    return "Affichés $seconds s plus ${if (delayMs > 0) "tard" else "tôt"}"
}

@Composable
internal fun TrackSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.Muted, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
internal fun TrackRow(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), focusedScale = 1.02f) { focused ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (focused) Palette.Focus else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = if (focused) Palette.OnFocus else Palette.Beacon,
                modifier = Modifier.size(20.dp).alpha(if (selected) 1f else 0f),
            )
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused) Palette.OnFocus else Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal const val SUBTITLE_STEP_MS = 250L

internal const val SUBTITLE_MAX_MS = 10_000L

internal fun playerTitle(item: PlexItem): String = if (item.type == "episode") item.grandparentTitle ?: item.title else item.title

internal fun playerSubtitle(item: PlexItem): String? = when (item.type) {
    "episode" -> item.subtitle.takeIf { it.isNotBlank() }
    else -> item.year?.toString()
}

internal fun nextEpisodeTag(ep: PlexItem): String? =
    if (ep.parentIndex != null && ep.index != null) "S${ep.parentIndex} · E${ep.index}" else null
