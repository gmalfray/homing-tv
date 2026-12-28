package io.github.gmalfray.homing

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.ui.LocalApp
import io.github.gmalfray.homing.ui.LocalIsPhone
import io.github.gmalfray.homing.ui.LocalScreenPadding
import io.github.gmalfray.homing.ui.TmdbLandscapeRow
import io.github.gmalfray.homing.ui.railLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Rangées du launcher : haut et bas arrivent sur une carte prévisible, et les cartes restent dans l'écran. */
@RunWith(AndroidJUnit4::class)
class LauncherRailTest {
    @get:Rule val rule = createComposeRule()

    private val first = FocusRequester()
    private val rows = mutableStateMapOf<Int, List<TmdbItem>>()

    private fun card(row: Int, i: Int) = TmdbItem(id = row * 100 + i, title = "r$row-c$i", mediaType = "movie")

    private fun press(vararg keys: Int) = keys.forEach {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(it)
        rule.waitForIdle()
    }

    private fun right(times: Int) = repeat(times) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
    private fun down() = press(KeyEvent.KEYCODE_DPAD_DOWN)
    private fun up() = press(KeyEvent.KEYCODE_DPAD_UP)

    private fun focused(): String? = rule.onNode(isFocused()).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()

    private fun show() {
        repeat(5) { r -> rows[r] = List(12) { card(r, it) } }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HomingApp
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalIsPhone provides false, LocalScreenPadding provides 48.dp) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(5, key = { it }) { r ->
                        Box(if (r == 0) Modifier.focusRequester(first) else Modifier) { TmdbLandscapeRow("Rangée $r", rows.getValue(r), {}, {}) }
                    }
                }
            }
        }
        // Comme au démarrage du launcher : le focus est demandé pour la première rangée.
        rule.runOnIdle { first.requestFocus() }
        rule.waitForIdle()
        assertEquals("r0-c0", focused())
    }

    @Test fun firstCardLeadsToFirstCard() {
        show()
        for (r in 1..4) { down(); assertEquals("r$r-c0", focused()) }
        for (r in 3 downTo 0) { up(); assertEquals("r$r-c0", focused()) }
    }

    @Test fun eachRowRemembersItsCard() {
        show()
        right(6)
        down()
        assertEquals("r1-c0", focused())
        right(2)
        repeat(3) { down() }
        assertEquals("r4-c0", focused())
        repeat(3) { up() }
        assertEquals("r1-c2", focused())
        up()
        assertEquals("r0-c6", focused())
    }

    @Test fun newFirstCardIsReachedInUnvisitedRow() {
        show()
        rule.runOnIdle { rows[1] = listOf(card(1, 50)) + rows.getValue(1) }
        rule.waitForIdle()
        down()
        assertEquals("r1-c50", focused())
    }

    @Test fun leftAndRightStayInRow() {
        show()
        down()
        right(5)
        up()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("r0-c0", focused())
        right(15)
        assertEquals("r0-c11", focused())
    }

    @Test fun visibleCardsAreWhole() {
        show()
        val hasCard = SemanticsMatcher("carte") { n ->
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("r0-c") } == true
        }
        // Cartes sans le focus (l'autre est grossie) : toujours calées sur la marge, à un pas entier.
        (List(11) { KeyEvent.KEYCODE_DPAD_RIGHT } + List(11) { KeyEvent.KEYCODE_DPAD_LEFT }).forEach { key ->
            press(key)
            val width = rule.onRoot().fetchSemanticsNode().size.width
            val margin = with(rule.density) { 48.dp.toPx() }
            // Les cartes que la rangée prépare hors écran ne sont pas placées : leur position ne veut rien dire.
            val placed = rule.onAllNodes(hasCard and !isFocused()).fetchSemanticsNodes().filter { it.layoutInfo.isPlaced }
            val visible = placed
                .map { it.positionInRoot.x to it.positionInRoot.x + it.size.width }
                .filter { (left, right) -> right > margin - 16 && left < width - margin + 16 }
            val seen = "touche $key, largeur $width px, densité ${rule.density.density}, cartes " +
                placed.map { "${it.config[SemanticsProperties.ContentDescription].first()} à ${it.positionInRoot.x} (${it.size.width})" }
            // Le nombre de cartes dépend de la largeur de l'écran en dp (quatre sur une télé).
            val expected = railLayout(with(rule.density) { width.toDp() }, 48.dp).count - 1
            assertEquals("cartes entières à côté de celle qui a le focus : $seen", expected, visible.size)
            visible.forEach { (left, right) -> assertTrue("carte coupée : $left à $right, $seen", left >= margin - 2 && right <= width - margin + 2) }
        }
    }
}
