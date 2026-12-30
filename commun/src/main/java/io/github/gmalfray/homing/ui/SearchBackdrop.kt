package io.github.gmalfray.homing.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/** Image de fond en plein écran, sous un voile sombre : elle passe derrière tout l'écran de recherche. */
@Composable
internal fun VeiledBackdrop(url: String?) {
    Box(Modifier.fillMaxSize().background(TvPalette.Background)) {
        BackdropImage(url)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to TvPalette.Background, 0.45f to TvPalette.Background.copy(alpha = 0.85f), 1f to TvPalette.Background.copy(alpha = 0.2f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to TvPalette.Background.copy(alpha = 0.4f), 0.35f to Color.Transparent, 0.8f to TvPalette.Background)))
    }
}

@Composable
internal fun LauncherClock() {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    WhileVisibleEffect { while (true) { now = LocalDateTime.now(); delay(15_000) } }
    val time = remember(now.hour, now.minute) { now.format(DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)) }
    val date = remember(now.dayOfYear) { now.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)).replaceFirstChar { it.uppercase() } }
    Column(horizontalAlignment = Alignment.End) {
        Text(time, style = MaterialTheme.typography.titleLarge, color = Palette.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        Text(date, style = MaterialTheme.typography.labelMedium, color = Palette.Muted, maxLines = 1, softWrap = false)
    }
}
