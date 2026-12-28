package io.github.gmalfray.homing

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gmalfray.homing.ui.InitialRowFocus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Launcher : les rangées arrivent dans le désordre (TMDb depuis le cache, puis Plex au-dessus). Le focus de
 * départ doit suivre la tête de liste tant que l'utilisateur n'a pas bougé, puis ne plus jamais sauter.
 */
@RunWith(AndroidJUnit4::class)
class InitialRowFocusTest {
    @get:Rule val rule = createComposeRule()

    private val rows = mutableStateListOf("cinema")
    private val userMoved = mutableStateOf(false)

    private fun show() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
        rule.setContent {
            val listState = rememberLazyListState()
            val firstRow = remember { FocusRequester() }
            InitialRowFocus(rows.firstOrNull(), userMoved.value, listState, firstRow)
            LazyColumn(state = listState) {
                itemsIndexed(rows, key = { _, r -> r }) { i, row ->
                    Box(if (i == 0) Modifier.focusRequester(firstRow) else Modifier) {
                        Row {
                            repeat(3) { c ->
                                Box(Modifier.size(40.dp).testTag("$row-$c").focusable())
                            }
                        }
                    }
                }
            }
        }
    }

    @Test fun focusFollowsRowsInsertedAbove() {
        show()
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithTag("cinema-0").assertIsFocused() }.isSuccess }
        // Les rangées Plex arrivent et s'insèrent au-dessus : le focus monte sur la nouvelle tête.
        rule.runOnIdle { rows.add(0, "deck") }
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithTag("deck-0").assertIsFocused() }.isSuccess }
    }

    @Test fun focusStaysOnceUserMoved() {
        show()
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithTag("cinema-0").assertIsFocused() }.isSuccess }
        rule.runOnIdle { userMoved.value = true }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithTag("cinema-1").assertIsFocused()
        rule.runOnIdle { rows.add(0, "deck") }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithTag("cinema-1").assertIsFocused()
    }
}
