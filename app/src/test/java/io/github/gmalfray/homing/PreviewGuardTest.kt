package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.PreviewGuard
import io.github.gmalfray.homing.data.PreviewGuard.Memory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PreviewGuardTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun guard(availableMb: Long, file: File? = null) = PreviewGuard(file, { 0L }) { Memory(availableMb, 200) }

    @Test fun firstTrailerNeedsRoomForPlayerAndVideo() {
        assertTrue(guard(400).hasRoom(playerReady = false))
        assertFalse(guard(399).hasRoom(playerReady = false))
    }

    @Test fun loadedPlayerNeedsRoomForVideoOnly() {
        assertTrue(guard(280).hasRoom(playerReady = true))
        assertFalse(guard(279).hasRoom(playerReady = true))
    }

    @Test fun restsAfterAndroidRanShort() {
        var now = 1_000L
        val guard = PreviewGuard(null, { now }) { Memory(900, 200) }
        assertTrue(guard.hasRoom(playerReady = true))
        guard.ranShort()
        now += PreviewGuard.REST_MS - 1
        assertFalse(guard.hasRoom(playerReady = true))
        now += 1
        assertTrue(guard.hasRoom(playerReady = true))
    }

    @Test fun restsLongerWhenItHappensAgainSoon() {
        var now = 0L
        val guard = PreviewGuard(null, { now }) { Memory(900, 200) }
        guard.ranShort()
        // Signal répété pendant le repos : il ne le prolonge pas.
        now += PreviewGuard.REST_MS / 2
        guard.ranShort()
        now += PreviewGuard.REST_MS / 2
        assertTrue(guard.hasRoom(playerReady = true))
        guard.ranShort()
        now += PreviewGuard.LONG_REST_MS - 1
        assertFalse(guard.hasRoom(playerReady = true))
        now += 1
        assertTrue(guard.hasRoom(playerReady = true))
        // Longtemps après, le repos redevient court.
        now += PreviewGuard.RELAPSE_MS
        guard.ranShort()
        now += PreviewGuard.REST_MS
        assertTrue(guard.hasRoom(playerReady = true))
    }

    @Test fun readsFreeSwap() {
        assertEquals(47L, PreviewGuard.swapFreeMb("SwapFree:          48500 kB"))
        assertEquals(null, PreviewGuard.swapFreeMb("SwapTotal:        393212 kB"))
    }

    @Test fun keepsLatestNotesWithMemory() {
        val file = File(tmp.root, "sous-dossier/apercus.log")
        val guard = guard(465, file)
        repeat(PreviewGuard.MAX_LINES + 2) { guard.note("départ $it") }
        val lines = file.readLines()
        assertEquals(PreviewGuard.MAX_LINES, lines.size)
        assertTrue(lines.first().contains("départ 2 "))
        assertTrue(lines.last().endsWith("départ ${PreviewGuard.MAX_LINES + 1} · 465 Mo disponibles, seuil 200 Mo"))
    }

    @Test fun missingStorageIsIgnored() {
        guard(465).note("départ")
    }
}
