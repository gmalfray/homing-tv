package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.reserveBytes
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackReserveTest {
    private val mo = 1024L * 1024
    private val hour = 3_600_000L

    @Test fun `cinq minutes de vidéo`() = assertEquals(300 * mo, reserveBytes(3_600 * mo, hour, 5, 50_000 * mo, metered = false))

    @Test fun `moins sur une connexion payante`() = assertEquals(400 * mo, reserveBytes(36_000 * mo, hour, 5, 50_000 * mo, metered = true))

    @Test fun `un téléphone presque plein garde sa place`() = assertEquals(50 * mo, reserveBytes(3_600 * mo, hour, 5, 200 * mo, metered = false))

    @Test fun `durée inconnue`() = assertEquals(0L, reserveBytes(3_600 * mo, 0, 5, 50_000 * mo, metered = false))

    @Test fun `la durée choisie`() = assertEquals(1200 * mo, reserveBytes(3_600 * mo, hour, 20, 50_000 * mo, metered = false))
}
