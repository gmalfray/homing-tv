package io.github.gmalfray.homing

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gmalfray.homing.ui.HideClockWhen
import io.github.gmalfray.homing.ui.LocalClockCovers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** L'horloge s'efface sur une fiche défilée, et revient en haut de page ou quand la fiche est quittée. */
@RunWith(AndroidJUnit4::class)
class HideClockTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun clockHidesOnlyWhileScrolled() {
        val covers = mutableStateListOf<Any>()
        val scroll = ScrollState(0)
        var shown by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalClockCovers provides covers) {
                if (shown) {
                    HideClockWhen { scroll.value > 0 }
                    Column(Modifier.verticalScroll(scroll)) { Spacer(Modifier.height(5000.dp)) }
                }
            }
        }
        fun hidden(): Boolean { compose.waitForIdle(); return covers.isNotEmpty() }
        fun scrollTo(value: Int) = compose.runOnIdle { runBlocking { scroll.scrollTo(value) } }

        assertEquals(false, hidden())
        scrollTo(300)
        assertEquals(true, hidden())
        scrollTo(0)
        assertEquals(false, hidden())
        scrollTo(300)
        assertEquals(true, hidden())
        shown = false
        assertEquals(false, hidden())
    }
}
