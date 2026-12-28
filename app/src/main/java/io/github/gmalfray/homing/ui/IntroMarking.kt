package io.github.gmalfray.homing.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.playback.INTRO_LENGTH_MS
import io.github.gmalfray.homing.data.plex.PlexMarker
import kotlinx.coroutines.delay

/** Relevé d'un générique de début : son début, puis sa fin, puis l'envoi. [failure] dit pourquoi l'étape n'est pas passée. */
internal data class IntroMarking(
    val startMs: Long? = null,
    val endMs: Long? = null,
    val sending: Boolean = false,
    val sent: Boolean = false,
    val failure: String? = null,
) {
    /** Le générique relevé, une fois ses deux bouts marqués. */
    val intro get() = if (startMs != null && endMs != null) PlexMarker("intro", startMs, endMs) else null

    /** Marque le début, ou la fin s'il est déjà placé. Une fin impossible est refusée sans perdre le début. */
    fun at(positionMs: Long): IntroMarking = when {
        startMs == null -> copy(startMs = positionMs, failure = null)
        positionMs - startMs < INTRO_LENGTH_MS.first -> copy(failure = "La fin doit venir au moins 5 secondes après le début.")
        positionMs - startMs > INTRO_LENGTH_MS.last -> copy(failure = "Un générique dure 3 min 20 au plus.")
        else -> copy(endMs = positionMs, failure = null)
    }
}

/** Pourquoi TheIntroDB n'a pas pris un relevé, ou une clé. */
internal fun introRefusal(error: Throwable, inSettings: Boolean = false): String = when ((error as? HttpException)?.code) {
    401, 403 -> if (inSettings) "TheIntroDB refuse cette clé." else "TheIntroDB refuse ta clé : vérifie-la dans les Réglages."
    400, 404, 409, 422 -> "TheIntroDB n'a pas accepté ce générique."
    else -> error.readable()
}

/** Marque un générique à la seconde près : la vidéo reste visible au-dessus, les boutons la déplacent. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IntroMarkingPanel(
    mark: IntroMarking,
    positionMs: Long,
    isPlaying: Boolean,
    onStep: (Long) -> Unit,
    onToggle: () -> Unit,
    onMark: () -> Unit,
    onRestart: () -> Unit,
    onSend: (PlexMarker) -> Unit,
    onClose: () -> Unit,
) {
    val main = remember { FocusRequester() }
    val intro = mark.intro
    val close by rememberUpdatedState(onClose)
    BackHandler(onBack = onClose)
    // Le bouton principal de chaque étape est sélectionné : OK suffit pour avancer.
    LaunchedEffect(intro == null) { main.requestWhenReady() }
    LaunchedEffect(mark.sent) { if (mark.sent) { delay(SENT_MS); close() } }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0.5f to Color.Transparent, 0.75f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.9f)),
        ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = LocalScreenPadding.current, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when {
                    mark.sent -> "Merci, générique envoyé"
                    intro != null -> "Générique de ${clock(intro.start)} à ${clock(intro.end)}"
                    mark.startMs == null -> "Place la vidéo au début du générique"
                    else -> "Début à ${clock(mark.startMs)}. Place la vidéo à la fin"
                },
                style = MaterialTheme.typography.titleLarge, color = Palette.Text,
            )
            val detail = when {
                mark.failure != null -> mark.failure
                mark.sent -> null
                intro != null -> "Il sera publié sur TheIntroDB, avec ton compte."
                else -> clock(positionMs)
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = if (mark.failure != null) Palette.Danger else Palette.Text.copy(alpha = 0.8f)) }
            if (!mark.sent) FlowRow(
                Modifier.fillMaxWidth().focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (intro == null) {
                    TvPill(if (mark.startMs == null) "Début ici" else "Fin ici", onMark, Modifier.focusRequester(main), icon = Icons.Default.Flag)
                    TvPill("-10 s", { onStep(-10_000) })
                    TvPill("-1 s", { onStep(-1_000) })
                    TvPill(if (isPlaying) "Pause" else "Lecture", onToggle, icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow)
                    TvPill("+1 s", { onStep(1_000) })
                    TvPill("+10 s", { onStep(10_000) })
                } else {
                    TvPill(if (mark.sending) "Envoi en cours" else "Envoyer", { if (!mark.sending) onSend(intro) }, Modifier.focusRequester(main))
                    TvPill("Recommencer", { if (!mark.sending) onRestart() })
                }
                // Un envoi parti ne s'annule plus.
                if (!mark.sending) TvPill("Annuler", onClose)
            }
        }
    }
}

/** Temps d'affichage du merci. */
private const val SENT_MS = 2_500L
