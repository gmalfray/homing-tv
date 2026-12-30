package io.github.gmalfray.homing.data.playback

import java.nio.ByteBuffer
import kotlin.math.pow

/** Un plan d'une image décodée : [rowStride] octets par ligne, [pixelStride] entre deux valeurs. */
class YuvPlane(private val data: ByteBuffer, private val rowStride: Int, private val pixelStride: Int) {
    fun at(x: Int, y: Int) = data.get(y * rowStride + x * pixelStride).toInt() and 0xFF
}

/** Image telle que les décodeurs la rendent : la luminosité de chaque point, la couleur pour quatre. */
class YuvPicture(
    private val luma: YuvPlane,
    private val u: YuvPlane,
    private val v: YuvPlane,
    private val left: Int,
    private val top: Int,
    private val width: Int,
    private val height: Int,
) {
    /** Points ARGB de l'image réduite. [hdr] : ramenée à la luminosité d'un écran ordinaire, sinon elle serait grise. */
    fun scaledTo(outWidth: Int, outHeight: Int, bt601: Boolean, hdr: Boolean): IntArray {
        val redV = if (bt601) 1.596f else 1.793f
        val greenU = if (bt601) 0.391f else 0.213f
        val greenV = if (bt601) 0.813f else 0.533f
        val blueU = if (bt601) 2.018f else 2.112f
        fun shown(value: Float): Int = value.toInt().coerceIn(0, 255).let { if (hdr) HDR_TO_SDR[it] else it }
        val out = IntArray(outWidth * outHeight)
        for (y in 0 until outHeight) {
            val y0 = top + y * height / outHeight
            val y1 = top + (2 * y + 1) * height / (2 * outHeight)
            for (x in 0 until outWidth) {
                val x0 = left + x * width / outWidth
                val x1 = left + (2 * x + 1) * width / (2 * outWidth)
                // Moyenne de quatre points : les traits fins ne scintillent pas.
                val light = (luma.at(x0, y0) + luma.at(x1, y0) + luma.at(x0, y1) + luma.at(x1, y1)) / 4f
                val c = 1.164f * (light - 16)
                val cu = u.at(x0 / 2, y0 / 2) - 128
                val cv = v.at(x0 / 2, y0 / 2) - 128
                val r = shown(c + redV * cv)
                val g = shown(c - greenU * cu - greenV * cv)
                val b = shown(c + blueU * cu)
                out[y * outWidth + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    private companion object {
        /** Courbe PQ des films HDR, le blanc ordinaire à 203 cd/m², les hautes lumières resserrées. */
        val HDR_TO_SDR = IntArray(256) { i ->
            val e = (i / 255.0).pow(1 / 78.84375)
            val nits = 10_000 * (maxOf(e - 0.8359375, 0.0) / (18.8515625 - 18.6875 * e)).pow(1 / 0.1593017578125)
            val x = nits / 203
            (255 * (x * (1 + x / 24) / (1 + x) * 1.4).coerceAtMost(1.0).pow(1 / 2.2)).toInt()
        }
    }
}
