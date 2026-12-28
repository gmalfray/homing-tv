package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbReview

/** Section « Notes et critiques » : les avis TMDb traduits en français, en rangée. */
@Composable
fun ReviewsSection(reviews: List<TmdbReview>) {
    Column(Modifier.padding(top = 28.dp)) {
        Text(
            "Notes et critiques",
            style = MaterialTheme.typography.titleLarge,
            color = Palette.Text,
            modifier = Modifier.padding(start = LocalScreenPadding.current),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(reviews, key = { it.id }) { review -> ReviewCard(review) }
        }
    }
}

/** Pastille de note façon Plex : fond vert olive, étoile dorée, note ramenée sur 5 (ex. « 4,5 »). */
private val ReviewRatingGreen = Color(0xFF6E8B2E)
private val ReviewStarGold = Color(0xFFF2C94C)
private val ReviewAvatarColors = listOf(
    Color(0xFFE57373), Color(0xFF64B5F6), Color(0xFF81C784),
    Color(0xFFFFB74D), Color(0xFFBA68C8), Color(0xFF4DB6AC), Color(0xFF7986CB),
)

private fun reviewAvatarColor(name: String): Color =
    ReviewAvatarColors[(name.hashCode() and 0x7fffffff) % ReviewAvatarColors.size]

/** URL d'avatar TMDb ; gère le cas où TMDb renvoie une URL Gravatar complète préfixée d'un « / ». */
private fun reviewAvatarUrl(path: String?): String? {
    val p = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return if (p.startsWith("/http")) p.removePrefix("/") else TmdbClient.profile(p)
}

private fun reviewDateLabel(iso: String?): String? {
    val raw = iso?.takeIf { it.isNotBlank() } ?: return null
    return runCatching {
        java.time.OffsetDateTime.parse(raw)
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.FRENCH))
    }.getOrNull()
}

@Composable
private fun ReviewCard(review: TmdbReview) {
    // Chaque carte est UN seul élément focusable : sur la télé la navigation se fait carte par carte, et la
    // LazyRow amène la carte entière à l'écran (plus de saut vertical ni de commentaire coupé sur le côté).
    // Hauteur fixe pour que le défilement horizontal ne bouge pas verticalement. OK (ou un clic) ouvre l'avis en
    // entier, avec son texte d'origine quand il a été traduit.
    var open by remember(review.id) { mutableStateOf(false) }
    var cut by remember(review.content) { mutableStateOf(false) }
    val translated = review.original != null
    val date = remember(review.id) { reviewDateLabel(review.createdAt) }
    FocusBox(
        onClick = { if (translated || cut) open = true },
        shape = RoundedCornerShape(14.dp),
        focusedScale = 1.02f,
        focusBorderColor = Color.White,
    ) { focused ->
        Column(
            Modifier.width(340.dp).height(250.dp)
                .background(if (focused) Palette.Raised else Palette.Surface, RoundedCornerShape(14.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReviewAvatar(review)
                Column(Modifier.weight(1f)) {
                    Text(
                        review.author,
                        style = MaterialTheme.typography.titleMedium,
                        color = Palette.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (date != null) {
                        Text(date, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1)
                    }
                }
                review.authorDetails?.rating?.let { rating -> ReviewRatingBadge(rating) }
            }
            Text(
                review.content,
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { cut = it.hasVisualOverflow },
                modifier = Modifier.weight(1f),
            )
            // Ligne toujours présente : la place laissée au texte ne dépend pas de ce qu'elle dit.
            listOfNotNull("Traduit automatiquement".takeIf { translated }, "Lire la suite".takeIf { cut }).joinToString(" · ").let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) Palette.Focus else Palette.Muted,
                )
            }
        }
    }
    if (open) {
        var showOriginal by remember { mutableStateOf(false) }
        ReadingDialog(
            "Avis de ${review.author}",
            if (showOriginal) review.original ?: review.content else review.content,
            action = if (translated) ({ PillButton(if (showOriginal) "En français" else "Version originale", { showOriginal = !showOriginal }) }) else null,
        ) { open = false }
    }
}

@Composable
private fun ReviewAvatar(review: TmdbReview) {
    val url = reviewAvatarUrl(review.authorDetails?.avatarPath)
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(reviewAvatarColor(review.author)),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                review.author.trim().firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun ReviewRatingBadge(rating: Double) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(ReviewRatingGreen).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Default.Star, contentDescription = null, tint = ReviewStarGold, modifier = Modifier.size(15.dp))
        Text(
            java.lang.String.format(java.util.Locale.US, "%.1f", rating / 2.0).replace('.', ','),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
    }
}
