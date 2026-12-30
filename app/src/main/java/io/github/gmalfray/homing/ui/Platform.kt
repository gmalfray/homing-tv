package io.github.gmalfray.homing.ui

import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.DefaultAlpha
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import coil.request.ImageRequest
import io.github.gmalfray.homing.HomeRole
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.R
import io.github.gmalfray.homing.data.channels.HomeChannelsWorker
import io.github.gmalfray.homing.data.media.RemoteKeysService
import kotlin.math.roundToInt

/*
 * Ce que les écrans communs demandent à Android. La version ordinateur a son propre Platform.kt, avec les mêmes noms.
 */

/** Vrai pour la version ordinateur : souris et clavier, ni diffusion vers une télé ni micro. */
internal const val ON_COMPUTER = false

/** Image chargée par l'app. `inline` : exactement l'appel à Coil, sans rien autour. */
@Composable
internal inline fun AsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = DefaultAlpha,
    noinline onSuccess: (() -> Unit)? = null,
    noinline onError: (() -> Unit)? = null,
) = coil.compose.AsyncImage(
    model = model,
    contentDescription = contentDescription,
    modifier = modifier,
    onSuccess = onSuccess?.let { done -> { done() } },
    onError = onError?.let { failed -> { failed() } },
    alignment = alignment,
    contentScale = contentScale,
    alpha = alpha,
)

/** Fond d'écran décodé en demi-définition et sans fondu, pour les appareils d'entrée de gamme. */
@Composable
internal fun rememberSmallImage(url: String): Any {
    val context = LocalContext.current
    return remember(url) { ImageRequest.Builder(context).data(url).size(960, 540).crossfade(false).build() }
}

/** Image de [url], en fondu si elle vient du réseau et si [fade]. */
@Composable
internal fun rememberFadingImage(url: String?, fade: Boolean): Any {
    val context = LocalContext.current
    return remember(url, fade) { ImageRequest.Builder(context).data(url).apply { if (fade) crossfade(220) }.build() }
}

/** Vrai si Homing reçoit les touches Accueil et muet de la télécommande. */
internal val remoteKeysAllowed: Boolean get() = RemoteKeysService.connected

/** Message bref, visible même si l'écran qui l'a demandé est fermé. */
internal fun HomingApp.say(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

/** Touche ou geste Retour, tant que l'appelant est affiché. */
@Composable
internal fun OnBack(action: () -> Unit) = BackHandler(onBack = action)

/** Taille de l'écran. */
@Composable
internal fun screenSize(): DpSize = LocalConfiguration.current.let { DpSize(it.screenWidthDp.dp, it.screenHeightDp.dp) }

/** Vrai pour les répétitions d'une touche gardée enfoncée. */
internal val KeyEvent.held: Boolean get() = nativeKeyEvent.repeatCount > 0

/** Police variable de l'app, à la graisse [weight]. */
internal fun homingFont(name: String, weight: Int) = Font(
    if (name == "dm_sans") R.font.dm_sans else R.font.bricolage_grotesque,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Au doigt, le clavier réduit la page au lieu de la pousser : les boutons du bas restent atteignables. */
@Composable
internal fun ShrinkForKeyboard(active: Boolean) {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        if (active) window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        // Pousser la page est ce qu'Android fait ailleurs dans l'app. Remettre « non précisé » ne l'y ramènerait pas.
        onDispose { if (active) window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN) }
    }
}

/**
 * Recentre sur la fenêtre entière un contenu déjà centré dans l'application : le logo de lancement ignore la barre
 * d'état et la barre de navigation, l'application peut s'arrêter à leurs bords.
 */
@Composable
internal fun Modifier.centerInWindow(): Modifier {
    val window = LocalView.current.rootView
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val at = coordinates?.positionInWindow()
            if (at == null || window.width == 0) {
                placeable.place(0, 0)
            } else {
                placeable.place(
                    ((window.width - placeable.width) / 2f - at.x).roundToInt(),
                    ((window.height - placeable.height) / 2f - at.y).roundToInt(),
                )
            }
        }
    }
}

/** Vrai quand le launcher de Homing est l'accueil de la télé : c'est là que « Accueil » ramène. */
internal fun launcherIsHome(app: HomingApp): Boolean = HomeRole(app).offered

/** Une lecture se termine : la progression a changé, les vignettes de l'accueil d'Android TV aussi. */
internal fun progressChanged(app: HomingApp) = HomeChannelsWorker.now(app)

/** Paramètre [name] de l'adresse de l'écran. */
internal fun NavBackStackEntry.argument(name: String): String? = arguments?.getString(name)

/** Touche Recherche ou micro de la télécommande. */
internal val KeyEvent.asksSearch: Boolean
    get() = key == Key.Search || nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_VOICE_ASSIST ||
        nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_SEARCH

/** Dit si un champ de texte est en cours de saisie, au moment de l'appel. */
@Composable
internal fun typingCheck(): () -> Boolean {
    val view = LocalView.current
    return { view.onCheckIsTextEditor() }
}
