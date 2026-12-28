package io.github.gmalfray.homing.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.core.animateFloatAsState
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.TheaterComedy
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.gmalfray.homing.data.plex.PlexDirectory
import kotlinx.coroutines.delay

private val DirectionKeys = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/** Enveloppe de navigation partagée : (route courante, prise de focus auto, contenu). */
typealias NavScaffoldFn = @Composable (String, Boolean, @Composable () -> Unit) -> Unit

/** Écart maximal entre deux appuis pour qu'ils comptent comme un double appui. */
internal const val DOUBLE_PRESS_MS = 340L

/**
 * Écran de premier niveau sur télé : le contenu occupe toute la largeur, et le menu caché ([HiddenMenu])
 * s'ouvre par-dessus d'un double appui sur Gauche. L'icône en haut à gauche rappelle qu'il existe ; elle ne
 * prend pas le focus, pour que Gauche depuis le contenu n'aille pas s'y perdre.
 */
@Composable
fun TvScaffold(
    current: String,
    libraries: List<PlexDirectory>,
    onNavigate: (String) -> Unit,
    autoFocusContent: Boolean = true,
    content: @Composable () -> Unit,
) {
    val contentFocus = remember { FocusRequester() }
    val returnFocus = rememberReturnFocus()
    // Vrai dès que l'utilisateur se déplace : un contenu qui arrive ensuite ne lui prend plus le focus.
    val userMoved = remember(current) { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var lastLeftAt by remember { mutableLongStateOf(0L) }
    // Élément visé avant le premier des deux appuis : on y revient à la fermeture du menu.
    var beforeLeft by remember { mutableStateOf<FocusRequester?>(null) }
    // Un écran vide (aucune série suivie, chargement) n'a rien à viser, et sans focus les touches ne parviennent
    // à personne : l'enveloppe le prend alors, pour que le menu s'ouvre quand même.
    val self = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(hasFocus) {
        // Au premier plan seulement : un écran qu'on quitte reprendrait sinon le focus au suivant.
        if (!hasFocus) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(100)
            if (!hasFocus) runCatching { self.requestFocus() }
        }
    }
    // Vrai quand un élément du contenu a le focus. L'enveloppe n'est alors plus sélectionnable : sinon la touche
    // Retour remonterait d'abord jusqu'à elle, et il en faudrait deux pour quitter l'écran.
    var contentFocused by remember { mutableStateOf(false) }
    val view = LocalView.current
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (event.key in DirectionKeys) userMoved.value = true
            // Gauche maintenue fait seulement défiler.
            // L'enveloppe a gardé le focus (écran ouvert alors qu'Android se croyait en mode tactile) : la première
            // flèche entre dans le contenu.
            if (!contentFocused && event.key in DirectionKeys && event.key != Key.DirectionLeft &&
                runCatching { contentFocus.requestFocus() }.getOrDefault(false)
            ) return@onPreviewKeyEvent true
            if (event.key != Key.DirectionLeft || event.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent false
            // Saisie en cours : Gauche déplace le curseur.
            if (view.onCheckIsTextEditor()) return@onPreviewKeyEvent false
            val now = SystemClock.uptimeMillis()
            if (now - lastLeftAt in 1..DOUBLE_PRESS_MS) {
                lastLeftAt = 0L
                beforeLeft?.let { runCatching { it.requestFocus() } }
                showMenu = true
                return@onPreviewKeyEvent true
            }
            lastLeftAt = now
            beforeLeft = returnFocus.focused
            false
        }.onFocusChanged { hasFocus = it.hasFocus }.focusRequester(self)
            .focusProperties { canFocus = !contentFocused }.focusable(),
    ) {
        Box(Modifier.fillMaxSize().onFocusChanged { contentFocused = it.hasFocus }.focusGroup().focusRequester(contentFocus)) {
            CompositionLocalProvider(LocalReturnFocus provides returnFocus) { content() }
        }
        Icon(
            Icons.Default.Menu,
            contentDescription = "Menu : double appui sur Gauche",
            tint = Palette.Muted,
            modifier = Modifier.padding(start = 12.dp, top = 30.dp).size(22.dp)
                .pointerInput(Unit) { detectTapGestures { showMenu = true } },
        )
        if (showMenu) {
            HiddenMenu(current, libraries, onNavigate = { showMenu = false; onNavigate(it) }, onClose = { showMenu = false })
        }
    }
    LaunchedEffect(current) {
        // Retour d'une fiche : le focus revient sur l'élément quitté.
        if (returnFocus.awaitRestored() || !autoFocusContent) return@LaunchedEffect
        // Sinon on entre dans le contenu. Tant que l'écran charge, il n'a rien où poser le focus : on réessaie
        // jusqu'à ce que son contenu arrive.
        withFrameNanos { }
        while (!userMoved.value && !runCatching { contentFocus.requestFocus() }.getOrDefault(false)) delay(50)
    }
}

/** Haut de l'écran d'un téléphone occupé par la barre d'état et la flèche de retour. */
@Composable
private fun phoneBarHeight() = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 68.dp

@Composable
internal fun phoneBarHeightPx(): Float = with(LocalDensity.current) { phoneBarHeight().toPx() }

/** Fond posé derrière la flèche de retour sur téléphone, dès que le contenu défilé passe dessous ([shown]). */
@Composable
internal fun PhoneBackBar(shown: Boolean) {
    val alpha by animateFloatAsState(if (shown) 1f else 0f, label = "bandeau de retour")
    Box(
        Modifier.fillMaxWidth().height(phoneBarHeight()).graphicsLayer { this.alpha = alpha }
            .background(Brush.verticalGradient(0.85f to Palette.Night, 1f to Color.Transparent)),
    )
}

/**
 * Fleche de retour posee en haut a gauche des ecrans empiles (fiche, acteur) qui n'ont pas le menu.
 * Focusable pour la telecommande : depuis le haut du contenu, Haut l'atteint ; sur telephone elle se
 * clique directement.
 */
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusBox(onClick = onClick, shape = CircleShape, focusedScale = 1.1f, modifier = modifier) { focused ->
        Box(
            Modifier
                .size(44.dp)
                .background(
                    if (focused) androidx.compose.ui.graphics.Color.White
                    else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Retour",
                tint = if (focused) androidx.compose.ui.graphics.Color.Black else Palette.Text,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Choisit une icône pour une bibliothèque. Les bibliothèques personnalisées de Plex ont souvent
 * toutes le type « movie », donc on se fie d'abord au nom pour les distinguer.
 */
internal fun iconForLibrary(type: String, title: String): ImageVector {
    val t = title.lowercase()
    return when {
        "doc" in t -> Icons.Default.MenuBook
        "formation" in t || "cours" in t -> Icons.Default.School
        "spectacle" in t || "humour" in t || "théât" in t || "theat" in t -> Icons.Default.TheaterComedy
        "concert" in t || "musi" in t -> Icons.Default.MusicNote
        "show" in t || "émission" in t || "emission" in t -> Icons.Default.LiveTv
        "enfant" in t || "jeunesse" in t || "kids" in t -> Icons.Default.ChildCare
        "anim" in t || "dessin" in t -> Icons.Default.Animation
        "série" in t || "serie" in t || type == "show" -> Icons.Default.Tv
        "film" in t || type == "movie" -> Icons.Default.Movie
        type == "artist" -> Icons.Default.MusicNote
        type == "photo" -> Icons.Default.Photo
        "livre" in t || "book" in t -> Icons.Default.LibraryBooks
        else -> Icons.Default.VideoLibrary
    }
}
