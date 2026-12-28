package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.gmalfray.homing.data.launcher.LaunchApp

/** Panneau de réglages du launcher (engrenage) : organiser l'accueil, réglages de Homing et réglages système. */
@Composable
internal fun QuickSettingsDialog(
    onOrganize: () -> Unit,
    themes: Set<Int>,
    onThemes: () -> Unit,
    onHomingSettings: () -> Unit,
    onSystemSettings: (() -> Unit)?,
    /** Notifications du système : launcher seulement. */
    onNotifications: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.96f)), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Réglages", style = MaterialTheme.typography.headlineSmall, color = Palette.Text, modifier = Modifier.padding(bottom = 6.dp))
                QuickSettingRow("Organiser l'accueil", "Rangées affichées et ordre de l'accueil", onOrganize)
                QuickSettingRow(THEMES_TITLE, themesSummary(themes), onThemes)
                QuickSettingRow("Réglages de Homing", "Plex, lecture, services et téléchargements", onHomingSettings)
                if (onNotifications != null) {
                    QuickSettingRow("Notifications", "Mises à jour et messages des applications", onNotifications)
                }
                if (onSystemSettings != null) {
                    QuickSettingRow("Réglages Android", "Paramètres système de la box", onSystemSettings)
                }
            }
        }
    }
}

@Composable
private fun QuickSettingRow(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusBox(onClick = onClick, shape = RoundedCornerShape(14.dp), focusedScale = 1f, focusBorderColor = TvPalette.Focus, modifier = modifier.fillMaxWidth()) { focused ->
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (focused) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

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

/** Confirmation d'une action, au style de l'appareil (télé ou téléphone). */
@Composable
internal fun ConfirmPanel(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    if (LocalIsPhone.current) {
        Dialog(onDismissRequest = onClose) {
            Column(
                Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(18.dp)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(confirmLabel, onConfirm, danger = true)
                    PillButton("Annuler", onClose)
                }
            }
        }
        return
    }
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.96f)).ignoreHeldOk(),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvPill(confirmLabel, onConfirm)
                    // Focus de départ sur « Annuler » : un second appui sur OK, par mégarde, ne fait rien perdre.
                    TvPill("Annuler", onClose, Modifier.focusRequester(first))
                }
            }
        }
        LaunchedEffect(Unit) { first.requestWhenReady() }
    }
}

/** Confirmation avant de retirer un titre de la watchlist Plex (appui long sur sa carte dans « Ma liste »). */
@Composable
internal fun RemoveFromWatchlistPanel(title: String, onConfirm: () -> Unit, onClose: () -> Unit) = ConfirmPanel(
    title = "Retirer de « Ma liste » ?",
    message = "« $title » sera retiré de ta watchlist Plex, sur tous tes appareils.",
    confirmLabel = "Retirer",
    onConfirm = onConfirm,
    onClose = onClose,
)

/** OK est encore enfoncé quand un panneau s'ouvre par appui long : sa répétition ne doit pas valider. */
internal fun Modifier.ignoreHeldOk() = onPreviewKeyEvent { it.nativeKeyEvent.repeatCount > 0 && it.key in OkKeys }

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/** Calque plein écran du launcher (organiser l'accueil, recherche) : on reste dans le launcher, sans ouvrir l'app. */
@Composable
internal fun LauncherOverlay(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(TvPalette.Background)) {
            content()
        }
    }
}
