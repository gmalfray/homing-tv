package io.github.gmalfray.homing.ui

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Size
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Agrandissement qui amène l'image de cette bande-annonce jusqu'aux bords de son cadre. Certaines vidéos ont du noir
 * incrusté tout autour (Forrest Gump) ou de chaque côté (vieilles bandes-annonces en 4/3), et rien ne le dit, ni chez
 * TMDb ni chez YouTube. On le voit sur la petite image que YouTube tire du début de chaque vidéo : une dizaine de
 * kilo-octets, gardés sur le disque. Sans elle, 1 : la vidéo reste telle quelle.
 */
internal suspend fun trailerZoom(context: Context, videoKey: String): Float {
    val request = ImageRequest.Builder(context)
        .data("https://i.ytimg.com/vi/$videoKey/mq1.jpg")
        .size(Size.ORIGINAL)
        .allowHardware(false)
        .build()
    val frame = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return 1f
    return withContext(Dispatchers.Default) {
        val pixels = IntArray(frame.width * frame.height)
        frame.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        zoomFor(blackSide(pixels, frame.width))
    }
}

/**
 * Part de la largeur prise par le noir de chaque côté de l'image, 0 s'il n'y a rien à rattraper. Les deux côtés doivent
 * se ressembler, et la bande rester plausible : une scène sombre n'est pas un cadre.
 */
internal fun blackSide(pixels: IntArray, width: Int): Float {
    val height = pixels.size / width
    fun isBlack(x: Int) = (0 until height).count { y -> luminance(pixels[y * width + x]) >= BLACK } <= height / 20
    val limit = width / 2
    val left = (0 until limit).firstOrNull { !isBlack(it) } ?: return 0f
    val right = (0 until limit).firstOrNull { !isBlack(width - 1 - it) } ?: return 0f
    if (abs(left - right) > width * MAX_GAP) return 0f
    return (maxOf(left, right).toFloat() / width).takeIf { it in PLAUSIBLE } ?: 0f
}

/** Par pas d'un 47e : le cadre de 1504 x 846 pixels reste en pixels ronds et centré, sans trait au milieu de la vidéo. */
internal fun zoomFor(side: Float): Float = if (side <= 0f) 1f else ceil(ZOOM_STEPS / (1 - 2 * side)) / ZOOM_STEPS

private fun luminance(color: Int): Int =
    ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000

private const val ZOOM_STEPS = 47f

/**
 * Luminance sous laquelle un point est noir : le noir incrusté est pur, une scène sombre ne l'est presque jamais (La La
 * Land passait pour une vidéo à bandes à 24). Mesuré sur 11 bandes-annonces le 30/12/2026.
 */
private const val BLACK = 9
private const val MAX_GAP = 0.015f

/** Plus mince, le fondu du bord suffit. Une vidéo en 4/3 a 12,5 % de noir de chaque côté. */
private val PLAUSIBLE = 0.03f..0.16f
