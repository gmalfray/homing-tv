package io.github.gmalfray.homing.ui

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Joué une seule fois par process : l'ident ne se rejoue pas à chaque navigation. */
internal var introConsumed by mutableStateOf(false)
    private set

private const val MIN_MS = 1300L
private const val MAX_MS = 4500L

/** Jour de fête : le plafond recule d'autant, pour qu'un appareil lent ne coupe pas la scène. */
private const val FESTIVE_EXTRA_MS = 2500L

/** Un tour des points autour de la maison, du logo au repos au logo au repos. */
private const val TURN_MS = 1150

/** Jour de fête : la coiffe du jour tombe sur la maison, qui sursaute, et le souhait paraît. Puis on laisse le temps de le lire. */
private const val WISH_MS = 1100
private const val WISH_HOLD_MS = 850L

/** Attente au plus de la fin de l'écran de lancement du système, qui n'est pas toujours annoncée. */
private const val SPLASH_WAIT_MS = 600L

/**
 * Ident de démarrage : les points font le tour de la maison, le triangle de lecture surgit et la maison
 * s'allume, puis l'ensemble se fond pour révéler le contenu. Opaque, il recouvre le
 * temps de chargement. S'efface dès que [ready] passe à true (après un plancher pour ne pas clignoter),
 * ou au plafond. [afterSplash] : l'écran montre déjà le logo au lancement, on repart de lui sans fondu, une fois
 * l'écran de lancement du système retiré ([splashGone]). Un jour de fête, il porte le décor du jour (voir Festive.kt).
 */
@Composable
fun BrandIntro(ready: StateFlow<Boolean>, afterSplash: Boolean, splashGone: StateFlow<Boolean>? = null) {
    if (introConsumed) return
    var visible by remember { mutableStateOf(true) }
    if (!visible) return

    val readyState by ready.collectAsState()
    val turn = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }
    val day by rememberUpdatedState(LocalFestiveDay.current)
    val wish = remember { Animatable(0f) }
    var played by remember { mutableStateOf(false) }
    val startAt = remember { System.currentTimeMillis() }

    LaunchedEffect(Unit) {
        if (splashGone != null) withTimeoutOrNull(SPLASH_WAIT_MS) { splashGone.first { it } }
        turn.animateTo(1f, tween(TURN_MS, easing = LinearEasing))
        if (day != null) {
            wish.animateTo(1f, tween(WISH_MS, easing = LinearEasing))
            delay(WISH_HOLD_MS)
        }
        played = true
    }
    // La neige ou le feu d'artifice, dès que le jour est connu. Rien ne bouge sur un appareil d'entrée de gamme.
    val lowEnd = LocalApp.current.lowEnd
    var skyTime by remember { mutableFloatStateOf(0f) }
    if (day != null && !lowEnd) LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { skyTime = (it - start) / 1e9f }
    }

    LaunchedEffect(readyState) {
        while (true) {
            val elapsed = System.currentTimeMillis() - startAt
            if ((readyState && elapsed >= MIN_MS && played) || elapsed >= MAX_MS + (if (day != null) FESTIVE_EXTRA_MS else 0L)) break
            delay(50)
        }
        coroutineScope {
            launch { exitScale.animateTo(1.08f, tween(360, easing = FastOutSlowInEasing)) }
            overlayAlpha.animateTo(0f, tween(340, easing = LinearEasing))
        }
        introConsumed = true
        visible = false
    }

    val infinite = rememberInfiniteTransition(label = "glow")
    val pulse by infinite.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse",
    )

    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(Palette.Night),
        contentAlignment = Alignment.Center,
    ) {
        day?.let {
            if (!lowEnd) Canvas(Modifier.fillMaxSize()) { drawFestiveSky(it.festivity, skyTime, (skyTime / 0.5f).coerceAtMost(1f)) }
            Garland(it, Modifier.align(Alignment.TopCenter))
            GreetingText(it, Modifier.offset(y = 104.dp).graphicsLayer { alpha = (wish.value * 2f).coerceAtMost(1f) })
        }
        Canvas(
            Modifier
                .centerInWindow(LocalView.current.rootView)
                .size(128.dp) // Taille du logo dans splash_window.xml : l'animation part exactement de lui.
                .graphicsLayer {
                    scaleX = exitScale.value
                    scaleY = exitScale.value
                },
        ) {
            val t = turn.value
            val lit = ((t - LIGHT_UP) / (1f - LIGHT_UP)).coerceIn(0f, 1f)
            drawHomingMark(
                turn = FastOutSlowInEasing.transform(t),
                play = if (t < LIGHT_UP) 1f - (t / PLAY_OUT).coerceAtMost(1f) else easeOutBack(lit),
                glow = 0.22f * (0.6f + 0.4f * pulse) * lit,
                alpha = if (afterSplash) 1f else (t / 0.15f).coerceAtMost(1f),
                festivity = day?.festivity,
                hat = wish.value,
            )
        }
    }
}

/**
 * Recentre sur la fenêtre entière un contenu déjà centré dans l'application : le logo de lancement ignore la barre
 * d'état et la barre de navigation, l'application peut s'arrêter à leurs bords.
 */
private fun Modifier.centerInWindow(window: View) = layout { measurable, constraints ->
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

/** Fractions du tour : le triangle s'est effacé, puis la maison s'allume. */
private const val PLAY_OUT = 0.2f
private const val LIGHT_UP = 0.65f

/** Interpolation « ease-out-back » : le triangle dépasse légèrement puis revient, pour un surgissement vivant. */
private fun easeOutBack(t: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val x = t - 1f
    return 1f + c3 * x * x * x + c1 * x * x
}
