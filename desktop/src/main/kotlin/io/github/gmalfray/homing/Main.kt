package io.github.gmalfray.homing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.gmalfray.homing.ui.BackStack
import io.github.gmalfray.homing.ui.BrandIntro
import io.github.gmalfray.homing.ui.HomingTheme
import io.github.gmalfray.homing.ui.LocalApp
import io.github.gmalfray.homing.ui.LocalBackStack
import io.github.gmalfray.homing.ui.LocalFullscreen
import io.github.gmalfray.homing.ui.LocalWindowSize
import io.github.gmalfray.homing.ui.Palette
import io.github.gmalfray.homing.ui.TrailerBrowser
import io.github.gmalfray.homing.ui.TrailerPlayerScreen
import io.github.gmalfray.homing.ui.WindowFrame
import io.github.gmalfray.homing.ui.WithFestiveDay
import io.github.gmalfray.homing.ui.bringToFront
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import okhttp3.Dispatcher
import okio.Path.Companion.toOkioPath

fun main() {
    // Deux Homing écriraient dans les mêmes réglages : le second laisse la place au premier.
    if (singleInstance == null) return
    // Ouvert depuis ce fil, le système graphique donne à la fenêtre le nom de MainKt, attendu par le menu de Linux.
    Toolkit.getDefaultToolkit()
    val app = HomingApp(Folders.files, Folders.cache)
    app.start()
    thread(isDaemon = true) { addToLinuxMenu() }
    SingletonImageLoader.setSafe { imageLoader(it, app) }
    application(exitProcessOnExit = false) {
        app.quit = ::exitApplication
        val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = startSize())
        val frame = remember { WindowFrame(state) }
        val back = remember { BackStack() }
        val icon = remember {
            BitmapPainter(HomingApp::class.java.getResourceAsStream("/homing.png")!!.use { it.readAllBytes() }.decodeToImageBitmap())
        }
        Window(
            icon = icon,
            onCloseRequest = ::exitApplication,
            state = state,
            title = "Homing",
            onPreviewKeyEvent = { event ->
                if (event.type != KeyEventType.KeyDown) false
                // Sur Mac, le système garde F11 pour lui : le raccourci habituel y est ctrl cmd F.
                else if (event.key == Key.F && event.isCtrlPressed && event.isMetaPressed) { frame.toggle(); true }
                else when (event.key) {
                    Key.F11 -> { frame.toggle(); true }
                    // Échap : d'abord le plein écran, puis ce qui est ouvert, puis l'écran d'avant.
                    Key.Escape -> if (frame.full) { frame.toggle(); true } else back.back()
                    else -> false
                }
            },
        ) {
            remember { window.minimumSize = Dimension(420, 480); frame.attach(window) }
            // Posé par installer.cmd.
            if (System.getenv("HOMING_ROUVERT") != null) LaunchedEffect(Unit) {
                // Une fois la fenêtre affichée : mise devant plus tôt, Java ne la saurait pas active et l'accueil attendrait.
                while (!window.isShowing) delay(50)
                delay(500)
                if (!window.isActive) bringToFront(window)
            }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalBackStack provides back,
                LocalFullscreen provides frame,
                LocalWindowSize provides state.size,
            ) {
                HomingTheme {
                    WithFestiveDay {
                        Box(Modifier.fillMaxSize().background(Palette.Night)) {
                            // Essai des paquets sur GitHub : seulement cette bande-annonce, sans compte ni réglages.
                            val trailerOnly = remember { System.getenv("HOMING_BANDE_ANNONCE") }
                            if (trailerOnly != null) TrailerPlayerScreen(trailerOnly, onBack = ::exitApplication)
                            else AppNav(startRoute = null, fromLauncher = false, onLeave = ::exitApplication)
                            BrandIntro(app.firstContentReady, afterSplash = false)
                            Notices(app, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
    }
    TrailerBrowser.stop()
    exitProcess(0)
}

/** Taille de départ, réduite sur un petit écran : la barre de titre doit rester visible. */
private fun startSize(): DpSize {
    val room = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    return DpSize(minOf(1280, room.width).dp, minOf(800, room.height).dp)
}

/** Message bref, effacé tout seul. */
@Composable
private fun Notices(app: HomingApp, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(app) {
        app.notices.collectLatest {
            text = it
            shown = true
            delay(4_000)
            shown = false
        }
    }
    AnimatedVisibility(shown, modifier.padding(bottom = 96.dp, start = 24.dp, end = 24.dp)) {
        Text(
            text,
            Modifier.background(Palette.Raised, RoundedCornerShape(14.dp)).padding(horizontal = 20.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = Palette.Text,
        )
    }
}

/** Mêmes règles que l'app Android : le client de l'app, sa propre file, un cache disque à taille fixe. */
private fun imageLoader(context: PlatformContext, app: HomingApp) = ImageLoader.Builder(context)
    .components {
        add(OkHttpNetworkFetcherFactory(callFactory = { app.core.http.newBuilder().cache(null).dispatcher(Dispatcher().apply { maxRequestsPerHost = 6 }).build() }))
    }
    .memoryCache { MemoryCache.Builder().maxSizeBytes(IMAGE_MEMORY_BYTES).build() }
    .diskCache { DiskCache.Builder().directory(File(Folders.cache, "images").toOkioPath()).maxSizeBytes(IMAGE_DISK_BYTES).build() }
    .crossfade(false)
    .build()

private const val IMAGE_MEMORY_BYTES = 128L * 1024 * 1024
private const val IMAGE_DISK_BYTES = 300L * 1024 * 1024

/** Verrou tenu jusqu'à la fermeture ; null si Homing est déjà ouvert. */
private val singleInstance: FileLock? = runCatching { RandomAccessFile(File(Folders.files, "verrou"), "rw").channel.tryLock() }.getOrNull()
