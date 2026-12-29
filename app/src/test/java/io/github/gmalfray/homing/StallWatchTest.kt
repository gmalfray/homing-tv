package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.StallWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

class StallWatchTest {
    private val reports = mutableListOf<String>()
    private val watched = Executors.newSingleThreadExecutor()
    private val stack = arrayOf(StackTraceElement("android.webkit.WebView", "onResume", null, 0))

    private fun watch() = StallWatch({ watched.execute(it) }, { stack }, { reports += it }, stallMs = 50, clock = { System.nanoTime() / 1_000_000 })

    @Test fun `un accueil qui repond ne laisse rien`() {
        watch().check()
        assertTrue(reports.isEmpty())
    }

    @Test fun `un accueil fige est inscrit une fois, avec ce qui l'occupait`() {
        watched.execute { Thread.sleep(300) }
        watch().check()
        assertEquals(1, reports.size)
        assertTrue(reports[0], reports[0].endsWith("WebView.onResume"))
    }
}
