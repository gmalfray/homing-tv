package io.github.gmalfray.homing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gmalfray.homing.BuildConfig
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.update.UpdateState
import kotlinx.coroutines.launch

/** Où en est la mise à jour, en une phrase. */
internal fun updateStatus(state: UpdateState, testBuild: Boolean): String = when {
    testBuild && state.release != null -> "La version ${state.release.name} est sortie. Cette copie de Homing est une version d'essai : elle ne se met pas à jour toute seule."
    state.checking -> "Recherche en cours."
    state.installing -> "Préparation de l'installation."
    state.progress != null -> "Téléchargement de la version ${state.release?.name} : ${(state.progress * 100).toInt()} %."
    state.ready -> "La version ${state.release?.name} est prête à installer."
    state.release != null -> "La version ${state.release.name} est disponible."
    state.checked -> "Homing est à jour."
    else -> "Aucune recherche faite depuis l'ouverture de Homing."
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

/** Version installée, recherche d'une plus récente et installation, sur téléphone et sur ordinateur. */
@Composable
internal fun UpdateRows(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsStateWithLifecycle()
    val testBuild = app.testBuild
    val installable = state.release != null && !testBuild
    StatusBanner(state.error == null, "Version ${BuildConfig.VERSION_NAME}", state.error ?: updateStatus(state, testBuild))
    if (installable) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReleaseNotes(state.release?.notes.orEmpty(), lines = 2)
            Text(installHint(app), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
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
