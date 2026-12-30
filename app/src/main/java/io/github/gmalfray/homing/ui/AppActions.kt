package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.gmalfray.homing.data.launcher.LaunchApp

/**
 * Menu d'une appli (appui long), le même dans la barre des favoris et dans le tiroir. Une action à null n'est
 * pas proposée : [onMove] hors des favoris, [onTogglePin] et [onToggleHidden] hors du tiroir, [onStop] quand Android l'interdit,
 * [onUninstall] pour une app livrée avec l'appareil.
 */
@Composable
internal fun AppActionsDialog(
    app: LaunchApp,
    onOpen: () -> Unit,
    onForceStop: () -> Unit,
    onClose: () -> Unit,
    pinned: Boolean = false,
    hidden: Boolean = false,
    onMove: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    onToggleHidden: (() -> Unit)? = null,
    onStop: (() -> Unit)? = null,
    onUninstall: (() -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.96f)).ignoreHeldOk(),
            contentAlignment = Alignment.Center,
        ) {
            // Lignes serrées : six actions doivent tenir dans la hauteur d'une télé (540 dp).
            Column(
                Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(app.label, style = MaterialTheme.typography.headlineSmall, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
                QuickSettingRow("Ouvrir", "Lancer l'application", onOpen, Modifier.focusRequester(first))
                if (onMove != null) QuickSettingRow("Déplacer", "Changer sa position dans la barre", onMove)
                if (onTogglePin != null) {
                    if (pinned) QuickSettingRow("Retirer des favoris", "L'enlever de la barre de l'accueil", onTogglePin)
                    else QuickSettingRow("Ajouter aux favoris", "L'afficher dans la barre de l'accueil", onTogglePin)
                }
                if (onToggleHidden != null) {
                    if (hidden) QuickSettingRow("Réafficher", "La remettre avec les autres applications", onToggleHidden)
                    else QuickSettingRow("Masquer", "Ne plus l'afficher ici, sans la désinstaller", onToggleHidden)
                }
                if (onStop != null) QuickSettingRow("Arrêter", "Fermer ce qui tourne en arrière-plan", onStop)
                QuickSettingRow("Forcer l'arrêt", "Ouvre la page Android de l'application", onForceStop)
                if (onUninstall != null) QuickSettingRow("Désinstaller", "La supprimer de l'appareil, après confirmation", onUninstall)
            }
        }
        LaunchedEffect(app.packageName) { first.requestWhenReady() }
    }
}
