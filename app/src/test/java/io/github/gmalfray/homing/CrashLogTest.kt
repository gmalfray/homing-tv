package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.CrashLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Date

class CrashLogTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun log() = CrashLog(File(tmp.root, "crashes.log"), "1.2.3")

    @Test fun emptyWhenNoFile() {
        assertTrue(log().entries().isEmpty())
    }

    @Test fun recordsAndReadsBack() {
        val log = log()
        log.record("main", IllegalStateException("boum"), Date(0))
        log.record("worker", RuntimeException("encore"), Date(0))
        val entries = log.entries()
        assertEquals(2, entries.size)
        assertTrue(entries[0].header.contains("v1.2.3"))
        assertTrue(entries[0].header.endsWith("fil main"))
        assertTrue(entries[0].body.startsWith("java.lang.IllegalStateException: boum"))
        assertTrue(entries[1].body.startsWith("java.lang.RuntimeException: encore"))
    }

    @Test fun keepsOnlyLatestEntries() {
        val log = log()
        repeat(CrashLog.MAX_ENTRIES + 3) { log.record("main", RuntimeException("n$it")) }
        val entries = log.entries()
        assertEquals(CrashLog.MAX_ENTRIES, entries.size)
        assertTrue(entries.last().body.startsWith("java.lang.RuntimeException: n${CrashLog.MAX_ENTRIES + 2}"))
        assertTrue(entries.first().body.startsWith("java.lang.RuntimeException: n3"))
    }

    @Test fun clearRemovesEverything() {
        val log = log()
        log.record("main", RuntimeException("x"))
        log.clear()
        assertTrue(log.entries().isEmpty())
    }

    @Test fun notesCaughtErrorsWithSourceAndShortTrace() {
        val log = CrashLog(File(tmp.root, "errors.log"), "1.2.3", CrashLog.MAX_ERRORS) { 0L }
        assertTrue(log.note("Plex · accueil", java.io.IOException("injoignable")))
        val entry = log.entries().single()
        assertTrue(entry.header.endsWith("v1.2.3 · Plex · accueil"))
        assertTrue(entry.body.startsWith("java.io.IOException: injoignable"))
        assertTrue(entry.body.lines().size <= 8)
    }

    @Test fun sameErrorIsNotedOncePerWindow() {
        var now = 0L
        val log = CrashLog(File(tmp.root, "errors.log"), "1", CrashLog.MAX_ERRORS) { now }
        assertTrue(log.note("Deluge", java.io.IOException("refus")))
        now += 3_000
        assertTrue(!log.note("Deluge", java.io.IOException("refus")))
        assertTrue(log.note("Deluge", java.io.IOException("autre")))
        now += CrashLog.REPEAT_WINDOW_MS
        assertTrue(log.note("Deluge", java.io.IOException("refus")))
        assertEquals(3, log.entries().size)
    }

    @Test fun cancellationIsNotAnError() {
        val log = CrashLog(File(tmp.root, "errors.log"), "1", CrashLog.MAX_ERRORS)
        io.github.gmalfray.homing.data.ErrorReport.log = log
        try {
            io.github.gmalfray.homing.data.ErrorReport.note("Écran", kotlinx.coroutines.CancellationException("quitté"))
            io.github.gmalfray.homing.data.ErrorReport.note("Écran", IllegalStateException("vrai souci"))
        } finally {
            io.github.gmalfray.homing.data.ErrorReport.log = null
        }
        assertEquals(1, log.entries().size)
    }

    @Test fun sameErrorFromAnotherProcessIsSkipped() {
        val file = File(tmp.root, "errors.log")
        val now = System.currentTimeMillis()
        assertTrue(CrashLog(file, "1", CrashLog.MAX_ERRORS) { now }.note("Plex", java.io.IOException("x")))
        // Nouvelle instance (autre processus) sur le même fichier : mémoire vide, mais le fichier fait foi.
        assertTrue(!CrashLog(file, "1", CrashLog.MAX_ERRORS) { now + 60_000 }.note("Plex", java.io.IOException("x")))
        assertEquals(1, CrashLog(file, "1").entries().size)
    }
}
