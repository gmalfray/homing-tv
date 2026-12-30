package io.github.gmalfray.homing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gmalfray.homing.Routes

private data class PhoneTab(val route: String, val label: String, val icon: ImageVector)

/** Vrai dans une fenêtre d'ordinateur assez large pour ne pas se tenir comme un téléphone. */
@Composable
internal fun wideWindow(): Boolean = ON_COMPUTER && screenSize().width >= 900.dp

private val NewsSections = listOf(
    Section(Routes.DISCOVER, "Dernières sorties", Icons.Default.NewReleases),
    Section(Routes.UPCOMING, "À venir", Icons.Default.Event),
)

/**
 * Chrome de navigation sur téléphone : une barre du bas pour les actions principales et une barre du
 * haut avec la recherche, la diffusion et les réglages. Même signature d'usage que
 * [TvScaffold], pour que les écrans soient identiques des deux côtés.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneScaffold(
    current: String,
    onNavigate: (String) -> Unit,
    onOpenCast: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    val tab = when {
        current == Routes.UPCOMING -> Routes.DISCOVER
        current == Routes.WATCHLIST || current.startsWith("library/") -> Routes.LIBRARIES
        else -> current
    }
    // Fenêtre large d'ordinateur : les onglets à gauche, la hauteur reste au contenu.
    val wide = wideWindow()
    val tabs = listOf(
        PhoneTab(Routes.HOME, "Accueil", Icons.Default.Home),
        PhoneTab(Routes.LIBRARIES, "Bibliothèque", Icons.Default.VideoLibrary),
        PhoneTab(Routes.DISCOVER, "Nouveautés", Icons.Default.NewReleases),
        PhoneTab(Routes.TRACKING, "Téléch. auto", Icons.Default.Bookmark),
        PhoneTab(Routes.DOWNLOADS, if (ON_COMPUTER) "Télécharg." else "Télés", Icons.Default.Download),
    )
    Scaffold(
        containerColor = Palette.Night,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HomingLogo(Modifier.size(30.dp))
                        Text("Homing", color = Palette.Beacon, maxLines = 1)
                    }
                },
                actions = {
                    TopBarLink(Routes.SEARCH, "Recherche", Icons.Default.Search, current, onNavigate)
                    CastButton()
                    TopBarLink(Routes.SETTINGS, "Réglages", Icons.Default.Settings, current, onNavigate)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Palette.Surface,
                    titleContentColor = Palette.Beacon,
                ),
            )
        },
        bottomBar = {
            Column {
                CastBar(onOpen = onOpenCast)
                if (!wide) NavigationBar(containerColor = Palette.Surface) {
                    tabs.forEach { entry ->
                        NavigationBarItem(
                            selected = tab == entry.route,
                            onClick = { if (current != entry.route) onNavigate(entry.route) },
                            icon = { Icon(entry.icon, contentDescription = entry.label) },
                            label = {
                                // Un peu plus serré que le style par défaut : « Bibliothèque » tient en entier.
                                Text(entry.label, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Palette.OnBeacon,
                                selectedTextColor = Palette.Beacon,
                                indicatorColor = Palette.Beacon,
                                unselectedIconColor = Palette.Muted,
                                unselectedTextColor = Palette.Muted,
                            ),
                        )
                    }
                }
            }
        },
    ) { inner ->
        Row(Modifier.fillMaxSize().padding(inner)) {
            if (wide) NavigationRail(containerColor = Palette.Surface) {
                tabs.forEach { entry ->
                    NavigationRailItem(
                        selected = tab == entry.route,
                        onClick = { if (current != entry.route) onNavigate(entry.route) },
                        icon = { Icon(entry.icon, contentDescription = entry.label) },
                        label = { Text(entry.label, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = Palette.OnBeacon,
                            selectedTextColor = Palette.Beacon,
                            indicatorColor = Palette.Beacon,
                            unselectedIconColor = Palette.Muted,
                            unselectedTextColor = Palette.Muted,
                        ),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
            // « Sorties à venir » est le second volet de « Nouveautés ».
            if (tab == Routes.DISCOVER) SectionTabs(NewsSections, current, onNavigate)
            Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

/** Bouton de la barre du haut qui ouvre un écran, teinté quand cet écran est affiché. */
@Composable
private fun TopBarLink(route: String, label: String, icon: ImageVector, current: String, onNavigate: (String) -> Unit) {
    IconButton(onClick = { if (current != route) onNavigate(route) }) {
        Icon(icon, contentDescription = label, tint = if (current == route) Palette.Beacon else Palette.Text)
    }
}
