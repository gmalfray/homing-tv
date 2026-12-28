package io.github.gmalfray.homing.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.gmalfray.homing.data.playback.ScreenMode
import io.github.gmalfray.homing.data.playback.modeFor
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.delay

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// --- Fréquence de la télé ---

private fun Display.Mode.toScreenMode() = ScreenMode(modeId, physicalWidth, physicalHeight, refreshRate)

@Suppress("DEPRECATION")
private fun Activity.screen(): Display = windowManager.defaultDisplay

/** Mode d'affichage à prendre pour une vidéo à [fps], ou null s'il n'y a rien à changer. */
internal fun Activity.displayModeFor(fps: Double?): Int? {
    val screen = screen()
    return modeFor(fps ?: return null, screen.mode.toScreenMode(), screen.supportedModes.map { it.toScreenMode() })?.id
}

/** Demande un mode d'affichage et attend que la télé l'ait pris : l'image y est noire un instant. */
internal suspend fun Activity.switchDisplayMode(id: Int) {
    askDisplayMode(id)
    repeat(MODE_CHECKS) {
        delay(MODE_CHECK_MS)
        if (screen().mode.modeId == id) {
            delay(MODE_SETTLE_MS)
            return
        }
    }
}

/** Rend à la télé son mode habituel. */
internal fun Activity.restoreDisplayMode() = askDisplayMode(0)

private fun Activity.askDisplayMode(id: Int) {
    if (window.attributes.preferredDisplayModeId != id) window.attributes = window.attributes.apply { preferredDisplayModeId = id }
}

private const val MODE_CHECKS = 20
private const val MODE_CHECK_MS = 100L
private const val MODE_SETTLE_MS = 1_500L

// --- Plein écran du téléphone ---

/** Cache l'heure, les notifications et la barre de navigation pendant la vidéo ; un glissement depuis le bord les rappelle. */
@Composable
internal fun HideSystemBars() {
    val window = LocalContext.current.findActivity()?.window
    if (window == null || !LocalIsPhone.current) return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

// --- Petite fenêtre du téléphone ---

/**
 * Quitter Homing pendant la lecture la continue dans une petite fenêtre, sur téléphone seulement. Android y met de
 * lui-même les boutons de la session média. Rend vrai tant que la vidéo est dans cette fenêtre.
 */
@Composable
internal fun smallWindow(playing: Boolean, videoWidth: Int, videoHeight: Int): Boolean {
    val activity = LocalContext.current.findActivity() as? ComponentActivity
    val offered = activity != null && LocalIsPhone.current && activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    if (!offered) return false
    var small by remember { mutableStateOf(activity.isInPictureInPictureMode) }
    val params = { auto: Boolean ->
        PictureInPictureParams.Builder().apply {
            if (videoWidth > 0 && videoHeight > 0) setAspectRatio(windowRatio(videoWidth, videoHeight))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(auto)
        }.build()
    }
    val currentPlaying by rememberUpdatedState(playing)
    val currentParams by rememberUpdatedState(params)
    LaunchedEffect(playing, videoWidth, videoHeight) {
        runCatching { activity.setPictureInPictureParams(params(playing)) }.reported("Lecteur · petite fenêtre")
    }
    DisposableEffect(activity) {
        val changed = Consumer<PictureInPictureModeChangedInfo> { small = it.isInPictureInPictureMode }
        // Depuis Android 12, le système l'ouvre lui-même.
        val leaving = Runnable {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && currentPlaying) {
                runCatching { activity.enterPictureInPictureMode(currentParams(false)) }.reported("Lecteur · petite fenêtre")
            }
        }
        activity.addOnPictureInPictureModeChangedListener(changed)
        activity.addOnUserLeaveHintListener(leaving)
        onDispose {
            activity.removeOnPictureInPictureModeChangedListener(changed)
            activity.removeOnUserLeaveHintListener(leaving)
            runCatching { activity.setPictureInPictureParams(currentParams(false)) }
        }
    }
    return small
}

/** Android refuse une fenêtre plus allongée que 2,39 pour 1. */
private fun windowRatio(width: Int, height: Int): Rational {
    val ratio = width.toFloat() / height
    return if (ratio > 2.38f) Rational(238, 100) else if (ratio < 1 / 2.38f) Rational(100, 238) else Rational(width, height)
}
