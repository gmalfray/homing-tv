package io.github.gmalfray.homing

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.ui.BrandIntro
import io.github.gmalfray.homing.ui.HomePress
import io.github.gmalfray.homing.ui.HomingTheme
import io.github.gmalfray.homing.ui.LauncherScreen
import io.github.gmalfray.homing.ui.LocalApp
import io.github.gmalfray.homing.ui.LocalIsPhone
import io.github.gmalfray.homing.ui.LocalScreenPadding
import io.github.gmalfray.homing.ui.Palette
import io.github.gmalfray.homing.ui.WithFestiveDay

/**
 * Écran d'accueil (launcher) de l'appareil : surface plein écran, au menu caché, qui puise dans les données
 * de Homing. Séparé de [MainActivity] (l'app), dont il reste le point d'entrée des médias via deep-link.
 */
class LauncherActivity : ComponentActivity() {
    private var homePress by mutableStateOf(HomePress())
    private var hidden = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reportFullyDrawnWhenReady()
        setContent {
            // Un écran d'accueil ne se ferme pas : Retour, quand aucun écran du launcher ne l'utilise, est sans effet.
            BackHandler { }
            HomingTheme {
                CompositionLocalProvider(
                    LocalApp provides (application as HomingApp),
                    LocalIsPhone provides false,
                    LocalScreenPadding provides 48.dp,
                ) {
                    WithFestiveDay {
                        Box(Modifier.fillMaxSize().background(Palette.Night)) {
                            LauncherScreen(homePress = homePress)
                            BrandIntro((application as HomingApp).firstContentReady, afterSplash = false)
                        }
                    }
                }
            }
        }
    }

    /** Touche Accueil, le launcher étant déjà ouvert. Reçu avant [onResume] s'il était caché par une app. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePress = HomePress(homePress.count + 1, inFront = !hidden)
    }

    override fun onResume() {
        super.onResume()
        hidden = false
        OnScreen(this).homing = true
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        OnScreen(this).homing = false
    }

    override fun onStart() {
        super.onStart()
        (application as HomingApp).refreshPrefs()
        (application as HomingApp).stallWatch.start()
    }

    override fun onStop() {
        super.onStop()
        hidden = true
        (application as HomingApp).stallWatch.stop()
    }
}
