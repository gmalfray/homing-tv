package io.github.gmalfray.homing.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gmalfray.homing.BuildConfig
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.update.UpdateState
import kotlinx.coroutines.launch

/** Bouton de la barre du haut, présent seulement quand une nouvelle version de Homing attend. */
@Composable
internal fun UpdateButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        TvIconButton(Icons.Default.SystemUpdateAlt, "Mettre à jour Homing", onClick)
        // Au-dessus du bouton, que la sélection fait passer au premier plan.
        Box(Modifier.align(Alignment.TopEnd).padding(2.dp).zIndex(2f).size(10.dp).background(Palette.Beacon, CircleShape))
    }
}

/** Où en est la mise à jour, en une phrase. */
internal fun updateStatus(state: UpdateState, testBuild: Boolean): String = when {
    testBuild && state.release != null -> "La version ${state.release.name} est sortie. Cette copie de Homing est une version d'essai : elle se met à jour depuis un ordinateur."
    state.checking -> "Recherche en cours."
    state.installing -> "Préparation de l'installation."
    state.progress != null -> "Téléchargement de la version ${state.release?.name} : ${(state.progress * 100).toInt()} %."
    state.ready -> "La version ${state.release?.name} est prête à installer."
    state.release != null -> "La version ${state.release.name} est disponible."
    state.checked -> "Homing est à jour."
    else -> "Aucune recherche faite depuis l'ouverture de Homing."
}

/**
 * Ce qui va se passer, pour qu'une fenêtre d'Android ou la fermeture de Homing ne surprenne pas. [mayBeSilent] :
 * depuis Android 12, une app déjà autorisée peut se mettre à jour sans confirmation.
 */
internal fun installHint(allowed: Boolean, mayBeSilent: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S): String = when {
    !allowed -> "La première fois, Android te demandera d'autoriser Homing à installer des applications."
    mayBeSilent -> "Android peut te demander de confirmer."
    else -> "Android te demandera de confirmer."
} + " Homing se ferme pendant l'installation : s'il ne revient pas tout seul, rouvre-le. Tes réglages sont conservés."

/** Proposition de mise à jour sur télé, ouverte depuis la barre du haut ou les Réglages. */
@Composable
internal fun UpdateDialog(onClose: () -> Unit) {
    val app = LocalApp.current
    val state by app.updater.state.collectAsStateWithLifecycle()
    val release = state.release ?: return
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.96f)), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Homing ${release.name}", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                Text("Tu utilises la version ${BuildConfig.VERSION_NAME}.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                ReleaseNotes(release.notes)
                Text(installHint(app.apkInstaller.allowed), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Danger) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Toujours le même bouton : la sélection y reste pendant le téléchargement.
                    TvPill(installLabel(state), { app.scope.launch { app.updater.install() } }, Modifier.focusRequester(first))
                    TvPill("Plus tard", onClose)
                }
            }
        }
        LaunchedEffect(Unit) { first.requestWhenReady() }
    }
}

internal fun installLabel(state: UpdateState) = when {
    state.progress != null -> "Téléchargement ${(state.progress * 100).toInt()} %"
    state.installing -> "Préparation"
    else -> "Installer"
}

/** Les premières nouveautés, et le nombre de celles qui restent : sur télé, la liste doit tenir à l'écran sans défiler. */
@Composable
internal fun ReleaseNotes(notes: List<String>, max: Int = 6, lines: Int = 1) {
    if (notes.isEmpty()) return
    // Une seule de plus prendrait la même ligne que « et 1 autre ».
    val shown = if (notes.size <= max + 1) notes else notes.take(max)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge, color = Palette.Text, maxLines = lines, overflow = TextOverflow.Ellipsis) }
        if (notes.size > shown.size) Text("et ${notes.size - shown.size} autres nouveautés", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
    }
}

/** Version installée, recherche d'une plus récente et installation. */
@Composable
internal fun UpdatePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsStateWithLifecycle()
    val testBuild = app.apkInstaller.testBuild
    val installable = state.release != null && !testBuild
    var showing by remember { mutableStateOf(false) }
    if (showing) UpdateDialog(onClose = { showing = false })
    Panel(
        "Version de Homing",
        "Version ${BuildConfig.VERSION_NAME}. ${updateStatus(state, testBuild)}",
        state.error,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Un seul bouton, dont le texte change : la sélection y reste.
            PillButton(if (installable) "Voir la mise à jour" else "Rechercher une mise à jour", {
                if (installable) showing = true
                else if (!state.busy) app.scope.launch { app.updater.check(byUser = true) }
            })
            if (!testBuild) SettingToggle(
                "Préparer les mises à jour automatiquement",
                settings.autoUpdate,
                {
                    scope.launch {
                        val on = app.settings.update { it.copy(autoUpdate = !it.autoUpdate) }.autoUpdate
                        if (on) app.scope.launch { app.prepareUpdate() }
                    }
                },
                subtitle = "Homing les cherche et les télécharge. Tu choisis quand les installer.",
            )
        }
    }
}

/** Version téléphone de [UpdatePanel]. */
@Composable
internal fun UpdateRows(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsStateWithLifecycle()
    val testBuild = app.apkInstaller.testBuild
    val installable = state.release != null && !testBuild
    StatusBanner(state.error == null, "Version ${BuildConfig.VERSION_NAME}", state.error ?: updateStatus(state, testBuild))
    if (installable) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReleaseNotes(state.release?.notes.orEmpty(), lines = 2)
            Text(installHint(app.apkInstaller.allowed), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
    WideButton(if (installable) installLabel(state) else "Rechercher une mise à jour", Icons.Default.SystemUpdateAlt, enabled = !state.busy) {
        app.scope.launch { if (installable) app.updater.install() else app.updater.check(byUser = true) }
    }
    if (!testBuild) {
        Spacer(Modifier.height(10.dp))
        SettingsGroup {
            SettingToggleRow(Icons.Default.CloudDownload, "Préparer les mises à jour", "Homing les cherche et les télécharge. Tu choisis quand les installer.", settings.autoUpdate) {
                scope.launch {
                    val on = app.settings.update { it.copy(autoUpdate = !it.autoUpdate) }.autoUpdate
                    if (on) app.scope.launch { app.prepareUpdate() }
                }
            }
        }
    }
}
