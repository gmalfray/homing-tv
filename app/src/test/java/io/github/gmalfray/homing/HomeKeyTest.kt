package io.github.gmalfray.homing

import android.view.KeyEvent
import io.github.gmalfray.homing.data.media.HomeKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeKeyTest {
    private var opened = 0
    private var replacing = true
    private val key = HomeKey({ replacing }, { opened++ })

    @Test fun `un appui ouvre Homing une seule fois, au relachement`() {
        assertTrue(key.handle(KeyEvent.KEYCODE_HOME, true, 0))
        assertTrue(key.handle(KeyEvent.KEYCODE_HOME, true, 1))
        assertEquals(0, opened)
        assertTrue(key.handle(KeyEvent.KEYCODE_HOME, false, 0))
        assertEquals(1, opened)
    }

    @Test fun `reglage coupe, la touche reste au systeme`() {
        replacing = false
        assertFalse(key.handle(KeyEvent.KEYCODE_HOME, true, 0))
        assertFalse(key.handle(KeyEvent.KEYCODE_HOME, false, 0))
        assertEquals(0, opened)
    }

    @Test fun `les autres touches passent`() {
        assertFalse(key.handle(KeyEvent.KEYCODE_BACK, true, 0))
        assertEquals(0, opened)
    }
}
