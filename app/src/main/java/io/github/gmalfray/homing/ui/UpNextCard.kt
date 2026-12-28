package io.github.gmalfray.homing.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * « Prochain épisode », en bas à droite : son image, son titre et deux boutons, posés sur la vidéo assombrie dans ce
 * coin. [secondsLeft] est le décompte avant l'enchaînement, ou null tant qu'il n'a pas commencé. [hint] : dit comment
 * atteindre la carte à la télécommande.
 */
@Composable
internal fun UpNextCard(
    title: String,
    tag: String?,
    image: Any?,
    secondsLeft: Int?,
    totalSeconds: Int,
    playNowFocus: FocusRequester,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    hint: Boolean = false,
) {
    val phone = LocalIsPhone.current
    Box(
        // Le coin s'assombrit assez loin pour que le texte se lise sur une scène claire.
        modifier.fillMaxSize().drawBehind {
            drawRect(
                Brush.radialGradient(
                    0f to Color.Black.copy(alpha = 0.9f), 0.55f to Color.Black.copy(alpha = 0.72f), 1f to Color.Transparent,
                    center = Offset(size.width, size.height), radius = 720.dp.toPx(),
                ),
            )
        },
        contentAlignment = Alignment.BottomEnd,
    ) {
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = LocalScreenPadding.current, vertical = if (phone) 16.dp else 28.dp)
                .width(if (phone) 240.dp else 320.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (secondsLeft != null) "Prochain épisode dans $secondsLeft s" else if (hint) "Prochain épisode : touche Bas" else "Prochain épisode",
                style = MaterialTheme.typography.labelLarge, color = Palette.Text, maxLines = 1,
            )
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(TvPalette.Card)) {
                AsyncImage(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    tag?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Palette.Text.copy(alpha = 0.8f), maxLines = 1) }
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (secondsLeft != null) {
                    val left = (secondsLeft.toFloat() / totalSeconds).coerceIn(0f, 1f)
                    val done by animateFloatAsState(1f - left, tween(1_000, easing = LinearEasing), label = "décompte")
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(Color.White))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvPill(if (phone) "Lire" else "Lire maintenant", onPlayNow, Modifier.focusRequester(playNowFocus), icon = Icons.Default.PlayArrow)
                TvPill(if (secondsLeft == null) "Masquer" else "Annuler", onCancel)
            }
        }
    }
}
