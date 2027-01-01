package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.data.reported
import java.awt.BorderLayout
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import javax.swing.JPanel
import kotlinx.coroutines.launch

/** Bande-annonce dans Homing, ou dans le navigateur si Chromium n'est pas livré avec ce paquet. */
@Composable
fun TrailerPlayerScreen(videoKey: String, onBack: () -> Unit, onBlurry: suspend (String) -> String? = { null }) {
    val frame = LocalFullscreen.current
    val onKey = { key: Int -> if (key == KeyEvent.VK_F11 || frame.full) frame.toggle() else onBack() }
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var opened by remember(videoKey) { mutableStateOf<TrailerBrowser.Page?>(null) }
    LaunchedEffect(videoKey) {
        if (TrailerBrowser.available) TrailerBrowser.prepare()
        if (TrailerBrowser.available) opened = TrailerBrowser.open(videoKey, frame.windowsHandle, onKey) { page, blurry ->
            scope.launch { page.replace(runCatching { onBlurry(blurry) }.reported("Bande-annonce floue").getOrNull()) }
        }
        if (opened == null) {
            runCatching { browser.openUri("https://www.youtube.com/watch?v=$videoKey") }.reported("Bande-annonce · navigateur")
            onBack()
        }
    }
    OnBack(onBack)
    DisposableEffect(frame) { onDispose { frame.exit() } }
    val page = opened
    if (page != null) DisposableEffect(page) {
        // Selon le dernier clic, le clavier est à l'app, à la page ou à la zone qui la contient : sans cela, Échap ne sortirait
        // pas toujours du plein écran.
        val keys = KeyEventDispatcher { event ->
            val ours = event.keyCode == KeyEvent.VK_ESCAPE || event.keyCode == KeyEvent.VK_F11 || event.keyCode == KeyEvent.VK_SPACE
            if (ours && event.id == KeyEvent.KEY_PRESSED) {
                if (event.keyCode == KeyEvent.VK_SPACE) page.playOrPause() else onKey(event.keyCode)
            }
            ours
        }
        val keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        keyboard.addKeyEventDispatcher(keys)
        onDispose {
            keyboard.removeKeyEventDispatcher(keys)
            page.close()
        }
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // Au-dessus de la vidéo et pas par-dessus : Chromium dessine dans sa propre fenêtre, toujours au premier plan.
        if (!frame.full) Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Palette.Text) }
            Text("Bande-annonce", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            IconButton({ frame.toggle() }) { Icon(Icons.Default.Fullscreen, "Plein écran", tint = Palette.Text) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // Ce rond laisse la place à celui de la page, qui reste jusqu'à la vidéo.
            if (page == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Text)
            else SwingPanel(
                background = Color.Black,
                modifier = Modifier.fillMaxSize(),
                factory = { JPanel(BorderLayout()).apply { background = java.awt.Color.BLACK; add(page.component, BorderLayout.CENTER) } },
            )
        }
    }
}
