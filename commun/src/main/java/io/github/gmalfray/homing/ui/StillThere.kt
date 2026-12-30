package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * « Toujours là ? », avant l'épisode [next], quand les épisodes se suivent depuis longtemps sans un geste.
 * [small] : petite fenêtre, sans place pour les boutons.
 */
@Composable
internal fun StillThere(next: String, small: Boolean, onContinue: () -> Unit, onStop: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(small) { if (!small) focus.requestWhenReady() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f))
            // Les tapes à côté des boutons ne vont pas à la vidéo.
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = LocalIsPhone.current) {}
            .focusProperties { onExit = { if (requestedFocusDirection in ARROWS) cancelFocusChange() } }.focusGroup(),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Toujours là ?", style = if (small) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium, color = Palette.Text)
            if (!small) {
                Text(next, style = MaterialTheme.typography.titleMedium, color = Palette.Muted, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvPill("Continuer", onContinue, Modifier.focusRequester(focus), icon = Icons.Default.PlayArrow)
                    TvPill("Arrêter", onStop)
                }
            }
        }
    }
}

internal val ARROWS = setOf(FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right)
