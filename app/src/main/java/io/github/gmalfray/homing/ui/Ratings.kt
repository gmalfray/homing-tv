package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexRating
import kotlin.math.roundToInt

private val ImdbYellow = Color(0xFFF5C518)
private val CsmGreen = Color(0xFF4FB477)

/** Libellé d'âge façon Plex : « 15 ans et plus », « Tous publics ». */
fun ageSentence(age: Int?): String? = when {
    age == null -> null
    age <= 0 -> "Tous publics"
    else -> "$age ans et plus"
}

/**
 * Rangée de notes d'une fiche, dans l'esprit de Plex : pastille d'âge cliquable (ouvre l'avis
 * Common Sense Media) suivie des notes IMDb, Rotten Tomatoes (critique et public) et TMDb avec
 * leurs logos. N'affiche que ce que Plex a renseigné.
 */
/** Rangée de notes d'un média de la bibliothèque Plex (IMDb, Rotten Tomatoes, TMDb + avis d'âge). */
@Composable
fun RatingsRow(item: PlexItem, modifier: Modifier = Modifier, onAgeClick: () -> Unit) {
    RatingsRowCore(
        age = item.ageLimit,
        ageClickable = item.csm != null,
        onAgeClick = onAgeClick,
        badges = item.ratings.mapNotNull { it.badge() },
        modifier = modifier,
    )
}

/**
 * Rangée de notes d'un média TMDb (fiche « À télécharger » / « Nouveautés ») : même présentation que la
 * fiche bibliothèque, mais TMDb ne fournit que sa propre note et la classification d'âge française.
 */
@Composable
fun RatingsRow(certificationAge: Int?, voteAverage: Double?, modifier: Modifier = Modifier) {
    val badges = voteAverage?.takeIf { it > 0 }?.let { listOf(Badge(Source.TMDB, "%.1f".format(it))) }.orEmpty()
    RatingsRowCore(age = certificationAge, ageClickable = false, onAgeClick = {}, badges = badges, modifier = modifier)
}

@Composable
private fun RatingsRowCore(
    age: Int?,
    ageClickable: Boolean,
    onAgeClick: () -> Unit,
    badges: List<Badge>,
    modifier: Modifier,
) {
    val sentence = ageSentence(age)
    if (sentence == null && badges.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (sentence != null) AgeBadge(sentence, clickable = ageClickable, onClick = onAgeClick)
        badges.forEach { RatingBadge(it) }
    }
}

private class Badge(val source: Source, val label: String)

private enum class Source { IMDB, TMDB, RT_CRITIC_FRESH, RT_CRITIC_ROTTEN, RT_AUDIENCE_FRESH, RT_AUDIENCE_SPILLED }

/** Associe une note Plex à son logo et formate sa valeur (pourcentage pour Rotten Tomatoes, /10 sinon). */
private fun PlexRating.badge(): Badge? {
    val v = value ?: return null
    return when {
        image.startsWith("imdb") -> Badge(Source.IMDB, "%.1f".format(v))
        image.startsWith("themoviedb") -> Badge(Source.TMDB, "%.1f".format(v))
        image.contains("rottentomatoes") -> {
            val pct = "${(v * 10).roundToInt()}%"
            val src = when {
                image.endsWith("ripe") -> Source.RT_CRITIC_FRESH
                image.endsWith("rotten") -> Source.RT_CRITIC_ROTTEN
                image.endsWith("upright") -> Source.RT_AUDIENCE_FRESH
                image.endsWith("spilled") -> Source.RT_AUDIENCE_SPILLED
                else -> return null
            }
            Badge(src, pct)
        }
        else -> null
    }
}

@Composable
private fun RatingBadge(badge: Badge) {
    // Plus petit et discret, comme Plex : logo compact puis la valeur en police de corps.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        when (badge.source) {
            Source.IMDB -> Wordmark("IMDb", ImdbYellow, Color.Black)
            Source.TMDB -> Wordmark(
                "TMDB", null, Color.White,
                brush = Brush.horizontalGradient(listOf(Color(0xFF90CEA1), Color(0xFF01B4E4))),
            )
            Source.RT_CRITIC_FRESH, Source.RT_CRITIC_ROTTEN -> Glyph("🍅") // tomate (critique)
            Source.RT_AUDIENCE_FRESH, Source.RT_AUDIENCE_SPILLED -> Glyph("🍿") // pop-corn (public)
        }
        Text(badge.label, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Wordmark(text: String, background: Color?, foreground: Color, brush: Brush? = null) {
    val base = Modifier
        .then(if (brush != null) Modifier.background(brush, RoundedCornerShape(3.dp)) else Modifier)
        .then(if (background != null) Modifier.background(background, RoundedCornerShape(3.dp)) else Modifier)
        .padding(horizontal = 3.5.dp, vertical = 1.dp)
    Text(text, modifier = base, color = foreground, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
}

@Composable
private fun Glyph(emoji: String) {
    Text(emoji, fontSize = 13.sp)
}

/** Pastille d'âge translucide, cliquable quand un avis détaillé est disponible. */
@Composable
private fun AgeBadge(label: String, clickable: Boolean, onClick: () -> Unit) {
    val content: @Composable () -> Unit = {
        Row(
            Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Default.Shield, contentDescription = null, tint = CsmGreen, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, fontWeight = FontWeight.SemiBold)
            if (clickable) Icon(Icons.Default.ChevronRight, contentDescription = "Détails", tint = Palette.Muted, modifier = Modifier.size(16.dp))
        }
    }
    if (clickable) {
        FocusBox(onClick = onClick, shape = RoundedCornerShape(50), focusedScale = 1.04f) { content() }
    } else {
        Box(Modifier.background(Palette.Raised.copy(alpha = 0.6f), RoundedCornerShape(50))) { content() }
    }
}

/** Avis Common Sense Media : âge conseillé, note sur 5 étoiles et résumé d'une ligne. */
@Composable
fun AgeRatingDialog(item: PlexItem, onDismiss: () -> Unit) {
    val csm = item.csm ?: return
    val stars = csm.ageRatings.firstNotNullOfOrNull { it.rating }
    val app = LocalApp.current
    val oneLiner = csm.oneLiner
    // L'avis Common Sense Media est en anglais : on l'affiche tel quel puis on le remplace par sa traduction.
    val summary by androidx.compose.runtime.produceState(oneLiner, oneLiner) {
        if (!oneLiner.isNullOrBlank()) value = app.translator.toFrench(oneLiner)
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(560.dp).background(Palette.Surface, RoundedCornerShape(18.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Selon Common Sense Media", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
            Text(item.displayTitle, style = MaterialTheme.typography.titleMedium, color = Palette.Muted)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = CsmGreen, modifier = Modifier.size(22.dp))
                    Text(ageSentence(item.ageLimit).orEmpty(), style = MaterialTheme.typography.titleLarge, color = Palette.Text, fontWeight = FontWeight.SemiBold)
                }
                if (stars != null) Stars(stars)
            }
            if (!summary.isNullOrBlank()) {
                Text(summary!!, style = MaterialTheme.typography.bodyLarge, color = Palette.Text)
            }
            PillButton("Fermer", onDismiss, Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun Stars(filled: Int) {
    Row {
        repeat(5) { i ->
            if (i < filled) {
                Icon(Icons.Default.Star, contentDescription = null, tint = Palette.Beacon, modifier = Modifier.size(20.dp))
            } else {
                Icon(Icons.Outlined.StarBorder, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}
