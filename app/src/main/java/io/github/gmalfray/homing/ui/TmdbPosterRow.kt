package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem

/** Repère posé sur une affiche : déjà disponible dans Plex, à récupérer sur l'indexeur, ou en téléchargement auto. */
enum class LibraryBadge { IN_LIBRARY, DOWNLOAD, FOLLOWED }

@Composable
internal fun LibraryBadgeView(badge: LibraryBadge, modifier: Modifier = Modifier) {
    val (icon, tint, label) = when (badge) {
        LibraryBadge.IN_LIBRARY -> Triple(Icons.Default.VideoLibrary, Palette.Good, "Dans ta bibliothèque")
        LibraryBadge.DOWNLOAD -> Triple(Icons.Default.Download, Palette.Beacon, "À télécharger")
        LibraryBadge.FOLLOWED -> Triple(Icons.Default.Schedule, Palette.Followed, "Téléchargement auto")
    }
    Box(modifier.padding(8.dp).background(Palette.Night.copy(alpha = 0.85f), CircleShape).padding(6.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.width(18.dp).aspectRatio(1f))
    }
}

/** Petit badge de classification d'âge (ex. « -12 », « U ») posé en haut à droite d'une affiche. */
@Composable
private fun PosterAgeBadge(cert: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(8.dp)
            .background(Palette.Night.copy(alpha = 0.82f), RoundedCornerShape(6.dp))
            .border(1.dp, Palette.Muted.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(cert, style = MaterialTheme.typography.labelMedium, color = Palette.Text)
    }
}

@Composable
fun TmdbPosterCard(
    item: TmdbItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 150.dp,
    badge: LibraryBadge? = null,
    certification: String? = null,
    downloadProgress: Float? = null,
    caption: String? = item.year?.toString(),
) {
    Column(modifier.width(width)) {
        FocusBox(onClick = onClick, modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Box(Modifier.fillMaxSize().background(Palette.Raised)) {
                AsyncImage(
                    model = TmdbClient.poster(item.posterPath, "w342"),
                    contentDescription = item.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Dispo bibliothèque / à télécharger : en BAS (le haut est réservé au « déjà vu »).
                val lift = if (downloadProgress != null) CARD_PROGRESS_SPACE else 0.dp
                badge?.let { LibraryBadgeView(it, Modifier.align(Alignment.BottomEnd).padding(bottom = lift)) }
                certification?.let { PosterAgeBadge(it, Modifier.align(Alignment.TopEnd)) }
                BrandBadge(item.kind, item.id, Modifier.align(Alignment.BottomStart).padding(bottom = lift))
                downloadProgress?.let { CardProgress(it) }
            }
        }
        Column(Modifier.padding(top = 10.dp)) {
            Text(item.displayTitle, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(caption.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
}

@Composable
fun TmdbRow(
    title: String,
    items: List<TmdbItem>,
    badgeOf: (TmdbItem) -> LibraryBadge? = { null },
    certOf: (TmdbItem) -> String? = { null },
    progressOf: (TmdbItem) -> Float? = { null },
    captionOf: (TmdbItem) -> String? = { it.year?.toString() },
    onOpen: (TmdbItem) -> Unit,
) {
    Column(Modifier.padding(bottom = 20.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(start = LocalScreenPadding.current, bottom = 4.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(items, key = { it.id }) { item ->
                TmdbPosterCard(item, onClick = { onOpen(item) }, badge = badgeOf(item), certification = certOf(item), downloadProgress = progressOf(item), caption = captionOf(item))
            }
        }
    }
}
