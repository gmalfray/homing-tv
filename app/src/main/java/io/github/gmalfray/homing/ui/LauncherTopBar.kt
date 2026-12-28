package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Shop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.data.weather.WeatherNow
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// --- Barre du haut ---

/**
 * Barre du haut du launcher : bouton du menu caché, onglets (Accueil, Applications, Replay) et raccourci
 * Play Store à gauche, puis météo, cloche (s'il y a des notifications), mise à jour (s'il y en a une), loupe, engrenage, profil et horloge à droite. Les bibliothèques sont dans le menu caché.
 */
@Composable
internal fun LauncherTopBar(
    /** Onglet des applications installées : launcher seulement. */
    showApps: Boolean,
    /** Reçoit le focus sur « Accueil » quand il n'y a pas de rangée d'applications pour le prendre. */
    homeFocus: FocusRequester?,
    showReplay: Boolean,
    weather: WeatherNow?,
    onApps: () -> Unit,
    onReplay: () -> Unit,
    /** Ouvre le Play Store ; null s'il n'est pas sur l'appareil, et le raccourci disparaît. */
    onPlayStore: (() -> Unit)?,
    /** Nombre de notifications du système ; la cloche n'est là que s'il y en a. */
    notifications: Int,
    onNotifications: () -> Unit,
    /** Nouvelle version de Homing à installer ; null s'il n'y en a pas, et le bouton disparaît. */
    onUpdate: (() -> Unit)?,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onProfile: (() -> Unit)?,
    onMenu: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 22.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Rappelle que le menu existe ; un double appui sur Gauche l'ouvre de partout.
        TvIconButton(Icons.Default.Menu, "Menu", onMenu, size = 38.dp, iconSize = 20.dp)
        Spacer(Modifier.width(8.dp))
        // Onglets dans une rangée pondérée et scrollable : le groupe de droite (loupe, météo, réglages,
        // horloge) garde toujours sa taille, et les onglets cèdent de la place plutôt que l'horloge.
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopTab("Accueil", selected = true, homeFocus?.let { Modifier.focusRequester(it) } ?: Modifier) {}
            if (showApps) {
                Spacer(Modifier.width(2.dp))
                TopTab("Applications", selected = false, onClick = onApps)
            }
            if (showReplay) {
                Spacer(Modifier.width(2.dp))
                TopTab("Replay", selected = false, onClick = onReplay)
            }
            // Une icône plutôt qu'un onglet avec texte : avec Replay et la météo, la barre est déjà bien remplie.
            if (onPlayStore != null) {
                Spacer(Modifier.width(6.dp))
                TvIconButton(Icons.Default.Shop, "Play Store", onPlayStore, size = 38.dp, iconSize = 20.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        weather?.let {
            WeatherBadge(it, cityMaxWidth = CITY_MAX_WIDTH - EXTRA_BUTTON * (listOf(notifications > 0, onUpdate != null).count { it }))
            Spacer(Modifier.width(14.dp))
        }
        if (notifications > 0) {
            NotificationBell(notifications, onNotifications)
            Spacer(Modifier.width(12.dp))
        }
        if (onUpdate != null) {
            UpdateButton(onUpdate)
            Spacer(Modifier.width(12.dp))
        }
        // Loupe (recherche Homing : bibliothèque Plex + fiches TMDb), engrenage (panneau de
        // réglages) et profil, regroupés à droite.
        SystemBar(
            onSearch = onSearch,
            onSettings = onSettings,
            onProfile = onProfile,
        )
        Spacer(Modifier.width(14.dp))
        LauncherClock()
    }
}

@Composable
internal fun TopTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(22.dp), focusedScale = 1f, focusBorderColor = TvPalette.Focus) { focused ->
        Box(
            Modifier
                .background(if (selected) TvPalette.Focus else if (focused) TvPalette.VeilFocused else Color.Transparent)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) TvPalette.OnFocus else Palette.Text,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

/** Une ville au nom long est abrégée : la place va d'abord aux onglets, qui doivent tous tenir. */
private val CITY_MAX_WIDTH = 160.dp

/** Place que la ville cède à chaque bouton occasionnel, cloche ou mise à jour (44 dp et sa marge). */
private val EXTRA_BUTTON = 56.dp

@Composable
internal fun WeatherBadge(weather: WeatherNow, cityMaxWidth: Dp = CITY_MAX_WIDTH) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(weather.emoji, style = MaterialTheme.typography.titleLarge)
        Column(horizontalAlignment = Alignment.Start) {
            Text(weather.temperature, style = MaterialTheme.typography.titleMedium, color = Palette.Text, fontWeight = FontWeight.SemiBold)
            Text(weather.city, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = cityMaxWidth))
        }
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
