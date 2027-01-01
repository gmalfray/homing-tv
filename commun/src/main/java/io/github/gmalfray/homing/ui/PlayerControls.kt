package io.github.gmalfray.homing.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Ce que les commandes affichent. [scrubMs] : position visée pendant une avance, pas encore atteinte par la vidéo. */
internal class PlayerStatus(
    val title: String,
    val subtitle: String?,
    val logo: Any?,
    val isPlaying: Boolean,
    val waiting: Boolean,
    val positionMs: Long,
    val scrubMs: Long?,
    val durationMs: Long,
    /** Fin de ce qui est déjà téléchargé, en part de la vidéo. */
    val loaded: Float,
    /** Image de la vidéo à [scrubMs], quand le serveur en a. */
    val preview: ImageBitmap?,
    /** Vrai pendant une diffusion : la vidéo est sur la télé, le téléphone la commande. */
    val casting: Boolean = false,
    /** Vrai quand la vidéo elle-même, réduite, sert de miniature : les commandes lui laissent la place. */
    val videoPreview: Boolean = false,
    /** Infos de lecture affichées. */
    val factsShown: Boolean = false,
    /** Plein écran ouvert (ordinateur). */
    val fullscreen: Boolean = false,
)

/** Actions des commandes. Null : le bouton n'a pas lieu d'être. */
internal class PlayerActions(
    val onBack: () -> Unit = {},
    val onToggle: () -> Unit = {},
    val onRestart: () -> Unit = {},
    val onSeekBack: () -> Unit = {},
    val onSeekForward: () -> Unit = {},
    val onScrub: (Long) -> Unit = {},
    val onScrubEnd: () -> Unit = {},
    val onTracks: (() -> Unit)? = null,
    val onNext: (() -> Unit)? = null,
    /** Marque le générique que personne n'a encore relevé. */
    val onMarkIntro: (() -> Unit)? = null,
    /** Montre ou cache les infos de lecture. */
    val onFacts: (() -> Unit)? = null,
    /** Choix de l'appareil Google Cast. */
    val onCast: (() -> Unit)? = null,
    /** Plein écran ou fenêtre, sur ordinateur. */
    val onFullscreen: (() -> Unit)? = null,
    /** Place laissée à la vidéo réduite, voir [PlayerStatus.videoPreview]. */
    val onVideoPlace: (Rect) -> Unit = {},
)

/**
 * Commandes du lecteur. Télé : tout en bas, l'image reste dégagée. Téléphone : lecture et sauts au centre, sous les
 * pouces, et le titre en bas à gauche comme sur la télé. [barFocused] : la télécommande est sur la vidéo, où
 * Gauche et Droite déplacent la barre.
 */
@Composable
internal fun PlayerControls(view: PlayerStatus, actions: PlayerActions, playFocus: FocusRequester, barFocused: Boolean) {
    if (LocalIsPhone.current) PhoneControls(view, actions, playFocus) else TvControls(view, actions, playFocus, barFocused)
}

@Composable
private fun TvControls(view: PlayerStatus, actions: PlayerActions, playFocus: FocusRequester, barFocused: Boolean) {
    Box(
        // Le voile ternirait la vidéo réduite : le fond est alors assombri derrière elle.
        if (view.videoPreview) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(
            Brush.verticalGradient(0.55f to Color.Transparent, 0.78f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.88f)),
        ),
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = LocalScreenPadding.current, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (view.scrubMs == null) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TitleOrLogo(view, 64.dp, MaterialTheme.typography.headlineMedium)
                    view.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Text.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                EndTime(view)
            } else if (view.videoPreview) VideoPlace(view, 256.dp, actions.onVideoPlace) else ScrubPreview(view, 256.dp)
            TimeBar(view, actions, active = barFocused)
            Row(Modifier.fillMaxWidth().focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.Center) {
                    TvIconButton(if (view.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (view.isPlaying) "Pause" else "Lecture", actions.onToggle, Modifier.focusRequester(playFocus))
                    if (view.waiting) WaitingRing(Modifier.matchParentSize().wrapContentSize(unbounded = true), 52.dp)
                }
                TvIconButton(Icons.Default.Replay10, "Reculer de 10 s", actions.onSeekBack)
                TvIconButton(Icons.Default.Forward10, "Avancer de 10 s", actions.onSeekForward)
                TvIconButton(Icons.Default.Replay, "Reprendre depuis le début", actions.onRestart)
                actions.onFacts?.let { TvIconButton(Icons.Default.Info, if (view.factsShown) "Cacher les infos de lecture" else "Infos de lecture", it) }
                Spacer(Modifier.weight(1f))
                actions.onMarkIntro?.let { TvPill(MARK_INTRO, it, icon = Icons.Default.Flag) }
                actions.onTracks?.let {
                    // Trois boutons écrits ne tiennent pas sur la ligne.
                    if (actions.onMarkIntro != null) TvIconButton(Icons.Default.ClosedCaption, "Audio et sous-titres", it)
                    else TvPill("Audio et sous-titres", it, icon = Icons.Default.ClosedCaption)
                }
                actions.onNext?.let { TvPill("Épisode suivant", it, icon = Icons.Default.SkipNext) }
            }
        }
    }
}

@Composable
private fun PhoneControls(view: PlayerStatus, actions: PlayerActions, playFocus: FocusRequester) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.3f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f)),
        ).statusBarsPadding().navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TvIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Retour", actions.onBack)
            Spacer(Modifier.weight(1f))
            actions.onCast?.let { TvIconButton(if (view.casting) Icons.Default.CastConnected else Icons.Default.Cast, "Diffuser sur une télé", it) }
            actions.onFacts?.let { TvIconButton(Icons.Default.Info, if (view.factsShown) "Cacher les infos de lecture" else "Infos de lecture", it) }
            actions.onTracks?.let { TvIconButton(Icons.Default.ClosedCaption, "Audio et sous-titres", it) }
        }
        val short = maxHeight < 480.dp
        // Posés sur l'image : un fond sombre les garde lisibles sur une scène claire.
        val onImage = Modifier.background(Color.Black.copy(alpha = 0.4f), CircleShape)
        if (view.scrubMs == null) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            TvIconButton(Icons.Default.Replay10, "Reculer de 10 s", actions.onSeekBack, onImage, size = 52.dp, iconSize = 28.dp)
            Box(contentAlignment = Alignment.Center) {
                TvIconButton(if (view.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (view.isPlaying) "Pause" else "Lecture", actions.onToggle, onImage.focusRequester(playFocus), size = 68.dp, iconSize = 38.dp)
                if (view.waiting) WaitingRing(Modifier.matchParentSize().wrapContentSize(unbounded = true), 80.dp)
            }
            TvIconButton(Icons.Default.Forward10, "Avancer de 10 s", actions.onSeekForward, onImage, size = 52.dp, iconSize = 28.dp)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (view.scrubMs != null) ScrubPreview(view, 176.dp)
            else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Téléphone couché : plus petit, pour rester sous les boutons du milieu et à gauche des sous-titres.
                    if (short) TitleOrLogo(view, 40.dp, MaterialTheme.typography.titleLarge, maxWidth = 200.dp)
                    else TitleOrLogo(view, 56.dp, MaterialTheme.typography.titleLarge)
                    view.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Text.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                actions.onMarkIntro?.let { TvPill(MARK_INTRO, it, onImage, icon = Icons.Default.Flag) }
            }
            TimeBar(view, actions, active = true)
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvPill("Début", actions.onRestart, icon = Icons.Default.Replay)
                Spacer(Modifier.weight(1f))
                EndTime(view)
                actions.onNext?.let { TvIconButton(Icons.Default.SkipNext, "Épisode suivant", it) }
                // En bas à droite, sa place habituelle dans les lecteurs vidéo.
                actions.onFullscreen?.let {
                    if (view.fullscreen) TvIconButton(Icons.Default.FullscreenExit, "Quitter le plein écran", it)
                    else TvIconButton(Icons.Default.Fullscreen, "Plein écran", it)
                }
            }
        }
    }
}

/** Logo du titre, calé à gauche ; le titre écrit tant qu'il n'y en a pas. */
@Composable
private fun TitleOrLogo(view: PlayerStatus, height: Dp, style: TextStyle, maxWidth: Dp = 320.dp) {
    // Même hauteur dans les deux cas : rien ne bouge quand le logo arrive.
    LogoOrText(view.title, view.logo, pending = false, Modifier.height(height).widthIn(max = maxWidth), Modifier.height(height)) {
        Text(view.title, style = style, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EndTime(view: PlayerStatus) {
    if (view.durationMs <= 0) return
    val end = LocalTime.now().plusSeconds((view.durationMs - view.positionMs).coerceAtLeast(0) / 1000)
    Text("Se termine à ${end.format(END_TIME)}", style = MaterialTheme.typography.labelLarge, color = Palette.Text.copy(alpha = 0.8f), maxLines = 1)
}

private const val MARK_INTRO = "Marquer le générique"

private val END_TIME = DateTimeFormatter.ofPattern("HH:mm")

/** Durée écoulée, barre fine, durée restante. Au doigt, elle se fait glisser ; à la télécommande, [active] dit qu'elle répond. */
@Composable
private fun TimeBar(view: PlayerStatus, actions: PlayerActions, active: Boolean) {
    val shown = view.scrubMs ?: view.positionMs
    val fraction = if (view.durationMs > 0) (shown.toFloat() / view.durationMs).coerceIn(0f, 1f) else 0f
    val real = if (view.durationMs > 0) (view.positionMs.toFloat() / view.durationMs).coerceIn(0f, 1f) else 0f
    val current by rememberUpdatedState(actions)
    val duration by rememberUpdatedState(view.durationMs)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(clock(shown), style = MaterialTheme.typography.labelLarge, color = Palette.Text)
        val touch = if (!LocalIsPhone.current) Modifier else Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun at(x: Float) { if (duration > 0) current.onScrub((x / size.width).coerceIn(0f, 1f).times(duration).toLong()) }
                down.consume()
                at(down.position.x)
                horizontalDrag(down.id) { it.consume(); at(it.position.x) }
                current.onScrubEnd()
            }
        }
        Box(
            Modifier.weight(1f).height(if (LocalIsPhone.current) 36.dp else 16.dp).then(touch).drawBehind {
                val thick = (if (active) 5.dp else 4.dp).toPx()
                val top = (size.height - thick) / 2
                fun track(color: Color, to: Float) = drawRoundRect(color, Offset(0f, top), Size(size.width * to, thick), CornerRadius(thick))
                track(Color.White.copy(alpha = 0.25f), 1f)
                track(Color.White.copy(alpha = 0.75f), view.loaded)
                track(Palette.Beacon, minOf(real, fraction))
                if (active) drawCircle(Color.White, 7.dp.toPx(), Offset(size.width * fraction, size.height / 2))
            },
        )
        Text("-" + clock((view.durationMs - shown).coerceAtLeast(0)), style = MaterialTheme.typography.labelLarge, color = Palette.Text)
    }
}

/** Temps visé, au-dessus de son point sur la barre, avec l'image de cet instant si le serveur en a une. */
@Composable
private fun ScrubPreview(view: PlayerStatus, width: Dp) {
    val target = view.scrubMs ?: return
    val fraction = if (view.durationMs > 0) (target.toFloat() / view.durationMs).coerceIn(0f, 1f) else 0f
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // La barre est bordée par les durées : le point visé est décalé d'autant.
        val x = (TIME_WIDTH + (maxWidth - TIME_WIDTH * 2) * fraction - width / 2).coerceIn(0.dp, (maxWidth - width).coerceAtLeast(0.dp))
        Column(Modifier.offset(x = x).width(width), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (view.preview != null) {
                Image(view.preview, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(TvPalette.Card), contentScale = ContentScale.Crop)
            }
            Text(clock(target), style = MaterialTheme.typography.titleLarge, color = Palette.Text)
        }
    }
}

/** Place de la vidéo réduite, avec le temps visé. Au milieu et immobile : la vidéo suivrait mal le point sur la barre. */
@Composable
private fun VideoPlace(view: PlayerStatus, width: Dp, onPlace: (Rect) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.width(width).aspectRatio(16f / 9f).onGloballyPositioned { onPlace(it.boundsInRoot()) })
        Text(clock(view.scrubMs ?: 0), style = MaterialTheme.typography.titleLarge, color = Palette.Text)
    }
}

private val TIME_WIDTH = 68.dp

/** Signe d'attente du lecteur. */
@Composable
internal fun WaitingRing(modifier: Modifier, size: Dp = 72.dp) {
    CircularProgressIndicator(modifier.size(size), color = Palette.Beacon, strokeWidth = 3.dp)
}

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
