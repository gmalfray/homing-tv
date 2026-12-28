package io.github.gmalfray.homing.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * La maison de la marque et ses points en orbite, dessinés en code pour pouvoir les animer. Même tracé que
 * res/drawable/ic_launcher_foreground.xml et splash_logo.xml : si le logo change, changer les trois, et la
 * bannière drawable-xhdpi/banner.png.
 * Repère de 108 x 108, les points tournent autour du centre.
 */
private const val CENTER = 54f
private const val ORBIT = 45f

/** Angle au repos (degrés, sens horaire depuis la droite) et rayon de chaque point, celui de tête d'abord. */
private val DOT_ANGLES = floatArrayOf(24f, -3f, -29f, -54f, -78f)
private val DOT_RADII = floatArrayOf(5.4f, 4.8f, 4.2f, 3.7f, 3.2f)

private val WALLS = polyline(34.5f, 45f, 34.5f, 79.5f, 73.5f, 79.5f, 73.5f, 45f)
private val ROOF = polyline(23.5f, 52.5f, 54f, 27.5f, 84.5f, 52.5f)
private val PLAY = polyline(49.2f, 52.5f, 49.2f, 69.5f, 63.6f, 61f).apply { close() }

/** L'intérieur de la maison, bords cachés sous les murs et le toit. */
private val INSIDE = polyline(34.5f, 79.5f, 34.5f, 43.5f, 54f, 27.5f, 73.5f, 43.5f, 73.5f, 79.5f).apply { close() }
private val PLAY_CENTER = Offset(54f, 61f)

private val WALLS_STROKE = Stroke(7.5f, join = StrokeJoin.Round)
private val ROOF_STROKE = Stroke(8.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val PLAY_STROKE = Stroke(2.4f, join = StrokeJoin.Round)

/** Bonnet de Noël posé sur le faîte du toit : le cône replié vers la droite, son pli, le pompon et le revers. */
private val HAT = Path().apply {
    moveTo(39f, 21f)
    quadraticTo(45f, 7f, 55f, 4f)
    quadraticTo(69f, 4f, 78f, 13f)
    lineTo(74f, 18f)
    quadraticTo(70f, 14.5f, 66f, 14.5f)
    lineTo(69f, 21f)
    close()
}
private val HAT_FOLD = Path().apply {
    moveTo(55f, 4f)
    quadraticTo(69f, 4f, 78f, 13f)
    lineTo(74f, 18f)
    quadraticTo(66f, 10.5f, 55f, 4f)
    close()
}
private val HAT_RED = Color(0xFFD32F2F)
private val HAT_SHADE = Color(0xFFB71C1C)
private val HAT_FUR = Color(0xFFFFF8E1)

/** Chapeau de sorcière, pointe cassée ; son bord est une ellipse à part. */
private val WITCH = polyline(41f, 22f, 49.5f, 7f, 62f, 3f, 58.5f, 9f, 67f, 22f).apply { close() }
private val WITCH_BAND = polyline(41f, 22f, 43.8f, 17f, 63.8f, 17f, 67f, 22f).apply { close() }
private val PARTY = polyline(43f, 24f, 54f, 4f, 65f, 24f).apply { close() }
private val PARTY_BAND = polyline(46.3f, 18f, 49.05f, 13f, 58.95f, 13f, 61.7f, 18f).apply { close() }

private val VIOLET = Color(0xFF8E5BE8)
private val PINK = Color(0xFFFF9EBB)
private val RED = Color(0xFFFF4D6D)
private val BAND_STROKE = Stroke(4.5f)

/** Hauteur dont tombe la coiffe. */
private const val HAT_DROP = 80f

/** Moments du gag, en fraction de la scène : la coiffe touche le toit, la maison sursaute, puis retombe. */
private const val HIT = 0.34f
private const val JUMP = 0.48f
private const val LAND = 0.74f
private const val SETTLED = 0.88f

/** [place] : du faîte (0) au bord du toit (1). [out] et [up] : élan vers le côté et vers le haut. */
private class Puff(val side: Float, val place: Float, val out: Float, val up: Float, val radius: Float)

private val PUFFS = Random(7).let { r ->
    List(18) { Puff(if (it % 2 == 0) -1f else 1f, r.nextFloat(), 6f + 26f * r.nextFloat(), 8f + 34f * r.nextFloat(), 1f + 2f * r.nextFloat()) }
}
private const val GROUND = 83.25f

/** Une bosse, de 0 à 1 puis 0, entre [from] et [to]. */
private fun bump(at: Float, from: Float, to: Float) = if (at <= from || at >= to) 0f else sin(PI.toFloat() * (at - from) / (to - from))

/** Écrasement de la maison : elle plie sous le choc, s'étire en sautant, et replie un peu en retombant. */
private fun squash(at: Float) = 1f - 0.2f * bump(at, HIT, JUMP) + 0.07f * bump(at, JUMP, LAND) - 0.09f * bump(at, LAND, SETTLED)

/** Angle de la coiffe : elle tombe de travers, se balance sur le toit et finit droite. */
private fun hatTilt(at: Float): Float = when {
    at >= 1f -> 0f
    at < HIT -> -50f + 74f * at / HIT
    else -> ((at - HIT) / (1f - HIT)).let { 24f * (1f - it) * (1f - it) * cos(it * 3f * PI.toFloat()) }
}

private fun polyline(vararg xy: Float) = Path().apply {
    moveTo(xy[0], xy[1])
    for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
}

/**
 * Dessine la marque. Les valeurs par défaut donnent le logo au repos, identique à splash_logo.xml.
 * [turn] fait tourner les points autour de la maison (1 = un tour), [play] est la taille du triangle de lecture,
 * [glow] la lumière dans la maison, [festivity] la fête dont la maison
 * porte la coiffe, et [hat] l'avancée de la scène où elle tombe du ciel et fait
 * sursauter la maison (0 = pas encore là, 1 = posée sur le toit, tout au repos).
 */
internal fun DrawScope.drawHomingMark(
    turn: Float = 0f,
    play: Float = 1f,
    glow: Float = 0f,
    alpha: Float = 1f,
    festivity: Festivity? = null,
    hat: Float = 1f,
) {
    scale(size.minDimension / 108f, pivot = Offset.Zero) {
        val scene = if (festivity == null) 1f else hat
        val height = squash(scene)
        val hop: DrawTransform.() -> Unit = {
            translate(top = -10f * bump(scene, JUMP, LAND))
            scale(2f - height, height, Offset(CENTER, GROUND))
        }
        // Les oreilles de lapin et le casque passent derrière le toit.
        val behind = festivity == Festivity.EASTER || festivity == Festivity.MUSIC
        withTransform(hop) {
            if (glow > 0f) drawPath(INSIDE, Palette.Beacon, alpha = alpha * glow)
            if (behind) drawHat(festivity, hat, alpha)
            drawPath(WALLS, Palette.Text, alpha = alpha, style = WALLS_STROKE)
            drawPath(ROOF, Palette.Beacon, alpha = alpha, style = ROOF_STROKE)
            if (play > 0f) {
                // La maison cligne de l'œil une fois remise.
                val open = 1f - 0.9f * bump(scene, SETTLED, 0.99f)
                scale(play, play * open, pivot = PLAY_CENTER) {
                    drawPath(PLAY, Palette.Beacon, alpha = alpha, style = Fill)
                    drawPath(PLAY, Palette.Beacon, alpha = alpha, style = PLAY_STROKE)
                }
            }
        }
        for (i in DOT_ANGLES.indices) {
            val angle = (DOT_ANGLES[i] / 360f + turn) * 2f * PI.toFloat()
            val at = Offset(CENTER + ORBIT * cos(angle), CENTER + ORBIT * sin(angle))
            drawCircle(Palette.Beacon, DOT_RADII[i], at, alpha = alpha)
        }
        if (!behind) withTransform(hop) { drawHat(festivity, hat, alpha) }
        if (festivity != null) drawPuffs(festivity, scene, alpha)
    }
}

/** La coiffe du jour, dans le repère de la marque. */
private fun DrawScope.drawHat(festivity: Festivity?, hat: Float, markAlpha: Float) {
    if (festivity == null || hat <= 0f) return
    val alpha = markAlpha * (hat * 4f).coerceAtMost(1f)
    // Chute de plus en plus rapide, jusqu'au toit.
    val left = (1f - (hat / HIT).let { it * it }).coerceAtLeast(0f)
    withTransform({
        translate(top = -HAT_DROP * left)
        rotate(hatTilt(hat), Offset(CENTER, 24f))
    }) {
        when (festivity) {
            Festivity.CHRISTMAS -> drawSantaHat(alpha)
            Festivity.NEW_YEAR -> {
                drawPath(PARTY, VIOLET, alpha = alpha)
                drawPath(PARTY_BAND, HAT_FUR, alpha = alpha)
                drawCircle(HAT_FUR, 3.6f, Offset(54f, 5f), alpha = alpha)
            }
            Festivity.VALENTINE -> translate(54f, 13f) { drawPath(HEART, RED, alpha = alpha) }
            Festivity.EASTER -> for (side in listOf(-1f, 1f)) rotate(side * 13f, Offset(54f + side * 7f, 28f)) {
                drawOval(HAT_FUR, Offset(54f + side * 8f - 5.5f, 1f), Size(11f, 30f), alpha = alpha)
                drawOval(PINK, Offset(54f + side * 8f - 2.6f, 5f), Size(5.2f, 21f), alpha = alpha)
            }
            Festivity.MUSIC -> {
                drawArc(VIOLET, 180f, 180f, useCenter = false, Offset(18f, 12f), Size(72f, 72f), alpha, BAND_STROKE)
                for (x in listOf(12.5f, 85.5f)) drawRoundRect(VIOLET, Offset(x, 44f), Size(10f, 20f), CornerRadius(4.5f), alpha = alpha)
            }
            Festivity.BASTILLE -> Festivity.BASTILLE.bulbs.reversed().forEachIndexed { i, color ->
                drawCircle(color, 11f - 3.6f * i, Offset(54f, 14f), alpha = alpha)
            }
            Festivity.HALLOWEEN -> {
                drawPath(WITCH, VIOLET, alpha = alpha)
                drawPath(WITCH_BAND, Festivity.HALLOWEEN.bulbs.first(), alpha = alpha)
                drawOval(VIOLET, Offset(33f, 19.5f), Size(42f, 7f), alpha = alpha)
            }
        }
    }
}

/** Ce que le choc fait gicler du toit : de la neige à Noël, des confettis aux couleurs du jour sinon. */
private fun DrawScope.drawPuffs(festivity: Festivity, scene: Float, alpha: Float) {
    if (scene <= HIT || scene >= 1f) return
    val p = (scene - HIT) / (1f - HIT)
    PUFFS.forEachIndexed { i, puff ->
        // Du faîte au bord du toit, puis en cloche.
        val at = Offset(CENTER + puff.side * (30f * puff.place + puff.out * p), 24f + 24f * puff.place - puff.up * p + 60f * p * p)
        val color = if (festivity == Festivity.CHRISTMAS) Color.White else festivity.bulbs[i % festivity.bulbs.size]
        drawCircle(color, puff.radius, at, alpha = alpha * (1f - p * p))
    }
}

private fun DrawScope.drawSantaHat(alpha: Float) {
    drawPath(HAT, HAT_RED, alpha = alpha)
    drawPath(HAT_FOLD, HAT_SHADE, alpha = alpha)
    drawCircle(HAT_FUR, 5.6f, Offset(79.5f, 17f), alpha = alpha)
    drawRoundRect(HAT_FUR, Offset(36.5f, 18.5f), Size(35f, 9f), CornerRadius(4.5f), alpha = alpha)
}

/** Le logo au repos, avec sa coiffe les jours de fête. */
@Composable
internal fun HomingLogo(modifier: Modifier) {
    val festivity = LocalFestiveDay.current?.festivity
    Canvas(modifier) { drawHomingMark(festivity = festivity) }
}
