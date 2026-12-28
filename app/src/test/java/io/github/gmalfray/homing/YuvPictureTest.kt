package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.YuvPicture
import io.github.gmalfray.homing.data.playback.YuvPlane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class YuvPictureTest {
    /** Image 8 × 8, lignes de 10 octets, couleurs entrelacées : la moitié gauche [a], la droite [b], en YUV. */
    private fun picture(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): YuvPicture {
        fun side(x: Int) = if (x < 4) a else b
        val luma = ByteArray(80) { if (it % 10 < 8) side(it % 10).first.toByte() else 0 }
        val colors = ByteArray(40) { i -> val x = i % 10; if (x >= 8) 0 else side(x / 2 * 2).let { if (x % 2 == 0) it.second else it.third }.toByte() }
        return YuvPicture(
            YuvPlane(ByteBuffer.wrap(luma), 10, 1),
            YuvPlane(ByteBuffer.wrap(colors), 10, 2),
            YuvPlane(ByteBuffer.wrap(colors, 1, 39).slice(), 10, 2),
            0, 0, 8, 8,
        )
    }

    private fun near(expected: Int, actual: Int) =
        listOf(16, 8, 0).forEach { s -> assertTrue("%08x %08x".format(expected, actual), abs((expected shr s and 0xFF) - (actual shr s and 0xFF)) <= 4) }

    @Test fun keepsColorsAndSides() {
        // Rouge et bleu purs en BT.709.
        val out = picture(Triple(63, 102, 240), Triple(32, 240, 118)).scaledTo(4, 4, bt601 = false, hdr = false)
        near(0xFFFF0000.toInt(), out[0])
        near(0xFF0000FF.toInt(), out[3])
        near(0xFFFF0000.toInt(), out[12])
    }

    @Test fun blackAndWhite() {
        val out = picture(Triple(16, 128, 128), Triple(235, 128, 128)).scaledTo(2, 2, bt601 = true, hdr = false)
        near(0xFF000000.toInt(), out[0])
        near(0xFFFFFFFF.toInt(), out[1])
    }

    @Test fun hdrIsBrightened() {
        val plain = picture(Triple(110, 128, 128), Triple(110, 128, 128))
        val sdr = plain.scaledTo(1, 1, bt601 = false, hdr = false)[0] and 0xFF
        val hdr = plain.scaledTo(1, 1, bt601 = false, hdr = true)[0] and 0xFF
        assertEquals(109, sdr)
        assertTrue("$hdr", hdr in 100..170)
    }
}
