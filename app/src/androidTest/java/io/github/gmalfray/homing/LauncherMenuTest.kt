package io.github.gmalfray.homing

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.ui.HiddenMenu
import io.github.gmalfray.homing.ui.LocalApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Menu caché du launcher : il s'ouvre sur l'écran courant, se parcourt de haut en bas et se ferme par Droite. */
@RunWith(AndroidJUnit4::class)
class LauncherMenuTest {
    @get:Rule val rule = createComposeRule()

    private var open by mutableStateOf(true)
    private val chosen = mutableListOf<String>()

    private fun press(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        rule.waitForIdle()
    }

    @Before fun show() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HomingApp
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                if (open) HiddenMenu(Routes.HOME, listOf(PlexDirectory("1", "Films", "movie")), { chosen += it }, { open = false })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Accueil").assertIsFocused()
    }

    @Test fun rightCloses() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFalse(open)
    }

    @Test fun currentScreenOnlyCloses() {
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(open)
        assertEquals(emptyList<String>(), chosen)
    }

    @Test fun librariesFollowSearch() {
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithText("Films").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(Routes.library("1")), chosen)
    }
}
