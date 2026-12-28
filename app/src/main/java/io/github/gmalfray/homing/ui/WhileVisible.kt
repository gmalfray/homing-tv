package io.github.gmalfray.homing.ui

import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope

/**
 * Comme LaunchedEffect, mais le bloc ne tourne que pendant que l'écran est visible : il est annulé quand
 * l'activité passe en arrière-plan (autre app ouverte, box en veille) et relancé à son retour. Pour les
 * rafraîchissements en boucle (Deluge, horloges), qui sinon continuent à interroger le réseau sans
 * personne devant l'écran. Les variables déclarées avant l'appel survivent à ces redémarrages.
 */
@Composable
fun WhileVisibleEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, *keys) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED, block)
    }
}

/**
 * Met en pause une WebView (bande-annonce YouTube) quand l'activité quitte le premier plan, et la relance
 * à son retour. Sans cela, le son d'une bande-annonce continue par-dessus l'app ouverte depuis le launcher.
 * WebView.onResume réveille la page sans relancer la vidéo : c'est à [onShown] de le demander au lecteur.
 */
@Composable
fun PauseWebViewWhenHidden(webView: WebView?, onShown: (WebView) -> Unit = {}) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, webView) {
        val view = webView ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_RESUME -> { view.onResume(); onShown(view) }
                else -> {}
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
