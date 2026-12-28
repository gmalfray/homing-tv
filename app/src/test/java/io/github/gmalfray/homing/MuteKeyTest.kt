package io.github.gmalfray.homing

import android.view.KeyEvent
import io.github.gmalfray.homing.data.media.MuteKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuteKeyTest {
    private val mute = KeyEvent.KEYCODE_VOLUME_MUTE
    private var toggles = 0
    private val key = MuteKey()

    @Test fun `sans apercu, muet reste au systeme`() {
        assertFalse(key.handle(mute, true, 0))
        assertFalse(key.handle(mute, false, 0))
    }

    @Test fun `pendant l'apercu, un appui bascule une fois, meme maintenu`() {
        key.action = { toggles++ }
        assertTrue(key.handle(mute, true, 0))
        assertTrue(key.handle(mute, true, 1))
        assertTrue(key.handle(mute, false, 0))
        assertEquals(1, toggles)
    }

    @Test fun `le relachement suit l'appui si l'apercu change entre les deux`() {
        key.action = { toggles++ }
        key.handle(mute, true, 0)
        key.action = null
        assertTrue(key.handle(mute, false, 0))
        key.handle(mute, true, 0)
        key.action = { toggles++ }
        assertFalse(key.handle(mute, false, 0))
        assertEquals(1, toggles)
    }

    @Test fun `les autres touches passent`() {
        key.action = { toggles++ }
        for (code in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP)) {
            assertFalse(key.handle(code, true, 0))
        }
        assertEquals(0, toggles)
    }
}
