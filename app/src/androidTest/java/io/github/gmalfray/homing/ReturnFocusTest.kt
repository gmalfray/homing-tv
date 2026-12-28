package io.github.gmalfray.homing

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gmalfray.homing.ui.FocusBox
import io.github.gmalfray.homing.ui.LocalIsPhone
import io.github.gmalfray.homing.ui.TvScaffold
import io.github.gmalfray.homing.ui.PillButton
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Retour d'une fiche : le focus revient sur la carte ouverte, pas sur le premier élément de l'écran. */
@RunWith(AndroidJUnit4::class)
class ReturnFocusTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val loaded = mutableStateOf(true)

    private fun press(vararg keys: Int) = keys.forEach {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(it)
        rule.waitForIdle()
    }

    private fun waitFocus(tag: String) =
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    private fun show(list: @Composable () -> Unit) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
        rule.setContent {
            nav = rememberNavController()
            CompositionLocalProvider(LocalIsPhone provides false) {
                NavHost(nav, "list") {
                    composable("list") { TvScaffold(Routes.HOME, emptyList(), {}) { list() } }
                    composable("fiche") { PillButton("Lecture", {}, Modifier.testTag("lecture")) }
                }
            }
        }
        rule.waitForIdle()
    }

    @Composable
    private fun Card(tag: String) =
        FocusBox({ nav.navigate("fiche") }, Modifier.size(150.dp, 220.dp).testTag(tag)) { }

    @Test fun rowsGiveFocusBackToOpenedCard() {
        show {
            LazyColumn {
                item { PillButton("Organiser", {}, Modifier.testTag("organiser")) }
                items(6, key = { "rangee$it" }) { r ->
                    LazyRow { items(12, key = { "r$r-c$it" }) { c -> Card("r$r-c$c") } }
                }
            }
        }
        waitFocus("organiser")
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(7) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        rule.onNodeWithTag("r2-c7").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        rule.waitForIdle()
        rule.runOnIdle { nav.popBackStack() }
        waitFocus("r2-c7")
    }

    @Test fun gridGivesFocusBackToOpenedCard() {
        show {
            Column {
                PillButton("Trier", {}, Modifier.testTag("trier"))
                Box(Modifier.fillMaxWidth()) {
                    LazyVerticalGrid(GridCells.Adaptive(150.dp)) { gridItems((0 until 80).toList(), key = { it }) { Card("g$it") } }
                }
            }
        }
        waitFocus("trier")
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val opened = (0 until 80).map { "g$it" }.single { runCatching { rule.onNodeWithTag(it).assertIsFocused() }.isSuccess }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        rule.waitForIdle()
        rule.runOnIdle { nav.popBackStack() }
        waitFocus(opened)
    }

    @Test fun lateContentTakesFocusOnFirstOpening() {
        loaded.value = false
        show { if (loaded.value) PillButton("Aujourd'hui", {}, Modifier.testTag("jour")) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { loaded.value = true }
        waitFocus("jour")
    }
}
