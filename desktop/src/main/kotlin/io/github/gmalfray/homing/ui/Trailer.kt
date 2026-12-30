package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalUriHandler
import io.github.gmalfray.homing.data.reported

/** Bande-annonce ouverte dans le navigateur, en attendant un lecteur dans l'app. */
@Composable
fun TrailerPlayerScreen(videoKey: String, onBack: () -> Unit) {
    val browser = LocalUriHandler.current
    LaunchedEffect(videoKey) {
        runCatching { browser.openUri("https://www.youtube.com/watch?v=$videoKey") }.reported("Bande-annonce · navigateur")
        onBack()
    }
}
