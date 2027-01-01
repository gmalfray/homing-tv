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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.launch

/**
 * Lecteur de bande-annonce plein écran. On embarque le lecteur YouTube officiel dans une WebView
 * servie depuis une vraie origine https (WebViewAssetLoader) : le player gère lui-même la lecture,
 * et la vidéo ne quitte jamais Homing. [onBlurry] rend la vidéo à jouer à la place d'une floue, ou null.
 */
@Composable
fun TrailerPlayerScreen(videoKey: String, onBack: () -> Unit, onBlurry: suspend (String) -> String? = { null }) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TrailerWebView(videoKey, onBlurry, onGone = onBack)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TrailerWebView(videoKey: String, onBlurry: suspend (String) -> String?, onGone: () -> Unit) {
    val currentOnGone by rememberUpdatedState(onGone)
    val currentOnBlurry by rememberUpdatedState(onBlurry)
    val scope = rememberCoroutineScope()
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
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        val blurry = title?.takeIf { it.startsWith("blurry:") }?.removePrefix("blurry:") ?: return
                        scope.launch {
                            val better = runCatching { currentOnBlurry(blurry) }.reported("Bande-annonce floue").getOrNull()
                            webRef?.evaluateJavascript(if (better == null) "keepTrailer();" else "playInstead('$better');", null)
                        }
                    }
                }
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

