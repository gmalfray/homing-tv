package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.RemoteConfigServer
import io.github.gmalfray.homing.ui.delayLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    @Test
    fun tailles() {
        assertEquals("", formatSize(0))
        assertEquals("512 o", formatSize(512))
        assertEquals("700 Mo", formatSize(700L * 1024 * 1024))
        assertEquals("4,0 Go", formatSize(4L * 1024 * 1024 * 1024))
        assertEquals("1,5 Go", formatSize(1610612736))
    }

    @Test
    fun durees() {
        assertEquals("", formatDuration(null))
        assertEquals("47 min", formatDuration(47 * 60_000L))
        assertEquals("1 h 52", formatDuration(112 * 60_000L))
        assertEquals("2 h 05", formatDuration(125 * 60_000L))
        assertEquals("12 min", formatEta(720))
        assertEquals("2 h 05", formatEta(7500))
        assertEquals("", formatEta(0))
    }

    @Test
    fun `decode un formulaire envoye par le navigateur`() {
        val form = RemoteConfigServer.parseForm("pin=123456&delugeUrl=https%3A%2F%2Fbox.test%2Fdeluge&moviesPath=%2Fdata%2FMes+films&vide=")
        assertEquals("123456", form["pin"])
        assertEquals("https://box.test/deluge", form["delugeUrl"])
        assertEquals("/data/Mes films", form["moviesPath"])
        assertEquals("", form["vide"])
        assertEquals("a &lt; b &amp; &quot;c&quot;", RemoteConfigServer.escape("a < b & \"c\""))
    }

    @Test fun previewDelays() {
        assertEquals(listOf("0,5 s", "1 s", "2,5 s", "5 s", "10 s"), AppSettings.PREVIEW_DELAYS_MS.map(::delayLabel))
        assertEquals(2_500, AppSettings().previewDelayMs)
        assertEquals(1, AppSettings().previewPlays)
        assertTrue(AppSettings().previewPlays in AppSettings.PREVIEW_PLAYS)
    }
}
