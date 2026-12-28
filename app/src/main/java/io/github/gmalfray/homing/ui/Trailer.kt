package io.github.gmalfray.homing.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import io.github.gmalfray.homing.data.tmdb.MediaKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ouvre la bande-annonce en interne (lecteur plein écran de Homing), défini dans MainActivity. */
val LocalTrailerPlayer = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * Lecteur de bande-annonce plein écran. On embarque le lecteur YouTube officiel dans une WebView
 * servie depuis une vraie origine https (WebViewAssetLoader) : le player gère lui-même la lecture,
 * et la vidéo ne quitte jamais Homing.
 */
@Composable
fun TrailerPlayerScreen(videoKey: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TrailerWebView(videoKey, onGone = onBack)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TrailerWebView(videoKey: String, onGone: () -> Unit) {
    val currentOnGone by rememberUpdatedState(onGone)
    var webRef by remember { mutableStateOf<WebView?>(null) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                .build()
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = object : WebViewClientCompat() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

                    // Android a tué la page, faute de mémoire par exemple. Sans réponse, il fermerait aussi Homing.
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        webRef = null
                        currentOnGone()
                        view.post { view.destroy() }
                        return true
                    }
                }
                webChromeClient = android.webkit.WebChromeClient()
                isFocusable = true
                isFocusableInTouchMode = true
                loadUrl("https://appassets.androidplatform.net/assets/trailer.html?v=$videoKey")
                webRef = this
            }
        },
    )

    DisposableEffect(Unit) {
        onDispose {
            webRef?.apply {
                loadUrl("about:blank")
                destroy()
            }
        }
    }
    PauseWebViewWhenHidden(webRef)
}

private enum class TrailerState { Idle, Resolving, None, Failed }

/**
 * Bouton « Bande-annonce » autonome : il cherche une bande-annonce en français sur TMDb
 * et la joue dans le lecteur intégré de Homing. Son libellé dit ce qui se passe, et si ce n'est qu'un teaser :
 * la recherche part donc dès l'affichage de la fiche (réponse gardée en mémoire, l'appui ne la refait pas).
 * Sans rien à lire, il reste là, grisé : le retirer ferait perdre la sélection, souvent posée dessus à l'ouverture.
 */
@Composable
fun TrailerButton(kind: MediaKind, title: String, year: Int?, tmdbId: Int?, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val playTrailer = LocalTrailerPlayer.current
    val scope = rememberCoroutineScope()
    var state by remember(title, tmdbId) { mutableStateOf(TrailerState.Idle) }

    var teaser by remember(title, tmdbId) { mutableStateOf(false) }
    LaunchedEffect(kind, title, year, tmdbId) {
        val found = runCatching { app.tmdb.trailer(kind, title, year, tmdbId) }
        // Un appui pendant la recherche mène la suite lui-même.
        if (found.isSuccess && state == TrailerState.Idle) {
            val trailer = found.getOrNull()
            if (trailer == null) state = TrailerState.None else teaser = trailer.teaser
        }
    }

    // Une panne ne dit pas qu'il n'y a rien : le bouton redevient utilisable au bout de quelques secondes.
    LaunchedEffect(state) {
        if (state == TrailerState.Failed) {
            delay(4000)
            state = TrailerState.Idle
        }
    }

    val label = when (state) {
        TrailerState.Resolving -> "Recherche…"
        TrailerState.None -> "Pas de bande-annonce"
        TrailerState.Failed -> "Recherche impossible"
        TrailerState.Idle -> if (teaser) "Teaser" else "Bande-annonce"
    }
    CircleActionButton(Icons.Default.Movie, label, {
        if (state == TrailerState.Resolving || state == TrailerState.None) return@CircleActionButton
        state = TrailerState.Resolving
        scope.launch {
            val found = runCatching { app.tmdb.trailer(kind, title, year, tmdbId) }
            val trailer = found.getOrNull()
            if (trailer == null) {
                state = if (found.isSuccess) TrailerState.None else TrailerState.Failed
            } else {
                teaser = trailer.teaser
                playTrailer(trailer.key)
                state = TrailerState.Idle
            }
        }
    }, modifier, dimmed = state == TrailerState.None)
}
