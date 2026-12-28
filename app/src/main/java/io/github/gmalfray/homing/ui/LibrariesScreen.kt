package io.github.gmalfray.homing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexDirectory

/** Volet d'un écran du téléphone, choisi dans [SectionTabs]. */
internal data class Section(val key: String, val label: String, val icon: ImageVector)

/**
 * Onglet « Bibliothèque » du téléphone : les bibliothèques Plex puis « Ma liste » en haut, le contenu du volet
 * choisi dessous. Chaque volet garde son tri, ses filtres et sa position quand on passe de l'un à l'autre.
 *
 * [libraries] vaut null tant que Plex n'a pas répondu ; [selectedKey] est le dernier volet ouvert.
 */
@Composable
fun LibrariesScreen(
    settings: AppSettings,
    libraries: List<PlexDirectory>?,
    failed: Boolean,
    selectedKey: String?,
    scaffold: NavScaffoldFn,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val saved = rememberSaveableStateHolder()
    // Le cadre est déjà posé autour des volets : ils n'affichent que leur contenu.
    val bare: NavScaffoldFn = { _, _, body -> body() }
    scaffold(Routes.LIBRARIES, true) {
        if (libraries == null) {
            LibrarySkeleton()
            return@scaffold
        }
        // Sans bibliothèque, un volet à leur place porte le message, et « Ma liste » reste accessible.
        val sections = libraries.map { Section(it.key, it.title, iconForLibrary(it.type, it.title)) }
            .ifEmpty { listOf(Section(NO_LIBRARY, "Bibliothèques", Icons.Default.VideoLibrary)) } +
            Section(Routes.WATCHLIST, "Ma liste", Icons.Default.Bookmarks)
        // Une bibliothèque retenue a pu disparaître du serveur : on retombe sur la première.
        val selected = sections.firstOrNull { it.key == selectedKey } ?: sections.first()
        val library = libraries.firstOrNull { it.key == selected.key }
        Column(Modifier.fillMaxSize()) {
            SectionTabs(sections, selected.key, onSelect)
            Box(Modifier.weight(1f)) {
                saved.SaveableStateProvider(selected.key) {
                    when {
                        library != null -> LibraryScreen(settings, library, bare, onOpen)
                        selected.key == Routes.WATCHLIST -> WatchlistScreen(settings, bare, onOpenRoute)
                        failed -> FailureMessage("Plex ne répond pas pour le moment.", autoRetry = false, onRetry = onRetry)
                        else -> CenterMessage("Aucune bibliothèque sur ce serveur Plex.")
                    }
                }
            }
        }
    }
}

private const val NO_LIBRARY = "none"

/** Rangée de volets sous la barre du haut du téléphone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SectionTabs(sections: List<Section>, selectedKey: String, onSelect: (String) -> Unit) {
    val index = sections.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    PrimaryScrollableTabRow(
        selectedTabIndex = index,
        containerColor = Palette.Night,
        contentColor = Palette.Beacon,
        edgePadding = 0.dp,
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                Modifier.tabIndicatorOffset(index, matchContentSize = true),
                width = Dp.Unspecified,
                color = Palette.Beacon,
            )
        },
        divider = {},
    ) {
        sections.forEach { section ->
            Tab(
                selected = section.key == selectedKey,
                onClick = { if (section.key != selectedKey) onSelect(section.key) },
                selectedContentColor = Palette.Beacon,
                unselectedContentColor = Palette.Muted,
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(section.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(section.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    }
                },
            )
        }
    }
}
