package io.github.gmalfray.homing

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.ui.LocalApp
import io.github.gmalfray.homing.ui.LocalIsPhone
import io.github.gmalfray.homing.ui.TvScaffold
import io.github.gmalfray.homing.ui.PillButton
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Navigation à la télécommande dans l'enveloppe commune des écrans principaux (contenu et menu caché) :
 * les touches sont envoyées comme par une vraie télécommande, puis on vérifie où est le focus.
 */
@RunWith(AndroidJUnit4::class)
class RemoteNavigationTest {
    @get:Rule val rule = createComposeRule()

    private val libraries = listOf(
        PlexDirectory(key = "1", title = "Films", type = "movie"),
        PlexDirectory(key = "2", title = "Séries TV", type = "show"),
    )
    private val navigated = mutableStateListOf<String>()
    private val clicked = mutableStateListOf<String>()

    private fun press(vararg keys: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        keys.forEach {
            instrumentation.sendKeyDownUpSync(it)
            rule.waitForIdle()
        }
    }

    private fun showScreen(current: String, onBack: () -> Unit = {}) {
        // Une télé n'est jamais en mode tactile : sans cela, les éléments cliquables ne prennent pas le focus.
        // Une touche de la télécommande fait sortir la fenêtre du mode tactile, comme sur la télé.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HomingApp
        val route = mutableStateOf(current)
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalApp provides app, LocalIsPhone provides false) {
                BackHandler { onBack() }
                TvScaffold(
                    current = route.value,
                    libraries = libraries,
                    onNavigate = { navigated += it; route.value = it },
                ) { Body() }
            }
        }
        rule.waitForIdle()
    }

    @Composable
    private fun Body() {
        Column {
            Row {
                PillButton("Premier", { clicked += "Premier" }, Modifier.testTag("premier"))
                PillButton("Deuxième", { clicked += "Deuxième" }, Modifier.testTag("deuxieme"))
            }
            PillButton("Dessous", { clicked += "Dessous" }, Modifier.testTag("dessous"))
            Text("Contenu de l'écran")
        }
    }

    private fun doubleLeft() = press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT)

    @Test fun focusStartsInContentWithoutMenu() {
        showScreen(Routes.HOME)
        rule.onNodeWithTag("premier").assertIsFocused()
        rule.onNodeWithText("Accueil").assertDoesNotExist()
    }

    @Test fun singleLeftStaysInContent() {
        showScreen(Routes.DOWNLOADS)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        rule.onNodeWithTag("premier").assertIsFocused()
        rule.onNodeWithText("Réglages").assertDoesNotExist()
    }

    @Test fun doubleLeftOpensMenuOnCurrentScreen() {
        showScreen(Routes.DOWNLOADS)
        doubleLeft()
        rule.onNodeWithText("Téléchargements").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithText("Réglages").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(Routes.SETTINGS), navigated.toList())
    }

    @Test fun oneBackLeavesTheScreen() {
        var left = 0
        showScreen(Routes.DOWNLOADS) { left++ }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BACK)
        assertEquals(1, left)
    }

    @Test fun rightClosesMenuAndRestoresFocus() {
        showScreen(Routes.HOME)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithTag("deuxieme").assertIsFocused()
        doubleLeft()
        rule.onNodeWithText("Accueil").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithText("Accueil").assertDoesNotExist()
        rule.onNodeWithTag("deuxieme").assertIsFocused()
    }

    @Test fun dpadMovesWithinContentAndCenterClicks() {
        showScreen(Routes.HOME)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithTag("deuxieme").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithTag("dessous").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Dessous"), clicked.toList())
        assertEquals(emptyList<String>(), navigated.toList())
    }
}
