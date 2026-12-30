package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.gmalfray.homing.BuildConfig
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexDirectory

/*
 * Ce que les écrans communs peuvent appeler et qui n'existe que sur Android. Les écrans de la télé ne s'ouvrent jamais ici
 * (LocalIsPhone est vrai) ; le reste ne montre rien.
 */

private fun tvOnly(): Nothing = error("Écran de la télé ouvert sur ordinateur")

@Composable
internal fun LauncherScreen(navigate: (String) -> Unit): Unit = tvOnly()

@Composable
internal fun HiddenMenu(current: String, libraries: List<PlexDirectory>, onNavigate: (String) -> Unit, onClose: () -> Unit): Unit = tvOnly()

@Composable
internal fun HomeRolePanel(settings: AppSettings): Unit = tvOnly()

@Composable
internal fun HomeStep(settings: AppSettings, onNext: () -> Unit, onBack: () -> Unit): Unit = tvOnly()

@Composable
internal fun homeSummary(settings: AppSettings): Pair<Boolean, String> = tvOnly()

@Composable
internal fun UpdatePanel(settings: AppSettings): Unit = tvOnly()

@Composable
internal fun PhoneLinkDialog(onDismiss: () -> Unit): Unit = tvOnly()

/** Diffusion vers une télé et liaison avec elle : depuis le téléphone seulement. */
@Composable
internal fun CastButton() = Unit

@Composable
internal fun CastBar(modifier: Modifier = Modifier, onOpen: (String) -> Unit) = Unit

@Composable
internal fun TvLinkDialog(onDismiss: () -> Unit) = Unit

@Composable
internal fun ForgetLinkDialog(name: String, onDismiss: () -> Unit, onForget: () -> Unit) = Unit

/** Pas de micro : la recherche se tape au clavier. */
@Composable
internal fun VoiceSearchButton(
    onResult: (String) -> Unit,
    onFinal: (String) -> Unit = {},
    onListening: (Boolean) -> Unit = {},
    launcher: Boolean = false,
    modifier: Modifier = Modifier,
) = Unit

internal fun launcherIsHome(app: HomingApp) = false

internal fun progressChanged(app: HomingApp) = Unit

/** Version installée. La mise à jour depuis l'app n'existe pas encore sur ordinateur. */
@Composable
internal fun UpdateRows(settings: AppSettings) =
    StatusBanner(true, "Version ${BuildConfig.VERSION_NAME}", "Les nouvelles versions sont annoncées sur la page de Homing.")
