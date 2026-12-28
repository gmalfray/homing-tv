package io.github.gmalfray.homing

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gmalfray.homing.ui.LocalIsPhone
import io.github.gmalfray.homing.ui.returnsToTop
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Remonter à la première rangée ramène la page tout en haut, marge comprise (l'horloge en dépend). */
@RunWith(AndroidJUnit4::class)
class ReturnToTopTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun firstRowBringsPageBackToTop() {
        val list = LazyListState()
        compose.setContent {
            CompositionLocalProvider(LocalIsPhone provides false) {
                LazyColumn(Modifier.height(300.dp), state = list, contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp)) {
                    items(8) { i ->
                        val top = if (i == 0) Modifier.returnsToTop(list) else Modifier
                        Box(top.fillMaxWidth().height(120.dp).testTag("row$i").focusable())
                    }
                }
            }
        }
        compose.onNodeWithTag("row0").requestFocus()
        repeat(4) { press(AndroidKeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(true, list.canScrollBackward)
        repeat(4) { press(AndroidKeyEvent.KEYCODE_DPAD_UP) }
        compose.onNodeWithTag("row0").assertIsFocused()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(false, list.canScrollBackward)
    }

    private fun press(code: Int) {
        for (action in listOf(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.ACTION_UP)) {
            compose.onRoot().performKeyPress(KeyEvent(AndroidKeyEvent(action, code)))
        }
        compose.waitForIdle()
    }
}
