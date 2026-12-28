package io.github.gmalfray.homing.ui

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.plex.PlexDirectory

private class MenuEntry(val route: String, val label: String, val icon: ImageVector)

/** Entrées du menu, par groupes séparés d'un espace. */
private fun menuGroups(libraries: List<PlexDirectory>): List<List<MenuEntry>> = listOf(
    listOf(
        MenuEntry(Routes.HOME, "Accueil", Icons.Default.Home),
        MenuEntry(Routes.SEARCH, "Recherche", Icons.Default.Search),
    ),
    libraries.map { MenuEntry(Routes.library(it.key), it.title, iconForLibrary(it.type, it.title)) },
    listOf(
        MenuEntry(Routes.DISCOVER, "Nouveautés", Icons.Default.NewReleases),
        MenuEntry(Routes.UPCOMING, "Sorties à venir", Icons.Default.Event),
        MenuEntry(Routes.TRACKING, "Téléchargements auto", Icons.Default.Bookmark),
        MenuEntry(Routes.WATCHLIST, "Ma liste", Icons.Default.Bookmarks),
        MenuEntry(Routes.DOWNLOADS, "Téléchargements", Icons.Default.Download),
        MenuEntry(Routes.SETTINGS, "Réglages", Icons.Default.Settings),
    ),
).filter { it.isNotEmpty() }

private const val SLIDE_MS = 160
private val MENU_WIDTH = 300.dp

/**
 * Menu caché : il glisse par-dessus l'écran, sans rien décaler. Droite ou Retour le referment. Choisir
 * l'entrée de l'écran courant ([current]) le referme aussi, sans appeler [onNavigate].
 */
@Composable
internal fun HiddenMenu(current: String, libraries: List<PlexDirectory>, onNavigate: (String) -> Unit, onClose: () -> Unit) {
    val animated = !LocalApp.current.lowEnd
    val slide = remember { Animatable(if (animated) 0f else 1f) }
    var open by remember { mutableStateOf(true) }
    val close = { open = false }
    LaunchedEffect(open) {
        if (animated) slide.animateTo(if (open) 1f else 0f, tween(SLIDE_MS))
        if (!open) onClose()
    }
    val selected = remember { FocusRequester() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Le menu dessine son propre voile : celui du système assombrirait tout l'écran d'un coup.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
        }
        Box(
            Modifier.fillMaxSize()
                .onPreviewKeyEvent { e ->
                    val right = e.key == Key.DirectionRight
                    if (right && e.type == KeyEventType.KeyDown) close()
                    right
                }
                .pointerInput(Unit) { detectTapGestures { close() } },
        ) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = slide.value }
                    .background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.8f), 0.7f to Color.Black.copy(alpha = 0.35f))),
            )
            Column(
                Modifier.fillMaxHeight().width(MENU_WIDTH)
                    .graphicsLayer { translationX = (slide.value - 1f) * size.width }
                    .background(TvPalette.Background)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    Modifier.padding(start = 6.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HomingLogo(Modifier.size(40.dp))
                    Text("Homing", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                }
                menuGroups(libraries).forEachIndexed { i, group ->
                    if (i > 0) Spacer(Modifier.height(8.dp))
                    group.forEach { entry ->
                        val isCurrent = entry.route == current
                        MenuItem(
                            entry,
                            isCurrent,
                            onClick = { if (isCurrent) close() else onNavigate(entry.route) },
                            modifier = if (isCurrent) Modifier.focusRequester(selected) else Modifier,
                        )
                    }
                }
            }
        }
        LaunchedEffect(Unit) { selected.requestWhenReady() }
    }
}

/** Une entrée : blanche quand elle est sélectionnée, voile léger sur celle de l'écran courant. */
@Composable
private fun MenuItem(entry: MenuEntry, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusBox(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp), focusedScale = 1f, focusBorderColor = Color.Transparent) { focused ->
        val foreground = if (focused) TvPalette.OnFocus else Palette.Text
        Row(
            Modifier.fillMaxWidth()
                .background(if (focused) TvPalette.Focus else if (current) TvPalette.Veil else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(entry.icon, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
            Text(
                entry.label,
                style = MaterialTheme.typography.titleMedium,
                color = foreground,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
