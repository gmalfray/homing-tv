package io.github.gmalfray.homing.data.cast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Base64
import androidx.annotation.FontRes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import io.github.gmalfray.homing.R
import io.github.gmalfray.homing.ui.FestiveDay
import io.github.gmalfray.homing.ui.Palette
import io.github.gmalfray.homing.ui.drawFestiveSky
import io.github.gmalfray.homing.ui.drawGarland
import io.github.gmalfray.homing.ui.drawHomingMark
import java.io.ByteArrayOutputStream

/**
 * Écran Homing montré à la télé tant qu'aucune vidéo n'est lancée. Le récepteur de Google n'est pas personnalisable sans
 * inscription payante, mais il sait afficher une image : celle-ci voyage dans l'adresse même, sans serveur. Un jour
 * de fête, elle porte le décor de [day], figé.
 */
internal fun welcomeImage(context: Context, day: FestiveDay?): String {
    val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(ContextCompat.getColor(context, R.color.night))
    val size = Size(WIDTH.toFloat(), HEIGHT.toFloat())
    CanvasDrawScope().draw(Density(WIDTH / TV_WIDTH_DP), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), size) {
        if (day != null) {
            drawFestiveSky(day.festivity, SKY_AT_S, 1f)
            drawGarland(day.festivity, Path(), 0)
        }
        val side = (WIDTH - LOGO) / 2f
        inset(side, LOGO_TOP.toFloat(), side, (HEIGHT - LOGO_TOP - LOGO).toFloat()) { drawHomingMark(festivity = day?.festivity) }
    }
    fun write(text: String, y: Float, height: Float, @FontRes font: Int, weight: Int, color: Color) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            textSize = height
            textAlign = Paint.Align.CENTER
            typeface = ResourcesCompat.getFont(context, font)
            fontVariationSettings = "'wght' $weight"
        }
        canvas.drawText(text, WIDTH / 2f, y, paint)
    }
    write("Homing", LOGO_TOP + LOGO + 90f, 96f, R.font.bricolage_grotesque, 700, Palette.Beacon)
    if (day != null) write(day.greeting, LOGO_TOP + LOGO + 160f, 44f, R.font.dm_sans, 500, Palette.Text)
    // La neige ou les confettis alourdissent l'image : on la compresse un peu plus s'il le faut.
    val image = QUALITIES.asSequence().map { encode(bitmap, it) }.firstOrNull { it.length <= WELCOME_MAX } ?: encode(bitmap, QUALITIES.last())
    bitmap.recycle()
    return image
}

private fun encode(bitmap: Bitmap, quality: Int): String {
    val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
    return "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
}

private const val WIDTH = 1280
private const val HEIGHT = 720
private const val LOGO = 300
private const val LOGO_TOP = 150

/** Largeur d'une télé dans l'app : le décor garde ici les mêmes proportions que sur l'accueil. */
private const val TV_WIDTH_DP = 960f

/** Instant de l'animation de fête où l'image est prise. */
private const val SKY_AT_S = 3.5f
private val QUALITIES = listOf(85, 75, 65, 50)

/** Un message Cast ne dépasse pas 64 Ko. */
internal const val WELCOME_MAX = 60_000
