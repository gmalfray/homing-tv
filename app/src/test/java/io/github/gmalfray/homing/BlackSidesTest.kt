package io.github.gmalfray.homing

import io.github.gmalfray.homing.ui.blackSide
import io.github.gmalfray.homing.ui.zoomFor
import org.junit.Assert.assertEquals
import org.junit.Test

class BlackSidesTest {
    /** Image de 320 x 180, claire entre les bandes ; [bars] : noir en haut et en bas aussi. */
    private fun frame(left: Int, right: Int, bars: Int = 0, light: Int = 0xFF808080.toInt()) = IntArray(320 * 180) { i ->
        val inside = i % 320 in left until 320 - right && i / 320 in bars until 180 - bars
        if (inside) light else 0xFF050505.toInt()
    }

    @Test
    fun `une video encadree de noir est agrandie jusqu'aux bords`() {
        val side = blackSide(frame(36, 36, bars = 37), 320)
        assertEquals(0.1125f, side, 0.001f)
        assertEquals(61 / 47f, zoomFor(side), 0.001f)
    }

    @Test
    fun `une video en 4 tiers aussi`() = assertEquals(63 / 47f, zoomFor(blackSide(frame(40, 40), 320)), 0.001f)

    @Test
    fun `une video pleine ou en cinemascope ne bouge pas`() {
        assertEquals(1f, zoomFor(blackSide(frame(0, 0), 320)), 0f)
        assertEquals(1f, zoomFor(blackSide(frame(0, 0, bars = 22), 320)), 0f)
    }

    @Test
    fun `un bord mince est laisse au fondu`() = assertEquals(0f, blackSide(frame(3, 3), 320), 0f)

    @Test
    fun `une scene sombre n'est pas un cadre`() {
        assertEquals(0f, blackSide(frame(40, 90), 320), 0f)
        assertEquals(0f, blackSide(frame(80, 80), 320), 0f)
        assertEquals(0f, blackSide(frame(0, 0, light = 0xFF050505.toInt()), 320), 0f)
        assertEquals(0f, blackSide(frame(0, 0, light = 0xFF141414.toInt()), 320), 0f)
    }
}
