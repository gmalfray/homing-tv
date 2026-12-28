package io.github.gmalfray.homing

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import io.github.gmalfray.homing.data.playback.SoundFilter
import io.github.gmalfray.homing.data.playback.SoundTweaks
import io.github.gmalfray.homing.data.playback.TweaksProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class SoundFilterTest {
    /** Une seconde de son : une note de [hz] par canal, à l'amplitude donnée. Rend les amplitudes efficaces de la fin, en dB. */
    private fun levels(vararg amplitudes: Double, hz: Double = 1000.0, clear: Boolean = false, night: Boolean = false, invert: Boolean = false): List<Double> {
        val channels = amplitudes.size
        val filter = SoundFilter(RATE, channels)
        val input = ByteBuffer.allocate(RATE * channels * 2)
        for (i in 0 until RATE) amplitudes.forEachIndexed { c, a ->
            input.putShort((a * sin(2 * PI * hz * i / RATE) * 32767 * if (invert && c == 1) -1 else 1).toInt().toShort())
        }
        input.flip()
        val output = ByteBuffer.allocate(input.capacity())
        filter.process(input, output, clear, night)
        output.flip()
        val sums = DoubleArray(channels)
        for (i in 0 until RATE) for (c in 0 until channels) {
            val s = output.getShort() / 32768.0
            assertTrue(abs(s) <= 0.98)
            if (i >= RATE / 2) sums[c] += s * s
        }
        return sums.map { 20 * log10(sqrt(it / (RATE / 2)) + 1e-9) }
    }

    @Test
    fun `en cinq points un, le centre ressort des autres canaux`() {
        val plain = levels(0.1, 0.1, 0.1, 0.1, 0.1, 0.1)
        val clear = levels(0.1, 0.1, 0.1, 0.1, 0.1, 0.1, clear = true)
        assertTrue(clear[2] - plain[2] > 3)
        for (c in listOf(0, 1, 3, 4, 5)) assertEquals(-3.1, clear[c] - plain[c], 0.2)
    }

    @Test
    fun `en stereo, ce qui est commun aux deux cotes monte et le reste baisse`() {
        val plain = levels(0.1, 0.1, hz = 2200.0)
        assertEquals(5.0, levels(0.1, 0.1, hz = 2200.0, clear = true)[0] - plain[0], 0.2)
        assertEquals(-3.1, levels(0.1, 0.1, hz = 2200.0, clear = true, invert = true)[0] - plain[0], 0.2)
        // Les graves, où sont les explosions, ne montent pas avec les voix.
        assertEquals(0.0, levels(0.1, 0.1, hz = 60.0, clear = true)[0] - levels(0.1, 0.1, hz = 60.0)[0], 0.2)
    }

    @Test
    fun `la nuit, l'ecart entre fort et faible se resserre`() {
        fun gap(night: Boolean) = levels(0.8, 0.8, night = night)[0] - levels(0.03, 0.03, night = night)[0]
        assertEquals(28.5, gap(false), 0.3)
        assertTrue("${gap(true)}", gap(true) < 13)
        // Une voix basse monte, une explosion baisse.
        assertTrue(levels(0.03, 0.03, night = true)[0] > levels(0.03, 0.03)[0] + 5)
        assertTrue(levels(0.8, 0.8, night = true)[0] < levels(0.8, 0.8)[0] - 8)
    }

    @Test
    fun `aucun reglage ne fait saturer le son`() {
        levels(0.95, 0.95, 0.95, 0.95, 0.95, 0.95, clear = true, night = true)
        levels(0.95, 0.95, hz = 2200.0, clear = true)
        levels(0.95, clear = true, night = true)
    }

    @Test
    fun `le lecteur peut vider et fermer le traitement plusieurs fois, meme jamais regle`() {
        val processor = TweaksProcessor(SoundTweaks(clearVoices = true, night = true))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.reset()
        processor.configure(AudioProcessor.AudioFormat(RATE, 6, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(ByteBuffer.allocateDirect(1200).order(ByteOrder.nativeOrder()))
        assertEquals(1200, processor.output.remaining())
        processor.reset()
        processor.reset()
    }

    private companion object { const val RATE = 48_000 }
}
