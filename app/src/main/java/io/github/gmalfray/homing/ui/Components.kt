package io.github.gmalfray.homing.ui

import kotlinx.coroutines.delay
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.CleartextRefusedException
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.deluge.DelugeException
import io.github.gmalfray.homing.data.indexer.IndexerException
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.BrandLink
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbException
import io.github.gmalfray.homing.data.tmdb.TmdbNetwork

/** Vrai sur téléphone (petit écran tactile), faux sur TV/tablette. Pose la mise en page adaptée. */
val LocalIsPhone = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Marge horizontale des écrans : généreuse sur TV (overscan), resserrée sur téléphone. */
val LocalScreenPadding = androidx.compose.runtime.staticCompositionLocalOf { 48.dp }

/**
 * Brique de base de l'interface télé : un bloc qui prend le focus de la télécommande, grossit un peu
 * et s'entoure d'ambre quand il est sélectionné.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    focusedScale: Float = 1.06f,
    onFocus: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    focusBorderColor: Color = Palette.Focus,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, tween(150), label = "focus")
    Box(
        modifier
            .returnFocus()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged {
                if (it.isFocused && !focused) onFocus()
                focused = it.isFocused
            }
            .border(3.dp, if (focused) focusBorderColor else Color.Transparent, shape)
            .clip(shape)
            .then(
                if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                else Modifier.clickable(onClick = onClick)
            ),
    ) { content(focused) }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    FocusBox(onClick = { if (enabled) onClick() }, modifier = modifier, shape = CircleShape, focusedScale = 1.04f, focusBorderColor = if (danger) Palette.Danger else Palette.Focus) { focused ->
        val background = when {
            focused -> if (danger) Palette.Danger else Palette.Focus
            selected -> Palette.Raised
            else -> Palette.Surface.copy(alpha = 0.85f)
        }
        val foreground = when {
            focused -> if (danger) Palette.Text else Palette.OnFocus
            !enabled -> Palette.Muted.copy(alpha = 0.5f)
            danger -> Palette.Danger
            selected -> Palette.Beacon
            else -> Palette.Text
        }
        // Le fond suit le bouton, même étiré par sa rangée ; le libellé reste alors au milieu.
        Box(Modifier.matchParentSize().background(background))
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(20.dp))
            Text(text, color = foreground, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * Interrupteur de réglage : une ligne qui prend le focus de la télécommande et bascule au clic, avec
 * un libellé, une explication facultative et une pastille animée. Convient à la télé et au téléphone.
 */
@Composable
fun SettingToggle(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    FocusBox(onClick = onToggle, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), focusedScale = 1.01f) { focused ->
        Row(
            Modifier
                .background(if (focused) Palette.Raised else Palette.Surface.copy(alpha = 0.85f))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
            SwitchTrack(checked, focused)
        }
    }
}

@Composable
fun SwitchTrack(checked: Boolean, focused: Boolean = false) {
    val track by animateColorAsState(
        when {
            checked && focused -> Palette.Beacon
            checked -> Palette.Beacon.copy(alpha = 0.85f)
            else -> Palette.Muted.copy(alpha = 0.35f)
        },
        tween(150), label = "track",
    )
    val bias by animateFloatAsState(if (checked) 1f else -1f, tween(150), label = "thumb")
    Box(
        Modifier.width(52.dp).height(30.dp).clip(CircleShape).background(track),
        contentAlignment = BiasAlignment(bias, 0f),
    ) {
        Box(Modifier.padding(horizontal = 3.dp).size(24.dp).clip(CircleShape).background(Palette.Text))
    }
}

/**
 * Bouton d'action principal façon Plex : grand pavé plein (clair au repos, ambre au focus) avec icône
 * et libellé. Pour « Lire » / « Reprendre ».
 */
@Composable
fun PlayActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = Icons.Default.PlayArrow,
    fillWidth: Boolean = false,
) {
    // Sur la télé : bouton principal façon Plex, rond blanc à icône seule qui s'allonge en pastille au focus.
    if (!LocalIsPhone.current) {
        TvExpandButton(icon ?: Icons.Default.PlayArrow, text, onClick, modifier, primary = true)
        return
    }
    FocusBox(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(14.dp), focusedScale = if (fillWidth) 1.02f else 1.05f) { focused ->
        val bg = if (focused) Palette.Focus else Palette.Text
        val fg = if (focused) Palette.OnFocus else Palette.Night
        Row(
            (if (fillWidth) Modifier.fillMaxWidth() else Modifier).background(bg).padding(horizontal = 28.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, if (fillWidth) Alignment.CenterHorizontally else Alignment.Start),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(24.dp))
            Text(text, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

/**
 * Action secondaire façon Plex : un rond qui porte une icône et, dessous, un libellé qui s'éclaire au
 * focus. Les ronds s'alignent par le haut à côté du bouton principal.
 */
/**
 * Bouton d'action télé façon Plex : un rond à icône seule au repos, qui s'allonge en pastille avec son
 * libellé quand il prend le focus. Toutes les actions (Lecture, bande-annonce, vu, « … ») partagent cette
 * forme et la même taille, pour une rangée alignée et sobre comme sur Plex.
 */
@Composable
private fun TvExpandButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
    dimmed: Boolean = false,
    size: Dp = 54.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused && dimmed -> Palette.Muted
        focused -> Palette.Text
        dimmed -> Color.White.copy(alpha = 0.06f)
        primary -> Palette.Text
        active -> Palette.Beacon.copy(alpha = 0.20f)
        else -> Color.White.copy(alpha = 0.13f)
    }
    val fg = when {
        focused -> Palette.Night
        primary -> Palette.Night
        !enabled -> Palette.Muted.copy(alpha = 0.5f)
        dimmed -> Palette.Muted
        active -> Palette.Beacon
        else -> Palette.Text
    }
    Row(
        modifier
            .height(size)
            .returnFocus()
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(size / 2))
            .background(bg)
            .border(
                if (active && !focused && !primary) 1.5.dp else 0.dp,
                if (active && !focused && !primary) Palette.Beacon.copy(alpha = 0.7f) else Color.Transparent,
                RoundedCornerShape(size / 2),
            )
            .clickable(enabled = enabled) { if (enabled) onClick() }
            .animateContentSize()
            .widthIn(min = size)
            .padding(horizontal = if (focused || dimmed) 22.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(25.dp))
        if (focused || dimmed) {
            Text(label, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun CircleActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    /** Grisé, avec sa raison pour libellé, toujours affiché. Reste atteignable à la télécommande : l'appui explique. */
    dimmed: Boolean = false,
) {
    // Sur la télé : forme Plex (rond à icône seule, libellé au focus), partagée avec le bouton principal.
    if (!LocalIsPhone.current) {
        TvExpandButton(icon, label, onClick, modifier, primary = false, active = active, enabled = enabled, dimmed = dimmed)
        return
    }
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(150), label = "circle")
    Column(
        modifier.width(90.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(54.dp)
                .zIndex(if (focused) 1f else 0f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .onFocusChanged { focused = it.isFocused }
                .clip(CircleShape)
                .background(
                    when {
                        focused -> Palette.Focus
                        dimmed -> Color.White.copy(alpha = 0.06f)
                        active -> Palette.Beacon.copy(alpha = 0.22f)
                        else -> Color.White.copy(alpha = 0.13f)
                    },
                )
                .border(
                    if (active && !focused) 1.5.dp else 0.dp,
                    if (active && !focused) Palette.Beacon.copy(alpha = 0.7f) else Color.Transparent,
                    CircleShape,
                )
                .clickable(enabled = enabled) { if (enabled) onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = when {
                    focused -> Palette.OnFocus
                    !enabled || dimmed -> Palette.Muted.copy(alpha = 0.5f)
                    active -> Palette.Beacon
                    else -> Palette.Text
                },
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            breakable(label),
            style = MaterialTheme.typography.labelSmall,
            color = if (focused) Palette.Text else Palette.Muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.graphicsLayer { alpha = if (focused) 1f else 0.6f },
        )
    }
}

/** Permet de couper un mot composé après son tiret (« Bande- / annonce ») : sinon Android le coupe n'importe où. */
internal fun breakable(label: String): String = label.replace(COMPOUND_HYPHEN, "-\u200B")

private val COMPOUND_HYPHEN = Regex("""(?<=\p{L}{2})-(?=\p{L}{2})""")

/** Boutons par ligne : tous ensemble jusqu'à quatre, puis deux lignes équilibrées (3 et 2, 3 et 3), jamais un bouton seul. */
internal fun actionsPerLine(count: Int): Int = if (count <= 4) count else (count + 1) / 2

/** Boutons ronds d'une fiche sur téléphone, centrés et rétrécis au besoin pour tenir sur leur ligne. */
@Composable
internal fun PhoneActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val lineGap = 12.dp.roundToPx()
        val perLine = actionsPerLine(measurables.size).coerceAtLeast(1)
        val cell = minOf(90.dp.roundToPx(), (constraints.maxWidth - gap * (perLine - 1)) / perLine).coerceAtLeast(0)
        val lines = measurables.map { it.measure(Constraints(maxWidth = cell)) }.chunked(perLine)
        val heights = lines.map { line -> line.maxOf { it.height } }
        val width = constraints.constrainWidth(perLine * cell + gap * (perLine - 1))
        layout(width, heights.sum() + lineGap * (lines.size - 1).coerceAtLeast(0)) {
            var y = 0
            lines.forEachIndexed { i, line ->
                var x = (width - line.size * cell - gap * (line.size - 1)) / 2
                line.forEach { it.placeRelative(x + (cell - it.width) / 2, y); x += cell + gap }
                y += heights[i] + lineGap
            }
        }
    }
}

/** Fond d'écran du titre sélectionné, fondu dans la nuit à gauche et en bas pour garder le texte lisible. */
@Composable
fun Backdrop(url: String?) {
    Box(Modifier.fillMaxSize().background(Palette.Night)) {
        BackdropImage(url)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to Palette.Night, 0.45f to Palette.Night.copy(alpha = 0.82f), 1f to Palette.Night.copy(alpha = 0.25f)),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Palette.Night.copy(alpha = 0.5f), 0.3f to Color.Transparent, 0.75f to Palette.Night),
            ),
        )
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(modifier.fillMaxWidth().height(height).background(Color.Black.copy(alpha = 0.55f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(Palette.Beacon))
    }
}

/** Hauteur prise par [CardProgress] en bas d'une vignette : ce qui est posé en bas (titre, pastille) remonte d'autant. */
internal val CARD_PROGRESS_SPACE = 8.dp

/**
 * Avancement en bas d'une vignette. Décollé des bords : [FocusBox] dessine son cadre de 3 dp par-dessus le
 * contenu, une barre collée au bord disparaissait dessous dès que la vignette était sélectionnée.
 */
@Composable
internal fun BoxScope.CardProgress(progress: Float, color: Color = Palette.Beacon) {
    Box(
        Modifier.align(Alignment.BottomCenter).padding(horizontal = 10.dp).padding(bottom = 8.dp)
            .fillMaxWidth().height(4.dp).clip(CircleShape)
            // Fond sombre puis voile clair : la partie restante se lit sur une image claire comme sur une sombre.
            .background(Color.Black.copy(alpha = 0.55f)).background(Color.White.copy(alpha = 0.3f)),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color, CircleShape))
    }
}

@Composable
fun WatchedBadge(modifier: Modifier = Modifier) {
    Box(modifier.padding(8.dp).size(22.dp).background(Palette.Beacon, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Check, contentDescription = "Vu", tint = Palette.OnBeacon, modifier = Modifier.size(15.dp))
    }
}

/** Badge « à voir » façon Plex : nombre d'épisodes non vus d'une série ou d'une saison, en coin de la carte. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.padding(6.dp)
            .background(Palette.Beacon, RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = Palette.OnBeacon)
    }
}

/** Badge d'épisode en coin de vignette (ex. « S3 · E4 »), en transparence, façon repère discret. */
@Composable
fun EpisodeBadge(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier.padding(6.dp)
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

/**
 * Logo de la marque éditoriale d'un média sur une vignette (Netflix, Apple TV+, HBO…), seulement pour une
 * marque reconnue qui en est à l'origine (voir BrandLink) ; rien pour un film de studio classique. Chargé à la demande et
 * mis en cache par l'app. Fond clair : les logos TMDb sont surtout sombres ou colorés.
 */
@Composable
fun BrandBadge(kind: MediaKind, tmdbId: Int?, modifier: Modifier = Modifier) {
    if (tmdbId == null) return
    val app = LocalApp.current
    // Résolution différée : en défilement la vignette est recyclée (clé changée) avant la fin du délai, donc
    // on n'émet aucune requête pour les cartes qu'on traverse. Seules celles qui restent affichées résolvent
    // leur marque. Sans ça, entrer dans une grille lançait un detail() + parsing JSON par carte d'un coup, ce
    // qui saturait les cœurs de la Freebox et figeait le thread principal plusieurs secondes.
    val url by produceState<String?>(null, kind, tmdbId) {
        value = null
        kotlinx.coroutines.delay(400)
        value = app.brandLogoUrl(kind, tmdbId)
    }
    url?.let {
        Box(
            modifier.padding(6.dp)
                .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = it,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(13.dp).widthIn(max = 54.dp),
            )
        }
    }
}

/**
 * Ligne « marque » pour une fiche détaillée : « Film Netflix », « Série HBO », « Exclu Disney+ »… avec le logo de la marque.
 * Vide si le média n'appartient pas à une marque éditoriale reconnue (voir StreamingBrand), mais sa place est
 * réservée : la marque se résout en ligne et ne doit pas pousser la suite de la fiche en arrivant.
 */
@Composable
fun BrandLine(kind: MediaKind, tmdbId: Int?, modifier: Modifier = Modifier) {
    if (tmdbId == null) return
    val app = LocalApp.current
    val brand by produceState<TmdbNetwork?>(null, kind, tmdbId) { value = app.brand(kind, tmdbId) }
    Box(modifier.height(BRAND_SLOT_HEIGHT)) {
        val b = brand ?: return@Box
        val prefix = when (b.link) {
            BrandLink.ORIGINAL -> if (kind == MediaKind.TV) "Série" else "Film"
            BrandLink.EXCLUSIVE -> "Exclu"
            BrandLink.SHARED -> return@Box
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TmdbClient.logo(b.logoPath)?.let { url ->
                Box(
                    Modifier.padding(end = 8.dp)
                        .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    AsyncImage(
                        model = url,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(16.dp).widthIn(max = 80.dp),
                    )
                }
            }
            Text(
                "$prefix ${b.name}",
                style = MaterialTheme.typography.titleSmall,
                color = Palette.Text,
            )
        }
    }
}

@Composable
fun PosterCard(
    item: PlexItem,
    settings: AppSettings,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 150.dp,
    subtitle: String = item.subtitle,
    onLongClick: (() -> Unit)? = null,
) {
    Column(modifier.width(width)) {
        FocusBox(onClick = onClick, onLongClick = onLongClick, modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Box(Modifier.fillMaxSize().background(Palette.Raised)) {
                AsyncImage(
                    model = PlexClient.imageUrl(settings, item.posterPath, 300, 450),
                    contentDescription = item.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                val unwatched = item.unwatchedLeafCount
                when {
                    unwatched != null -> CountBadge(unwatched, Modifier.align(Alignment.TopEnd))
                    item.watched && item.progress == null -> WatchedBadge(Modifier.align(Alignment.TopEnd))
                }
                val brandPlace = Modifier.align(Alignment.BottomStart).padding(bottom = if (item.progress != null) CARD_PROGRESS_SPACE else 0.dp)
                when (item.type) {
                    "show" -> BrandBadge(MediaKind.TV, item.tmdbId, brandPlace)
                    "movie" -> BrandBadge(MediaKind.MOVIE, item.tmdbId, brandPlace)
                }
                item.episodeBadge?.let { EpisodeBadge(it, Modifier.align(Alignment.TopStart)) }
                item.progress?.let { CardProgress(it) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(item.displayTitle, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PosterRow(
    title: String,
    items: List<PlexItem>,
    settings: AppSettings,
    onOpen: (PlexItem) -> Unit,
    subtitleOf: (PlexItem) -> String = { it.subtitle },
    onLongClick: ((PlexItem) -> Unit)? = null,
) {
    Column(Modifier.padding(bottom = 20.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(start = LocalScreenPadding.current, bottom = 4.dp))
        val state = rememberLazyListState()
        StayAtStart(state, items.firstOrNull()?.ratingKey)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(items, key = { it.ratingKey }) { item ->
                PosterCard(
                    item,
                    settings,
                    onClick = { onOpen(item) },
                    subtitle = subtitleOf(item),
                    onLongClick = onLongClick?.let { { it(item) } },
                )
            }
        }
    }
}

/**
 * Liste restée au début : elle y reste quand son premier élément ([head]) change. Sans cela, Compose garde à
 * l'écran l'ancien premier, et le nouveau arrive caché juste avant lui.
 */
@Composable
internal fun StayAtStart(state: LazyListState, head: Any?) {
    val known = remember(state) { arrayOf(head) }
    SideEffect {
        if (known[0] == head) return@SideEffect
        known[0] = head
        if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
    }
}

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier, loading: Boolean = false, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(LocalScreenPadding.current),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (loading) HomingLoader()
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
        action?.invoke()
    }
}

/** Relance [retry] de temps en temps tant que [failed] et que l'écran est visible : le retour du réseau se voit sans rien toucher. */
@Composable
internal fun AutoRetry(failed: Boolean, retry: suspend () -> Unit) {
    val current by rememberUpdatedState(retry)
    WhileVisibleEffect(failed) {
        while (failed) {
            delay(AUTO_RETRY_MS)
            current()
        }
    }
}

internal const val AUTO_RETRY_MS = 10_000L

/**
 * Chargement en échec, à la place du contenu : la raison en clair et « Réessayer », qui prend le focus sur télé.
 * [onRetry] est aussi relancé tout seul, sauf si l'écran s'en charge déjà.
 */
@Composable
internal fun FailureMessage(text: String, modifier: Modifier = Modifier, autoRetry: Boolean = true, onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    val isPhone = LocalIsPhone.current
    var trying by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!isPhone) focus.requestWhenReady() }
    // Un nouvel échec laisse le même message : le bouton montre au moins que l'essai a eu lieu.
    LaunchedEffect(trying) { if (trying) { delay(1_500); trying = false } }
    AutoRetry(autoRetry) { onRetry() }
    // Flèche de retour d'une fiche : Bas en ramène ici.
    val detailTarget = LocalDetailFocusTarget.current
    DisposableEffect(focus) {
        detailTarget?.value = focus
        onDispose { if (detailTarget?.value == focus) detailTarget.value = null }
    }
    CenterMessage(text, modifier) {
        PillButton(if (trying) "Nouvel essai…" else "Réessayer", { trying = true; onRetry() }, Modifier.focusRequester(focus))
    }
}

/** Petite note posée sur un écran resté utilisable, par exemple pendant une panne de Plex. */
@Composable
internal fun StatusNote(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.CloudOff, contentDescription = null, tint = Palette.Beacon, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
    }
}

/** Animation de chargement maison : les points du logo tournent autour de la maison. */
@Composable
fun HomingLoader(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "homing-loader")
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "turn",
    )
    val festivity = LocalFestiveDay.current?.festivity
    Canvas(modifier.size(120.dp)) { drawHomingMark(turn = turn, festivity = festivity) }
}

/** Horloge discrète façon Plex, à poser en haut à droite. Se remet à l'heure à chaque minute. */
@Composable
fun Clock(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(currentHm()) }
    WhileVisibleEffect {
        while (true) {
            now = currentHm()
            val secondsToNextMinute = 60L - (System.currentTimeMillis() / 1000L % 60L)
            kotlinx.coroutines.delay(secondsToNextMinute.coerceIn(1, 60) * 1000L)
        }
    }
    Text(
        now,
        style = MaterialTheme.typography.titleMedium,
        color = Palette.Text.copy(alpha = 0.85f),
        modifier = modifier,
    )
}

private fun currentHm(): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date())

/** Message d'erreur en français courant : ni code, ni adresse, ni texte technique (ils restent dans le journal d'erreurs). */
fun Throwable.readable(): String = when (this) {
    is java.net.UnknownHostException -> "Serveur introuvable : vérifie l'adresse et la connexion."
    is java.net.SocketTimeoutException -> "Le serveur ne répond pas."
    is java.net.ConnectException -> "Le serveur est injoignable pour le moment."
    is HttpException -> when (code) {
        401, 403 -> "Le serveur refuse l'accès : vérifie les identifiants dans Réglages."
        404 -> "Le serveur ne trouve pas ce qui est demandé."
        429 -> "Trop de demandes d'affilée : réessaie dans une minute."
        in 500..599 -> "Le serveur est en panne pour le moment."
        else -> "Le serveur a refusé la demande."
    }
    // Messages écrits par Homing, déjà en clair.
    is IndexerException, is DelugeException, is TmdbException, is CleartextRefusedException ->
        message?.takeIf { it.isNotBlank() } ?: "Erreur inattendue."
    is java.io.IOException -> "La connexion au serveur a été coupée."
    is kotlinx.serialization.SerializationException -> "Le serveur a envoyé une réponse illisible."
    is IllegalStateException -> message?.takeIf { it.isNotBlank() } ?: "Erreur inattendue."
    else -> "Erreur inattendue."
}

/**
 * Corrige les quelques genres TV que TMDb laisse en anglais même en fr-FR (les autres sont traduits).
 * Renvoie le nom inchangé si aucune correspondance exacte.
 */
private val frGenreFix = mapOf(
    "Action & Adventure" to "Action & Aventure",
    "Sci-Fi & Fantasy" to "Science-Fiction & Fantastique",
    "War & Politics" to "Guerre & Politique",
)

fun frGenre(name: String): String = frGenreFix[name.trim()] ?: name

// --- Squelettes de chargement (shimmer) ---

/**
 * Bloc gris animé d'un balayage clair, pour préfigurer un contenu en cours de chargement. L'animation ne
 * redessine que le bloc, sans recomposition ; sur un appareil d'entrée de gamme, le bloc reste fixe.
 */
@Composable
fun SkeletonBlock(modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    if (LocalApp.current.lowEnd) {
        Box(modifier.clip(shape).background(Palette.Raised))
        return
    }
    val transition = rememberInfiniteTransition(label = "skeleton")
    val p = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Box(
        modifier.clip(shape).drawBehind {
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Palette.Raised, Palette.Line, Palette.Raised),
                    start = Offset(p.value * 640f - 640f, 0f),
                    end = Offset(p.value * 640f, 0f),
                ),
            )
        },
    )
}

/** Squelette de l'accueil du téléphone : des rangées d'affiches grises. */
@Composable
fun HomeSkeleton() = AfterShortDelay {
    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        // Le bouton « Organiser l'accueil » tient dans cette marge.
        Spacer(Modifier.height(68.dp))
        repeat(2) { PosterRowSkeleton() }
    }
}

/** Une facette de filtre : un intitulé fixe à gauche, puis sa rangée de puces qui défile. */
/** Largeur réservée à droite de la rangée du haut pour l'horloge affichée sur la télé. */
internal val ClockGutter = 128.dp

@Composable
internal fun FacetRow(
    label: String,
    modifier: Modifier = Modifier,
    reserveClockGutter: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    // Marge de droite : une gouttière pour l'horloge TV sur la rangée du haut, sinon la marge d'écran.
    // On la pose sur le modifieur (largeur réelle) et pas en contentPadding, sinon des puces non défilées
    // couleraient quand même sous l'horloge.
    val endGutter = if (reserveClockGutter && !LocalIsPhone.current) ClockGutter else LocalScreenPadding.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = Palette.Muted,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = LocalScreenPadding.current, end = 14.dp)
                .width(96.dp),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            // Place pour la puce sélectionnée, qui grossit : sans elle, la première serait rognée à gauche.
            contentPadding = PaddingValues(horizontal = if (LocalIsPhone.current) 0.dp else 6.dp),
            modifier = Modifier.weight(1f).padding(end = endGutter),
        ) { content() }
    }
}

/**
 * Puce de filtre à trois états lisibles : au repos un contour sobre, active un fond ambré discret,
 * et sous le focus de la télécommande un ambre plein. Évite de confondre « sélectionné » et « visé ».
 */
@Composable
internal fun FilterChip(text: String, selected: Boolean, leadingCheck: Boolean = false, onClick: () -> Unit) {
    FocusBox(onClick = onClick, shape = CircleShape, focusedScale = 1.05f) { focused ->
        val background = when {
            focused -> Palette.Focus
            selected -> Palette.Beacon.copy(alpha = 0.16f)
            else -> Color.Transparent
        }
        val outline = when {
            focused -> Color.Transparent
            selected -> Palette.Beacon.copy(alpha = 0.55f)
            else -> Palette.Line
        }
        val foreground = when {
            focused -> Palette.OnFocus
            selected -> Palette.Beacon
            else -> Palette.Muted
        }
        Row(
            Modifier
                .background(background, CircleShape)
                .border(1.dp, outline, CircleShape)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingCheck && selected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = foreground, modifier = Modifier.size(16.dp))
            }
            Text(text, color = foreground, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * Image de fond plein écran. Sur un appareil d'entrée de gamme ([HomingApp.lowEnd]), pas de fondu enchaîné
 * (deux images plein écran superposées pendant 500 ms, à chaque changement de focus) et un décodage en
 * demi-définition : l'image est voilée par les dégradés, la perte de piqué ne se voit pas, et le GPU
 * n'a plus qu'un quart des pixels à téléverser.
 */
@Composable
internal fun BackdropImage(url: String?) {
    val lowEnd = LocalApp.current.lowEnd
    if (lowEnd) {
        if (url != null) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val request = remember(url) {
                coil.request.ImageRequest.Builder(context).data(url).size(960, 540).crossfade(false).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }
    Crossfade(targetState = url, animationSpec = tween(500), label = "backdrop") { current ->
        if (current != null) {
            AsyncImage(
                model = current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
