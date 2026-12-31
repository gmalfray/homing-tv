package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.DefaultAlpha
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.savedstate.read
import io.github.gmalfray.homing.HomingApp
import kotlinx.coroutines.CoroutineScope

/*
 * Ce que les écrans communs demandent à l'ordinateur. L'app Android a son propre Platform.kt, avec les mêmes noms.
 */

/** Vrai pour la version ordinateur : souris et clavier, ni diffusion vers une télé ni micro. */
internal const val ON_COMPUTER = true

/** Image chargée par l'app, avec Coil 3. */
@Composable
internal fun AsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = DefaultAlpha,
    onSuccess: (() -> Unit)? = null,
    onError: (() -> Unit)? = null,
) = coil3.compose.AsyncImage(
    model = model,
    contentDescription = contentDescription,
    modifier = modifier,
    onSuccess = onSuccess?.let { done -> { done() } },
    onError = onError?.let { failed -> { failed() } },
    alignment = alignment,
    contentScale = contentScale,
    alpha = alpha,
)

/** Seulement pour les appareils d'entrée de gamme : jamais demandée ici. */
@Composable
internal fun rememberSmallImage(url: String): Any = url

/** Le fondu des vignettes ne sert qu'aux rangées de la télé. */
@Composable
internal fun rememberFadingImage(url: String?, @Suppress("UNUSED_PARAMETER") fade: Boolean): Any? = url

/** Touches de la télécommande : aucune ici. */
internal val remoteKeysAllowed = false

/** Compilation d'essai, ou Homing lancé sans son paquet : rien à remplacer. */
internal val HomingApp.testBuild: Boolean get() = updateInstaller.testBuild

/** Ce qui va se passer, pour que la fermeture de Homing ne surprenne pas. */
internal fun installHint(app: HomingApp): String = app.updateInstaller.hint + " Tes réglages sont conservés."

/** Message bref en bas de la fenêtre. */
internal fun HomingApp.say(message: String) {
    notices.tryEmit(message)
}

/** Ce que ferme la touche Échap, du plus ancien au plus récent. */
internal class BackStack {
    private val actions = mutableStateListOf<() -> Unit>()
    fun add(action: () -> Unit) { actions += action }
    fun remove(action: () -> Unit) { actions -= action }
    /** Faux si personne n'attend le retour. */
    fun back(): Boolean = actions.lastOrNull()?.let { it(); true } ?: false
}

internal val LocalBackStack = staticCompositionLocalOf { BackStack() }

/** Touche Échap, tant que l'appelant est affiché et [enabled]. */
@Composable
internal fun OnBack(enabled: Boolean, action: () -> Unit) {
    val stack = LocalBackStack.current
    val current by rememberUpdatedState(action)
    DisposableEffect(stack, enabled) {
        val entry = { current() }
        if (enabled) stack.add(entry)
        onDispose { stack.remove(entry) }
    }
}

@Composable
internal fun OnBack(action: () -> Unit) = OnBack(true, action)

/** Taille de la fenêtre, tenue à jour par [LocalWindowSize]. */
internal val LocalWindowSize = compositionLocalOf { DpSize(1280.dp, 800.dp) }

@Composable
internal fun screenSize(): DpSize = LocalWindowSize.current

/** Java ne dit pas si une touche est répétée. Ne sert qu'aux écrans de la télé. */
internal val KeyEvent.held: Boolean get() = false

/** Ctrl + F (ou Cmd + F) ouvre la recherche. */
internal val KeyEvent.asksSearch: Boolean get() = key == Key.F && (isCtrlPressed || isMetaPressed)

/** Police variable de l'app, à la graisse [weight]. */
@OptIn(ExperimentalTextApi::class)
internal fun homingFont(name: String, weight: Int) = Font(
    "font/$name.ttf",
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

@Composable
internal fun ShrinkForKeyboard(active: Boolean) = Unit

/** La fenêtre n'a pas de barres du système : le contenu y est déjà centré. */
@Composable
internal fun Modifier.centerInWindow(): Modifier = this

/** Paramètre [name] de l'adresse de l'écran. */
internal fun NavBackStackEntry.argument(name: String): String? = arguments?.read { getStringOrNull(name) }

/** Comme LaunchedEffect, mais seulement tant que l'écran est visible : fenêtre réduite, le bloc s'arrête. */
@Composable
fun WhileVisibleEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, *keys) { owner.repeatOnLifecycle(Lifecycle.State.STARTED, block) }
}

/** Ne sert qu'au menu caché de la télé. */
@Composable
internal fun typingCheck(): () -> Boolean = { false }
