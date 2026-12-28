package io.github.gmalfray.homing

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.ui.BackArrowLink
import io.github.gmalfray.homing.ui.BackButton
import io.github.gmalfray.homing.ui.LocalIsPhone
import io.github.gmalfray.homing.ui.PillButton
import io.github.gmalfray.homing.ui.SeasonTabsRow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fiche série : Haut ramène à l'onglet de la saison affichée, pas au plus proche du bouton quitté. */
@RunWith(AndroidJUnit4::class)
class SeasonTabsTest {
    @get:Rule val rule = createComposeRule()

    private fun press(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        rule.waitForIdle()
    }

    private fun assertTabFocused(label: String) =
        rule.onNode(isFocused() and (hasText(label) or hasAnyDescendant(hasText(label)))).assertIsFocused()

    @Test fun upReachesTheDisplayedSeason() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val seasons = (1..4).map { PlexItem(ratingKey = "s$it", type = "season", title = "Saison $it", index = it) }
        rule.setContent {
            var selected by remember { mutableStateOf("s3") }
            CompositionLocalProvider(LocalIsPhone provides false) {
                Column {
                    SeasonTabsRow(seasons, selected, { selected = it }, {})
                    PillButton("Lecture", {}, Modifier.testTag("lecture"))
                }
            }
        }
        rule.onNodeWithTag("lecture").requestFocus()
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTabFocused("Saison 3")
        // Une fois dans les onglets, on circule normalement et le choix suit.
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTabFocused("Saison 2")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTabFocused("Saison 2")
    }

    @Test fun backArrowAndTabsAreLinked() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val seasons = (1..3).map { PlexItem(ratingKey = "s$it", type = "season", title = "Saison $it", index = it) }
        val link = BackArrowLink()
        val arrow = FocusRequester()
        val actions = FocusRequester()
        rule.setContent {
            CompositionLocalProvider(LocalIsPhone provides false) {
                Box {
                    Column(Modifier.padding(start = 100.dp)) {
                        SeasonTabsRow(seasons, "s2", {}, {}, backArrow = link)
                        PillButton("Lecture", {}, Modifier.focusRequester(actions).testTag("lecture"))
                    }
                    DisposableEffect(Unit) { link.arrow = arrow; onDispose { link.arrow = null } }
                    BackButton({}, Modifier.testTag("fleche").focusRequester(arrow).focusProperties { down = actions; right = link.right ?: actions })
                }
            }
        }
        rule.onNodeWithTag("fleche").requestFocus()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTabFocused("Saison 2")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTabFocused("Saison 1")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        rule.onNodeWithTag("fleche").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithTag("lecture").assertIsFocused()
    }
}
