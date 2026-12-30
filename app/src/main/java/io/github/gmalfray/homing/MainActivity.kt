package io.github.gmalfray.homing

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import io.github.gmalfray.homing.data.remote.TvControlsService
import io.github.gmalfray.homing.ui.HomingTheme
import io.github.gmalfray.homing.ui.LocalApp
import io.github.gmalfray.homing.ui.Palette
import io.github.gmalfray.homing.ui.WithFestiveDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /**
     * Contenu demandé de l'extérieur (launcher, vignette de l'accueil Android TV). Il devient la destination de
     * départ : un seul Retour ressort d'où l'on vient, sans passer par l'accueil de l'app.
     */
    private var opened by mutableStateOf(Opened(null, false, 0))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reportFullyDrawnWhenReady()
        // Le logo du système est au même endroit que le nôtre : retiré sans fondu, l'animation prend sa suite.
        val splashGone = MutableStateFlow(Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener {
                it.remove()
                splashGone.value = true
            }
        }
        // Le logo du fond de fenêtre ne sert qu'au démarrage : Homing déjà ouvert, il clignoterait à chaque fiche.
        if ((application as HomingApp).firstContentReady.value) window.setBackgroundDrawableResource(R.color.night)
        open(intent)
        setContent {
            HomingTheme {
                CompositionLocalProvider(LocalApp provides (application as HomingApp)) { WithFestiveDay {
                    Box(Modifier.fillMaxSize().background(Palette.Night)) {
                        // Une nouvelle demande repart d'une navigation neuve. Passer par le deep-link de la
                        // navigation relancerait la tâche et fermerait le launcher, qui la partage.
                        key(opened.count) { AppNav(opened.route, opened.fromLauncher, onLeave = ::finish) }
                        io.github.gmalfray.homing.ui.BrandIntro((application as HomingApp).firstContentReady, afterSplash = true, splashGone = splashGone)
                    }
                } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    override fun onResume() {
        super.onResume()
        OnScreen(this).homing = true
    }

    override fun onStart() {
        super.onStart()
        val app = application as HomingApp
        app.appShown = true
        app.refreshPrefs()
        // Android refuse ce service à une app en arrière-plan : ouverte, elle le relance s'il manquait.
        if (!app.isTv) app.scope.launch { if (app.settings.current().watchesTv) TvControlsService.follow(app, true) }
    }

    override fun onStop() {
        val app = application as HomingApp
        app.appShown = false
        // L'icône attendait peut-être ce moment.
        app.scope.launch { IconWorker.onLeave(app) }
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        OnScreen(this).homing = false
    }

    /** Retient la route demandée et consomme l'adresse, pour que la navigation ne la traite pas aussi. */
    private fun open(intent: Intent?) {
        val route = requestedRoute(intent?.data) ?: return
        intent?.data = null
        opened = Opened(route, intent?.getBooleanExtra(EXTRA_FROM_LAUNCHER, false) == true, opened.count + 1)
    }

    private data class Opened(val route: String?, val fromLauncher: Boolean, val count: Int)

    companion object {
        /** Vrai quand la demande vient du launcher de Homing : son « Accueil » est alors le launcher. */
        const val EXTRA_FROM_LAUNCHER = "from_launcher"
    }
}

/** Route correspondant à une adresse `homing://open/…`, ou null si ce n'en est pas une. */
internal fun requestedRoute(data: android.net.Uri?): String? {
    if (data == null || data.scheme != "homing" || data.host != "open") return null
    val path = data.pathSegments.filter { it.isNotBlank() }
    return when (path.firstOrNull()) {
        "details", "library" -> path.getOrNull(1)?.let { "${path[0]}/$it" }
        "player" -> if (path.size >= 3) Routes.player(path[1], path[2] == "true") else null
        Routes.DISCOVER -> if (path.size >= 3) "discover/${path[1]}/${path[2]}" else Routes.DISCOVER
        Routes.HOME, Routes.HOME_CONFIG, HOME_CONFIG_LAUNCHER, Routes.SEARCH, Routes.SEASON, Routes.UPCOMING, Routes.TRACKING, Routes.WATCHLIST,
        Routes.DOWNLOADS, Routes.SETTINGS -> path[0]
        else -> null
    }
}
