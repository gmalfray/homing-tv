package io.github.gmalfray.homing.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// Décors de fête : ils arrivent et repartent d'eux-mêmes, selon la date de l'appareil.

/** Décor du jour, null un jour ordinaire ou si les Réglages les ont coupés. */
val LocalFestiveDay = compositionLocalOf<FestiveDay?> { null }

private const val DATE_CHECK_MS = 15_000L

/** Fournit [LocalFestiveDay]. La date est relue régulièrement : l'accueil d'une box reste ouvert des jours entiers. */
@Composable
fun WithFestiveDay(content: @Composable () -> Unit) {
    val app = LocalApp.current
    val settings by app.settings.flow.collectAsStateWithLifecycle(initialValue = app.settings.latest)
    var today by remember { mutableStateOf(LocalDate.now()) }
    WhileVisibleEffect { while (true) { today = LocalDate.now(); delay(DATE_CHECK_MS) } }
    CompositionLocalProvider(LocalFestiveDay provides if (settings?.festiveDecor == true) festiveDay(today) else null, content)
}

// --- Neige, feu d'artifice et autres animations ---

/** Durée de l'animation à chaque arrivée sur l'accueil, en secondes : ensuite, l'écran et le processeur se reposent. */
private const val SHOW_S = 20f
private const val FADE_IN_S = 1f
private const val FADE_OUT_S = 2.5f

/** Trente images par seconde suffisent à des flocons lents, et ménagent les box. */
private const val FRAME_S = 1f / 32f

/** Déroulé de l'animation. [time] n'est à lire qu'en dessinant : il change à chaque image. */
@Stable
internal class FestiveShow(val day: FestiveDay) {
    var running by mutableStateOf(false)
    var time by mutableFloatStateOf(0f)

    val alpha: Float get() = minOf(time / FADE_IN_S, (SHOW_S - time) / FADE_OUT_S).coerceIn(0f, 1f)
}

/**
 * Animation du jour, relancée à chaque retour sur l'écran. Null un jour ordinaire. Elle attend la fin de l'ident de
 * démarrage, qui a la sienne. Rien ne bouge sur un appareil d'entrée de gamme.
 */
@Composable
internal fun rememberFestiveShow(): FestiveShow? {
    val day = LocalFestiveDay.current ?: return null
    val still = LocalApp.current.lowEnd
    val show = remember(day) { FestiveShow(day) }
    WhileVisibleEffect(show, still, introConsumed) {
        if (still || !introConsumed) return@WhileVisibleEffect
        show.time = 0f
        show.running = true
        try {
            val start = withFrameNanos { it }
            while (show.time < SHOW_S) {
                val now = withFrameNanos { (it - start) / 1e9f }
                if (now - show.time >= FRAME_S) show.time = now
            }
        } finally {
            show.running = false
        }
    }
    return show
}

/** L'animation de [show], sur tout l'espace donné. Ne prend ni le focus ni les appuis. */
@Composable
internal fun FestiveSky(show: FestiveShow, modifier: Modifier = Modifier) {
    if (show.running) Canvas(modifier.fillMaxSize()) { drawFestiveSky(show.day.festivity, show.time, show.alpha) }
}

/** Le souhait du jour, qui s'efface avec l'animation. */
@Composable
internal fun FestiveGreeting(show: FestiveShow, modifier: Modifier = Modifier) {
    if (show.running) GreetingText(show.day, modifier.graphicsLayer { alpha = show.alpha })
}

@Composable
internal fun GreetingText(day: FestiveDay, modifier: Modifier = Modifier) {
    Text(
        day.greeting,
        style = MaterialTheme.typography.headlineMedium.copy(shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), 12f)),
        color = Palette.Beacon,
        maxLines = 1,
        modifier = modifier,
    )
}

internal fun DrawScope.drawFestiveSky(festivity: Festivity, time: Float, alpha: Float) = when (festivity) {
    Festivity.CHRISTMAS -> drawSnow(time, alpha)
    Festivity.NEW_YEAR -> drawFireworks(time, alpha, NEW_YEAR_ROCKETS)
    Festivity.BASTILLE -> drawFireworks(time, alpha, Festivity.BASTILLE.bulbs)
    Festivity.VALENTINE -> drawDrift(time, alpha, HEARTS)
    Festivity.EASTER -> drawDrift(time, alpha, EGGS)
    Festivity.MUSIC -> drawDrift(time, alpha, NOTES)
    Festivity.HALLOWEEN -> drawBats(time, alpha)
}

/** Positions en fraction de l'espace, [speed] en hauteurs par seconde, [radius] et [sway] en dp. */
private class Flake(val x: Float, val y: Float, val speed: Float, val radius: Float, val sway: Float, val alpha: Float)

private val FLAKES = Random(24).let { r ->
    List(70) {
        // Les plus gros flocons, plus proches, tombent plus vite.
        val near = r.nextFloat()
        Flake(r.nextFloat(), r.nextFloat(), 0.05f + 0.08f * near, 1f + 2.2f * near, 6f + 14f * r.nextFloat(), 0.45f + 0.5f * r.nextFloat())
    }
}

private fun DrawScope.drawSnow(time: Float, alpha: Float) {
    FLAKES.forEach { flake ->
        val fall = (flake.y + time * flake.speed) % 1f
        val x = flake.x * size.width + flake.sway.dp.toPx() * sin(time * 0.8f + flake.y * 2f * PI.toFloat())
        // Marge en haut et en bas : un flocon entre et sort sans apparaître d'un coup.
        val margin = 4.dp.toPx()
        drawCircle(Color.White, flake.radius.dp.toPx(), Offset(x, fall * (size.height + 2 * margin) - margin), alpha = alpha * flake.alpha)
    }
}

/** Ce qui flotte à travers l'écran : des [shapes] tracées dans un carré de 24, autour de son centre. */
private class Drift(val shapes: List<Path>, val colors: List<Color>, val rising: Boolean, count: Int, seed: Int) {
    val pieces = Random(seed).let { r -> List(count) { Flake(r.nextFloat(), r.nextFloat(), 0.05f + 0.06f * r.nextFloat(), 0.6f + 0.7f * r.nextFloat(), 8f + 16f * r.nextFloat(), 0.5f + 0.4f * r.nextFloat()) } }
}

internal val HEART = Path().apply {
    moveTo(0f, 10f)
    cubicTo(-16f, -1f, -10f, -13f, 0f, -5f)
    cubicTo(10f, -13f, 16f, -1f, 0f, 10f)
    close()
}

private val HEARTS = Drift(
    listOf(HEART),
    Festivity.VALENTINE.bulbs, rising = true, count = 26, seed = 14,
)

private val EGGS = Drift(
    listOf(
        Path().apply {
            moveTo(0f, -11f)
            cubicTo(6f, -11f, 8.5f, -1f, 8.5f, 3f)
            cubicTo(8.5f, 8f, 5f, 11f, 0f, 11f)
            cubicTo(-5f, 11f, -8.5f, 8f, -8.5f, 3f)
            cubicTo(-8.5f, -1f, -6f, -11f, 0f, -11f)
            close()
        },
    ),
    Festivity.EASTER.bulbs, rising = false, count = 24, seed = 4,
)

private val NOTES = Drift(
    listOf(
        // Une croche, puis deux croches liées.
        Path().apply {
            addOval(Rect(-8f, 4f, 1f, 11f))
            addRect(Rect(-1f, -11f, 1f, 8f))
            moveTo(1f, -11f)
            quadraticTo(2f, -5f, 8f, -2f)
            quadraticTo(7f, 1f, 6f, 3f)
            quadraticTo(6f, -3f, 1f, -5f)
            close()
        },
        Path().apply {
            addOval(Rect(-11f, 5f, -3f, 11f))
            addOval(Rect(2f, 3f, 10f, 9f))
            addRect(Rect(-5f, -8f, -3f, 8f))
            addRect(Rect(8f, -10f, 10f, 6f))
            moveTo(-5f, -8f)
            lineTo(10f, -11f)
            lineTo(10f, -6f)
            lineTo(-5f, -3f)
            close()
        },
    ),
    Festivity.MUSIC.bulbs, rising = true, count = 26, seed = 21,
)

private fun DrawScope.drawDrift(time: Float, alpha: Float, drift: Drift) = drift.pieces.forEachIndexed { i, piece ->
    val margin = 20.dp.toPx()
    val done = (piece.y + time * piece.speed) % 1f
    val y = (if (drift.rising) 1f - done else done) * (size.height + 2 * margin) - margin
    // Plus grosses que des flocons, les formes s'effacent derrière la barre du haut, où elles gêneraient l'horloge.
    val clear = ((y - 40.dp.toPx()) / 40.dp.toPx()).coerceIn(0f, 1f)
    val swing = sin(time * 0.9f + piece.y * 2f * PI.toFloat())
    drawShape(drift.shapes[i % drift.shapes.size], drift.colors[i % drift.colors.size], Offset(piece.x * size.width + piece.sway.dp.toPx() * swing, y), piece.radius, piece.radius, 14f * swing, alpha * piece.alpha * clear)
}

/** [scaleX] et [scaleY] : 1 donne une forme de 24 dp. */
private fun DrawScope.drawShape(shape: Path, color: Color, at: Offset, scaleX: Float, scaleY: Float, degrees: Float, alpha: Float, dp: Float = 1.dp.toPx()) = withTransform({
    translate(at.x, at.y)
    rotate(degrees, Offset.Zero)
    scale(scaleX * dp, scaleY * dp, Offset.Zero)
}) { drawPath(shape, color, alpha = alpha) }

private val BAT = Path().apply {
    moveTo(0f, 6f)
    quadraticTo(-3f, 2f, -6f, 4f)
    quadraticTo(-9f, 0f, -14f, 3f)
    quadraticTo(-13f, -5f, -19f, -8f)
    quadraticTo(-9f, -9f, -4f, -3f)
    lineTo(-3f, -8f)
    lineTo(-1f, -5f)
    lineTo(1f, -5f)
    lineTo(3f, -8f)
    lineTo(4f, -3f)
    quadraticTo(9f, -9f, 19f, -8f)
    quadraticTo(13f, -5f, 14f, 3f)
    quadraticTo(9f, 0f, 6f, 4f)
    quadraticTo(3f, 2f, 0f, 6f)
    close()
}

/** Violet clair : noires, elles se perdraient sur le fond sombre de Homing. */
private val BAT_COLOR = Color(0xFFB493E8)
private val BATS = Random(31).let { r ->
    List(14) { Flake(r.nextFloat(), 0.08f + 0.6f * r.nextFloat(), (0.06f + 0.07f * r.nextFloat()) * if (it % 2 == 0) 1f else -1f, 0.7f + 0.8f * r.nextFloat(), 14f + 20f * r.nextFloat(), 0.5f + 0.4f * r.nextFloat()) }
}

private fun DrawScope.drawBats(time: Float, alpha: Float) = BATS.forEach { bat ->
    val margin = 32.dp.toPx()
    val x = (bat.x + time * bat.speed).mod(1f) * (size.width + 2 * margin) - margin
    val y = bat.y * size.height + bat.sway.dp.toPx() * sin(time * 1.3f + bat.x * 9f)
    // Les ailes battent : la forme se resserre et s'ouvre.
    val wings = 0.72f + 0.28f * sin(time * 11f + bat.x * 20f)
    drawShape(BAT, BAT_COLOR, Offset(x, y), bat.radius * wings, bat.radius, 0f, alpha * bat.alpha)
}

private const val ROCKET_EVERY_S = 0.8f
private const val RISE_S = 0.7f
private const val BURST_S = 1.7f
private const val SPARKS = 26

private class Rocket(val at: Float, val x: Float, val y: Float, val radius: Float, val sparks: List<Offset>)

private val NEW_YEAR_ROCKETS = listOf(Color(0xFFFFB23E), Color(0xFFFF6B6B), Color(0xFF6FB7FF), Color(0xFF7FD6A4), Color(0xFFFFE9B0), Color(0xFFC79BFF))

private val ROCKETS = Random(31).let { r ->
    List((SHOW_S / ROCKET_EVERY_S).roundToInt()) { i ->
        Rocket(
            at = i * ROCKET_EVERY_S,
            x = 0.12f + 0.8f * r.nextFloat(),
            y = 0.12f + 0.32f * r.nextFloat(),
            radius = 60f + 50f * r.nextFloat(),
            sparks = List(SPARKS) { s ->
                val angle = 2f * PI.toFloat() * s / SPARKS
                val reach = 0.7f + 0.3f * r.nextFloat()
                Offset(cos(angle) * reach, sin(angle) * reach)
            },
        )
    }
}

private fun DrawScope.drawFireworks(time: Float, alpha: Float, colors: List<Color>) {
    ROCKETS.forEachIndexed { i, rocket ->
        val color = colors[i % colors.size]
        val age = time - rocket.at
        if (age < 0f || age > RISE_S + BURST_S) return@forEachIndexed
        val center = Offset(rocket.x * size.width, rocket.y * size.height)
        if (age < RISE_S) {
            // La fusée monte du milieu de l'écran, de plus en plus lentement.
            val left = (1f - age / RISE_S).let { it * it }
            val y = center.y + left * size.height * 0.4f
            drawLine(color, Offset(center.x, y), Offset(center.x, y + 14.dp.toPx() * left), 2.dp.toPx(), StrokeCap.Round, alpha = alpha * 0.8f)
            return@forEachIndexed
        }
        val p = (age - RISE_S) / BURST_S
        fun spread(at: Float) = 1f - (1f - at) * (1f - at) * (1f - at)
        val radius = rocket.radius.dp.toPx()
        val head = radius * spread(p)
        val tail = radius * spread((p - 0.12f).coerceAtLeast(0f))
        val drop = Offset(0f, 34.dp.toPx() * p * p)
        rocket.sparks.forEach { spark ->
            drawLine(color, center + spark * tail + drop, center + spark * head + drop, 2.2.dp.toPx(), StrokeCap.Round, alpha = alpha * (1f - p))
        }
    }
}

// --- Guirlande ---

internal val GARLAND_HEIGHT = 26.dp
private const val TWINKLE_MS = 700L
private val SWAG = 160.dp
private const val BULBS_PER_SWAG = 5

/** Guirlande électrique tendue en haut de l'écran. Les ampoules clignotent par paliers : presque rien à redessiner. */
@Composable
internal fun Garland(day: FestiveDay, modifier: Modifier = Modifier) {
    val still = LocalApp.current.lowEnd
    var step by remember { mutableIntStateOf(0) }
    if (!still) WhileVisibleEffect { while (true) { delay(TWINKLE_MS); step++ } }
    val wire = remember { Path() }
    Canvas(modifier.fillMaxWidth().height(GARLAND_HEIGHT)) { drawGarland(day.festivity, wire, step) }
}

/** La guirlande, accrochée au bord du haut. [step] choisit les ampoules allumées. */
internal fun DrawScope.drawGarland(festivity: Festivity, wire: Path, step: Int) {
    val colors = festivity.bulbs
    val swags = (size.width / SWAG.toPx()).roundToInt().coerceAtLeast(2)
    val span = size.width / swags
    val sag = 11.dp.toPx()
    // Hauteur du fil à la fraction [at] d'un feston : une parabole, accrochée aux deux bouts.
    fun wireY(at: Float) = 4f * sag * at * (1f - at)
    wire.rewind()
    wire.moveTo(0f, 0f)
    repeat(swags) { wire.quadraticTo((it + 0.5f) * span, 2f * sag, (it + 1) * span, 0f) }
    drawPath(wire, Color(0xFF3E5B4A), style = Stroke(1.5.dp.toPx()))
    repeat(swags * BULBS_PER_SWAG) { i ->
        val at = (i % BULBS_PER_SWAG + 0.5f) / BULBS_PER_SWAG
        val top = Offset((i / BULBS_PER_SWAG + at) * span, wireY(at))
        val bulb = top + Offset(0f, 6.dp.toPx())
        val color = colors[i % colors.size]
        val lit = (i + step) % 3 != 0
        if (lit) drawCircle(color, 7.5.dp.toPx(), bulb, alpha = 0.28f)
        drawRect(Color(0xFF26282D), top - Offset(1.5.dp.toPx(), 0f), Size(3.dp.toPx(), 3.5.dp.toPx()))
        drawCircle(color, 3.4.dp.toPx(), bulb, alpha = if (lit) 1f else 0.4f)
    }
}

// --- Neige sur les vignettes ---

private val SNOW = Color(0xFFF4F8FF)

/**
 * À Noël, un peu de neige posée sur le bord du haut. Elle s'efface de la carte sélectionnée, dont le cadre reste net,
 * et ne descend pas jusqu'aux repères des coins. Dessin fixe : rien à recalculer pendant le défilement.
 */
@Composable
internal fun Modifier.snowCap(): Modifier {
    if (LocalFestiveDay.current?.festivity != Festivity.CHRISTMAS) return this
    val seed = rememberSaveable { Random.nextInt() }
    var focused by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (focused) 0f else 1f, tween(250), label = "neige")
    return onFocusChanged { focused = it.hasFocus }.drawWithCache {
        val random = Random(seed)
        val unit = 1.dp.toPx()
        val left = 5f * unit
        val right = size.width - left
        val edge = 1.5f * unit
        val snow = Path().apply {
            moveTo(left, edge)
            // Le dessus, en bosses molles, puis le dessous, en coulures inégales.
            var x = left
            while (x < right) {
                val next = (x + (26f + 24f * random.nextFloat()) * unit).let { if (right - it < 16f * unit) right else it }
                quadraticTo((x + next) / 2f, -(5f + 6f * random.nextFloat()) * unit, next, if (next == right) edge else -unit)
                x = next
            }
            while (x > left) {
                val next = (x - (9f + 14f * random.nextFloat()) * unit).let { if (it - left < 7f * unit) left else it }
                quadraticTo((x + next) / 2f, (3f + 7f * random.nextFloat()) * unit, next, edge)
                x = next
            }
            close()
        }
        onDrawWithContent {
            drawContent()
            if (shown > 0f) drawPath(snow, SNOW, alpha = shown)
        }
    }
}
