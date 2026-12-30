package io.github.gmalfray.homing.data.playback

import kotlin.math.abs
import kotlin.math.roundToInt

/** Un mode d'affichage de la télé. */
data class ScreenMode(val id: Int, val width: Int, val height: Int, val rate: Float)

/**
 * Mode à demander pour que chaque image d'une vidéo à [fps] reste affichée aussi longtemps que les autres, sans changer
 * de définition. Null si le mode actuel convient déjà, ou si la télé n'a rien de mieux.
 */
fun modeFor(fps: Double, current: ScreenMode, modes: List<ScreenMode>): ScreenMode? {
    if (fps < MIN_FPS || fits(fps, current.rate)) return null
    return modes.filter { it.width == current.width && it.height == current.height && fits(fps, it.rate) }
        // La plus exacte d'abord (23,976 et non 24), puis la plus rapide : les commandes y restent fluides.
        .minWithOrNull(compareBy<ScreenMode> { (drift(fps, it.rate) / FINE).roundToInt() }.thenByDescending { it.rate })
}

private fun drift(fps: Double, rate: Float): Double {
    val times = (rate / fps).roundToInt().coerceAtLeast(1)
    return abs(rate / (fps * times) - 1)
}

private fun fits(fps: Double, rate: Float) = drift(fps, rate) < TOLERANCE

private const val MIN_FPS = 10.0

/** 24 et 23,976 images par seconde diffèrent de 0,1 % : une image répétée toutes les 40 secondes, invisible. */
private const val TOLERANCE = 0.002
private const val FINE = 0.0005
