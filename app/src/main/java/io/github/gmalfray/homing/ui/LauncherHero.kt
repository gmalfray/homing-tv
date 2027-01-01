package io.github.gmalfray.homing.ui

import android.graphics.Bitmap
import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.gmalfray.homing.ageLabel
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.freebox.FbxLiveItem
import io.github.gmalfray.homing.data.media.musicPlaying
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.longDate
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.formatDuration
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// --- Héros fixe (façon Dispatch) ---

/** Hauteur du bandeau. En version resserrée, il cède la place du carton d'activation et perd le résumé. */
private val HERO_HEIGHT = 230.dp

/** Part de l'écran laissée au texte : au-delà, il passerait sur la partie claire de l'image (voir [LauncherBackdrop]). */
private const val HERO_TEXT_WIDTH = 0.48f

/**
 * Largeur de l'image du bandeau, en 16/9 dans le coin haut droit : elle s'éteint sous le résumé à gauche et vers les
 * vignettes en bas. En 1080p, 1504 x 846 pixels tout rond : la page du lecteur se réduit sans pixel à cheval.
 */
private const val HERO_IMAGE_WIDTH = 0.7834f

/**
 * Part de la hauteur de l'image poussée au-dessus de l'écran : YouTube y écrit le titre de la vidéo et le nom de la
 * chaîne pendant les premières secondes, et rien ne permet de les enlever.
 */
private const val HERO_IMAGE_LIFT = 0.095f

/** Ce que montre le bandeau : la carte et son logo-titre, changés ensemble. */
internal data class HeroShown(val card: HeroCard, val logoUrl: String?)

/** En-tête fixe : grand fond (posé par LauncherBackdrop) + logo-titre + méta + résumé de l'élément mis en
 *  avant. Passif, non focusable : il suit le focus des rangées via [shown], d'un titre à l'autre en fondu. */
@Composable
internal fun HeroPanel(shown: HeroShown?, compact: Boolean = false) {
    // Hauteur fixe : le bandeau réserve sa place dès le premier rendu, le contenu ne saute pas au chargement.
    val fadeMs = if (LocalApp.current.lowEnd) 0 else 220
    // Fondu d'un titre à l'autre seulement : le logo qui arrive après coup garde le même bandeau.
    updateTransition(shown, label = "hero").Crossfade(
        Modifier.fillMaxWidth().height(if (compact) HERO_HEIGHT - ENABLE_CARD_HEIGHT else HERO_HEIGHT),
        tween(fadeMs),
        contentKey = { it?.card?.run { "$dedupKey|$source|$rail" } },
    ) { current ->
        if (current != null) {
            val card = current.card
            Column(
                Modifier.fillMaxWidth(HERO_TEXT_WIDTH).fillMaxHeight().padding(start = 48.dp, top = if (compact) 4.dp else 20.dp, bottom = if (compact) 8.dp else 16.dp),
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (card.logoRes != null) {
                    Image(
                        painter = painterResource(card.logoRes),
                        contentDescription = card.source,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        modifier = Modifier.height(28.dp),
                    )
                } else {
                    SourceBadge(card.source)
                }
                Spacer(Modifier.height(10.dp))
                // Hauteur du logo réservée d'avance : ce qui est au-dessus ne bouge pas quand il arrive.
                LogoOrText(card.title, current.logoUrl, pending = false, Modifier.height(74.dp).fillMaxWidth(), Modifier.heightIn(min = 74.dp), logoAlignment = Alignment.CenterStart) {
                    Text(card.title, style = MaterialTheme.typography.displaySmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                }
                if (card.meta.isNotBlank()) {
                    Text(card.meta, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!compact && !card.overview.isNullOrBlank()) {
                    Text(card.overview, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

/** Petit bandeau de source (NOUVEAUTÉ, REPRENDRE) pour les cartes sans logo de plateforme. */
@Composable
private fun SourceBadge(source: String) {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(source.uppercase(Locale.FRENCH), style = MaterialTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

/**
 * Bouton son de l'aperçu (bande-annonce), posé à droite du héros. Haut renvoie vers [upTarget] (barre du
 * haut), Bas appelle [onDown] (retour aux rangées).
 */
@Composable
internal fun HeroSoundButton(
    muted: Boolean,
    onToggle: () -> Unit,
    focusRequester: FocusRequester,
    upTarget: FocusRequester,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val muteKeys = Modifier.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) {
            false
        } else when (e.key) {
            Key.DirectionUp -> { runCatching { upTarget.requestFocus() }; true }
            Key.DirectionDown -> { onDown(); true }
            else -> false
        }
    }
    FocusBox(
        onClick = onToggle,
        shape = CircleShape,
        focusedScale = 1.1f,
        modifier = modifier.focusRequester(focusRequester).then(muteKeys),
    ) { focused ->
        Box(
            Modifier.size(44.dp).background(
                if (focused) TvPalette.Focus else Color.Black.copy(alpha = 0.5f),
                CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (muted) "Activer le son" else "Couper le son",
                tint = if (focused) Color.Black else Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Fond de l'accueil. L'image du titre occupe le coin haut droit, entière et claire, ses bords fondus dans le noir ;
 * le texte tient à sa gauche. Quand [preview] est posé, la bande-annonce ou le direct joue exactement à la même place,
 * sous les mêmes fondus : rien ne bouge au départ de la vidéo.
 * [held] met l'aperçu en attente derrière un panneau ouvert ; une bande-annonce reprend où elle en était.
 * [onFinished] est appelé quand elle est passée [plays] fois (jamais si [plays] vaut 0). Le direct, sans fin,
 * compte [LIVE_PLAY_MS] par passage. [onBlurry] reçoit une bande-annonce que le lecteur a vue floue, avant qu'elle
 * s'affiche, et rend celle à jouer à la place. [warm] garde un lecteur YouTube prêt entre deux bandes-annonces.
 */
@Composable
internal fun LauncherBackdrop(
    url: String?,
    preview: HeroPreview? = null,
    muted: Boolean = true,
    held: Boolean = false,
    plays: Int = AppSettings.DEFAULT_PREVIEW_PLAYS,
    warm: Boolean = false,
    onLongAway: () -> Unit = {},
    onBlurry: suspend (String) -> String? = { null },
    onFinished: () -> Unit = {},
) {
    val night = TvPalette.Background
    Box(Modifier.fillMaxSize().background(night), contentAlignment = Alignment.TopEnd) {
        Box(Modifier.fillMaxWidth(HERO_IMAGE_WIDTH).aspectRatio(16f / 9f).lifted(HERO_IMAGE_LIFT)) {
            // Le direct se voit à travers la fenêtre, derrière tout le reste : l'image le couvre jusqu'à ce qu'il arrive.
            // Quand on le quitte, il reste, muet, le temps que l'image revienne en fondu.
            val live = (preview as? HeroPreview.Live)?.takeUnless { held }
            var playing by remember { mutableStateOf<HeroPreview.Live?>(null) }
            var liveVisible by remember { mutableStateOf(false) }
            val cover = remember { Animatable(1f) }
            LaunchedEffect(live, liveVisible) {
                when {
                    live != playing -> {
                        if (cover.value < 1f) cover.animateTo(1f, tween(LIVE_LEAVE_MS))
                        liveVisible = false
                        playing = live
                    }
                    liveVisible -> cover.animateTo(0f, tween(LIVE_ENTER_MS))
                    else -> cover.snapTo(1f)
                }
            }
            playing?.let { current ->
                val leaving = current != live
                key(current) {
                    LiveVideo(
                        current.url,
                        muted = muted || leaving,
                        maxMs = if (plays > 0) plays * LIVE_PLAY_MS else null,
                        onVisible = { liveVisible = it },
                        onFinished = { if (!leaving) onFinished() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover.value }.background(night)) { BackdropImage(url) }
            // Prête pendant qu'un panneau est ouvert, elle attend sa fermeture pour se charger.
            var wanted by remember(preview) { mutableStateOf(!held) }
            LaunchedEffect(preview, held) { if (!held) wanted = true }
            HeroTrailerPlayer((preview as? HeroPreview.Trailer)?.key?.takeIf { wanted }, warm, muted, held, plays, onLongAway, onBlurry, onFinished)
            Box(Modifier.fillMaxHeight().fillMaxWidth(HERO_SIDE_PART).veil(HERO_SIDE_FADE))
            Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().fillMaxWidth(HERO_RIGHT_PART).veil(HERO_RIGHT_FADE))
            // En haut, la météo, les boutons et l'heure se lisent aussi sur une image claire.
            Box(Modifier.fillMaxWidth().fillMaxHeight(HERO_TOP_PART).veil(HERO_TOP_FADE))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(HERO_BOTTOM_PART).veil(HERO_BOTTOM_FADE))
            // La dernière ligne du dégradé laissait passer un filet clair.
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(night))
        }
    }
}

/**
 * Voile noir dont l'opacité suit [opacity], du haut vers le bas ou de gauche à droite (0 à 1). C'est une image d'un pixel
 * d'épaisseur, étirée au dessin : un dégradé calculé laissait un trait là où il finit, et faisait planter l'émulateur du
 * PC quand il dessine sans carte graphique.
 */
private fun fade(vertical: Boolean, opacity: (Float) -> Float): ImageBitmap {
    val colors = IntArray(FADE_LENGTH) { i ->
        TvPalette.Background.copy(alpha = opacity((i + 0.5f) / FADE_LENGTH)).toArgb()
    }
    val (width, height) = if (vertical) 1 to FADE_LENGTH else FADE_LENGTH to 1
    return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val FADE_LENGTH = 256

/** Passe de 0 à 1 entre [from] et [to], en pente douce aux deux bouts pour ne laisser voir aucune ligne. */
private fun smooth(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

private fun Modifier.veil(fade: ImageBitmap): Modifier = drawBehind {
    drawImage(fade, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
}

// Chaque voile ne couvre que sa bande, pour ne pas repeindre le milieu de l'image pour rien.
private const val HERO_SIDE_PART = 0.5f
private const val HERO_RIGHT_PART = 0.16f
private const val HERO_TOP_PART = 0.41f
private const val HERO_BOTTOM_PART = 0.46f

// La gauche de l'image passe sous le texte : elle y reste noire, et le milieu de l'image est clair.
private val HERO_SIDE_FADE by lazy { fade(vertical = false) { 1f - smooth(0.4f, 0.98f, it) } }

// Noir juste avant le bord droit : certaines vidéos y ont leur propre bande noire, d'une vingtaine de pixels.
private val HERO_RIGHT_FADE by lazy { fade(vertical = false) { smooth(0.02f, 0.86f, it) } }

// Noir jusqu'après la bande du haut des films en 2,39:1, pour la même raison qu'en bas. Sombre derrière l'heure.
private val HERO_TOP_FADE by lazy {
    fade(vertical = true) { 1f - 0.2f * smooth(0.32f, 0.5f, it) - 0.8f * smooth(0.55f, 0.98f, it) }
}

// Fini avant la bande noire des films en 2,39:1, qui commence à 0,87 de l'image : elle s'y arrête net.
private val HERO_BOTTOM_FADE by lazy { fade(vertical = true) { smooth(0.02f, 0.7f, it) } }

/** Remonte l'élément de [part] de sa hauteur, sans changer sa taille. */
private fun Modifier.lifted(part: Float) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(0, -(placeable.height * part).roundToInt()) }
}

/** Durée du direct qui compte pour un passage : à peu près celle d'une bande-annonce. */
private const val LIVE_PLAY_MS = 2 * 60_000L

/** Fondus à l'arrivée du direct et à son départ. */
private const val LIVE_ENTER_MS = 400
private const val LIVE_LEAVE_MS = 250

/**
 * Lecteur de bande-annonce du fond du launcher, gardé d'un titre à l'autre : démarrer celui de YouTube prend plusieurs
 * secondes sur une box. [warm] le prépare avant la première bande-annonce. Il occupe environ 150 Mo : inoccupé, il
 * est libéré dès que l'accueil n'est plus à l'écran. Une bande-annonce en cours garde le sien [LONG_AWAY_MS], puis le
 * rend aussi ([onLongAway]) : gardé pendant un film, il finissait dans la mémoire d'échange et pesait au réveil de la box.
 */
@Composable
private fun HeroTrailerPlayer(
    videoKey: String?, warm: Boolean, muted: Boolean, held: Boolean, plays: Int,
    onLongAway: () -> Unit, onBlurry: suspend (String) -> String?, onFinished: () -> Unit,
) {
    // Page bloquée ou tuée par Android : on n'en refait une qu'à la bande-annonce suivante.
    var broken by remember { mutableStateOf(false) }
    LaunchedEffect(videoKey) { if (videoKey != null) broken = false }
    var generation by remember { mutableIntStateOf(0) }
    val page = remember { arrayOf<WebView?>(null) }
    val currentKey by rememberUpdatedState(videoKey)
    // Accueil quitté : une page inoccupée est libérée aussitôt, et refaite au retour seulement.
    var away by remember { mutableStateOf(false) }
    val currentOnLongAway by rememberUpdatedState(onLongAway)
    val scope = rememberCoroutineScope()
    val leaving = remember { arrayOf<Job?>(null) }
    fun drop() {
        away = true
        page[0]?.release()
        page[0] = null
    }
    LifecycleStartEffect(Unit) {
        leaving[0]?.cancel()
        if (away) { away = false; generation++ }
        onStopOrDispose {
            if (currentKey == null) drop()
            leaving[0] = scope.launch {
                delay(LONG_AWAY_MS)
                drop()
                currentOnLongAway()
            }
        }
    }
    if (away) return
    if (broken || (videoKey == null && !warm)) return
    key(generation) {
        HeroTrailerWebView(videoKey, muted, held, plays, page, onBlurry, onFinished, onBroken = {
            broken = true
            if (currentKey != null) onFinished()
        })
    }
}

/** Absence au bout de laquelle la bande-annonce en cours est abandonnée. */
private const val LONG_AWAY_MS = 60_000L

private fun WebView.release() {
    loadUrl("about:blank")
    destroy()
}

/**
 * Page du lecteur YouTube officiel, servie depuis une origine https locale (voir hero_trailer.html). Sans [videoKey],
 * elle attend, muette et invisible. [muted] se bascule sans recharger la vidéo.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HeroTrailerWebView(
    videoKey: String?,
    muted: Boolean,
    held: Boolean,
    plays: Int,
    page: Array<WebView?>,
    onBlurry: suspend (String) -> String?,
    onFinished: () -> Unit,
    onBroken: () -> Unit,
) {
    var webRef by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    // Numéro de la lecture en cours : la réponse tardive d'une bande-annonce déjà quittée ne compte pas.
    val playNumber = remember { intArrayOf(0) }
    val currentOnFinished by rememberUpdatedState(onFinished)
    val currentOnBroken by rememberUpdatedState(onBroken)
    val currentOnBlurry by rememberUpdatedState(onBlurry)
    val currentMuted by rememberUpdatedState(muted)
    val currentHeld by rememberUpdatedState(held)
    val scope = rememberCoroutineScope()
    // Vidéo réellement lue : [videoKey], ou celle qui la remplace.
    val playingKey = remember { arrayOf<String?>(null) }
    fun play(view: WebView, key: String) {
        playingKey[0] = key
        // Un panneau ouvert pendant la vérification : la remplaçante attend elle aussi sa fermeture.
        val wait = if (currentHeld) "pauseTrailer();" else ""
        view.evaluateJavascript("playTrailer('$key', $currentMuted, $plays, ${++playNumber[0]});$wait", null)
    }
    fun replaceBlurry(view: WebView) {
        val blurry = playingKey[0] ?: return
        val number = playNumber[0]
        scope.launch {
            val better = runCatching { currentOnBlurry(blurry) }.reported("Launcher · bande-annonce floue").getOrNull()
            if (number != playNumber[0] || page[0] !== view) return@launch
            if (better == null) view.evaluateJavascript("keepTrailer();", null) else play(view, better)
        }
    }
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
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isFocusable = false
                isFocusableInTouchMode = false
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
                        page[0] = null
                        currentOnBroken()
                        view.post { view.destroy() }
                        return true
                    }
                }
                webChromeClient = object : android.webkit.WebChromeClient() {
                    // La page répond par son titre.
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        when (title) {
                            "page-ready" -> ready = true
                            "finished:${playNumber[0]}" -> currentOnFinished()
                            "stuck:${playNumber[0]}" -> currentOnBroken()
                            "blurry:${playNumber[0]}" -> replaceBlurry(view)
                        }
                    }
                }
                loadUrl("https://appassets.androidplatform.net/assets/hero_trailer.html")
                webRef = this
                page[0] = this
            }
        },
    )
    fun run(script: String) { webRef?.evaluateJavascript(script, null) }
    LaunchedEffect(muted, ready) {
        if (ready) run("setMuted($muted);")
    }
    LaunchedEffect(videoKey, ready) {
        if (!ready) return@LaunchedEffect
        if (videoKey == null) { playNumber[0]++; run("stopTrailer();") } else webRef?.let { play(it, videoKey) }
    }
    var wasHeld by remember { mutableStateOf(false) }
    LaunchedEffect(held, ready) {
        if (!ready || held == wasHeld) return@LaunchedEffect
        wasHeld = held
        run(if (held) "pauseTrailer();" else "resumeTrailer();")
    }
    DisposableEffect(Unit) {
        onDispose {
            // Déjà libérée si l'accueil a été quitté sans bande-annonce en cours.
            webRef?.let { if (page[0] === it) { page[0] = null; it.release() } }
        }
    }
    val playing by rememberUpdatedState(videoKey != null)
    PauseWebViewWhenHidden(webRef) {
        // Retour de Spotify, par exemple : l'aperçu s'efface au lieu de couper la musique.
        if (playing && musicPlaying(it.context)) currentOnFinished()
        else if (playing && ready && !held) it.evaluateJavascript("resumeTrailer();", null)
    }
}

// --- Construction du carrousel héros ---

internal data class HeroCard(
    val source: String,
    val logoRes: Int?,
    val title: String,
    val meta: String,
    val overview: String?,
    val backdropUrl: String?,
    val actionLabel: String,
    val dedupKey: String,
    val tmdbKind: MediaKind?,
    val tmdbId: Int?,
    val open: () -> Unit,
    /** Rangée d'où vient la carte. */
    val rail: String = "",
    /** Média Plex de la carte : son logo-titre se cherche comme celui de la vignette (série comprise). */
    val plex: PlexItem? = null,
    /** Chaîne de la carte : son aperçu est le direct, ou la bande-annonce du programme. */
    val live: FbxLiveItem? = null,
)

/** Vidéo jouée derrière le bandeau : une bande-annonce YouTube, ou le direct d'une chaîne de la Freebox. */
internal sealed interface HeroPreview {
    data class Trailer(val key: String) : HeroPreview
    data class Live(val url: String) : HeroPreview
}

internal fun TmdbItem.toHero(source: String, logoRes: Int?, actionLabel: String, open: (String) -> Unit) = HeroCard(
    source = source,
    logoRes = logoRes,
    title = displayTitle,
    meta = tmdbMeta(this),
    overview = overview,
    backdropUrl = TmdbClient.backdrop(backdropPath),
    actionLabel = actionLabel,
    dedupKey = "tmdb:${kind.path}:$id",
    tmdbKind = kind,
    tmdbId = id,
    open = { open("homing://open/discover/${kind.path}/$id") },
)

/** Carte héros d'un média Plex, pour que le grand hero suive le focus dans les rangées. */
internal fun PlexItem.toHeroCard(settings: AppSettings, source: String): HeroCard = HeroCard(
    source = source,
    logoRes = null,
    title = displayTitle,
    meta = plexMeta(this),
    overview = summary,
    backdropUrl = PlexClient.imageUrl(settings, backdropPath, 1280, 720),
    actionLabel = "",
    dedupKey = "plex:$ratingKey",
    tmdbKind = if (type == "movie") MediaKind.MOVIE else MediaKind.TV,
    // Sur un épisode ou une saison, Plex donne l'identifiant de l'épisode ou de la saison, pas celui de la série.
    tmdbId = tmdbId.takeIf { type == "movie" || type == "show" },
    open = {},
    plex = this,
)

/** Carte héros d'un prochain épisode ou d'une sortie, [source] étant le nom de sa rangée. */
internal fun UpcomingItem.toHeroCard(source: String): HeroCard = HeroCard(
    source = source,
    logoRes = null,
    title = showTitle,
    meta = episode?.let { listOfNotNull("S${it.seasonNumber} E${it.episodeNumber}", it.name?.takeIf { name -> name.isNotBlank() }).joinToString("  •  ") }
        ?: "$label ${longDate(date)}",
    overview = overview,
    backdropUrl = imageUrl,
    actionLabel = "",
    dedupKey = "upcoming:$key",
    tmdbKind = kind,
    tmdbId = tmdbId,
    open = {},
)

/** Carte héros d'une chaîne en direct : le nom de la rangée en tête, comme les autres, puis le programme et sa chaîne. */
internal fun FbxLiveItem.toHeroCard(): HeroCard = HeroCard(
    source = LIVE_TITLE,
    logoRes = null,
    title = title,
    meta = listOfNotNull(channel, subtitle?.takeIf { it.isNotBlank() }).joinToString("  •  "),
    overview = null,
    backdropUrl = picture,
    actionLabel = "",
    dedupKey = "live:$channel:$startEpoch",
    tmdbKind = null,
    tmdbId = null,
    open = {},
    live = this,
)

private fun plexMeta(item: PlexItem): String = listOfNotNull(
    item.subtitle.takeIf { it.isNotBlank() },
    formatDuration(item.duration).takeIf { it.isNotBlank() },
    ageLabel(item.contentRating),
).joinToString("  •  ")

private fun tmdbMeta(item: TmdbItem): String = listOfNotNull(
    item.year?.toString(),
    item.rating?.let { "★ " + "%.1f".format(it) },
).joinToString("  •  ")
