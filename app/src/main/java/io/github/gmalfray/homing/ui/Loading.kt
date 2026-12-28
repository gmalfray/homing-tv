package io.github.gmalfray.homing.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

// Chargement des écrans : ce qui arrive en retard a déjà sa place, donc rien ne se décale. Les squelettes
// reprennent les dimensions exactes du contenu qu'ils annoncent.

/** Demande le focus image par image, le temps que la cible soit composée et placée. */
internal suspend fun FocusRequester.requestWhenReady(maxFrames: Int = 30) {
    repeat(maxFrames) {
        withFrameNanos { }
        if (runCatching { requestFocus() }.getOrDefault(false)) return
    }
}

/** Hauteur réservée au titre d'une fiche, logo ou texte sur deux lignes. */
internal val TITLE_SLOT_HEIGHT = 112.dp

/** Haut de l'emplacement du titre laissé libre quand rien ne le sépare de la flèche de retour. */
internal val TITLE_UNDER_ARROW = 30.dp

/** Hauteur du titre, un peu plus grande sous la flèche : un titre long y garde ses deux lignes. */
private fun titleSlotHeight(topGap: Dp) = if (topGap > 0.dp) TITLE_SLOT_HEIGHT + 24.dp else TITLE_SLOT_HEIGHT

/** Hauteur réservée à la ligne « marque » d'une fiche (« Film Netflix »), marge comprise. */
internal val BRAND_SLOT_HEIGHT = 36.dp

/** Décalage de ce qui commence en haut à gauche (onglets de saison, affiche, portrait) : la flèche de retour y est posée. */
internal val BACK_ARROW_GUTTER = 32.dp

/** En deçà, un chargement passe inaperçu : un squelette affiché une fraction de seconde clignoterait. */
private const val SKELETON_DELAY_MS = 150L

/** Attente du logo avant d'écrire le titre en toutes lettres. */
private const val LOGO_WAIT_MS = 600L

/** N'affiche [content] que si le chargement dure. */
@Composable
internal fun AfterShortDelay(content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SKELETON_DELAY_MS)
        visible = true
    }
    if (visible) content()
}

/**
 * Vrai dès que [ready] l'est et que le haut de l'écran est affiché. Sert aux rangées qui arrivent en retard
 * au milieu d'une page : elles ne s'insèrent jamais sous les yeux de quelqu'un qui a déjà défilé. Une fois
 * montrée, la rangée le reste.
 */
@Composable
internal fun rememberShownAtTop(key: Any?, ready: Boolean, atTop: () -> Boolean): Boolean {
    var shown by remember(key) { mutableStateOf(ready) }
    LaunchedEffect(key, ready) {
        if (ready && !shown) {
            snapshotFlow { atTop() }.first { it }
            shown = true
        }
    }
    return shown && ready
}

/**
 * Titre d'une fiche dans un emplacement de hauteur fixe : son logo s'il existe, sinon son nom en gros. Le nom
 * n'est écrit que si le logo manque ou tarde ([pending]), pour ne pas passer de l'un à l'autre à l'ouverture.
 */
@Composable
internal fun TitleSlot(title: String, logoUrl: String?, pending: Boolean, centered: Boolean = false, modifier: Modifier = Modifier, topGap: Dp = 0.dp) {
    Box(modifier.fillMaxWidth().height(titleSlotHeight(topGap)).padding(top = topGap)) {
        val place = if (centered) Alignment.BottomCenter else Alignment.BottomStart
        LogoOrText(title, logoUrl, pending, Modifier.fillMaxWidth(if (centered) 0.86f else 0.95f).height(TITLE_SLOT_HEIGHT), Modifier.fillMaxSize(), place, place) {
            Text(
                title,
                style = MaterialTheme.typography.displaySmall,
                color = Palette.Text,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Logo d'un titre, ou son nom ([text]). Le nom n'est écrit que si le logo manque ou tarde, puis il reste jusqu'à ce
 * que l'image du logo soit vraiment là : jamais de vide entre les deux. [pending] : on cherche encore le logo.
 */
@Composable
internal fun LogoOrText(
    title: String,
    logoUrl: Any?,
    pending: Boolean,
    logoModifier: Modifier,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomStart,
    logoAlignment: Alignment = alignment,
    text: @Composable () -> Unit,
) {
    var failed by remember(logoUrl) { mutableStateOf(false) }
    var loaded by remember(logoUrl) { mutableStateOf(false) }
    var waited by remember(title) { mutableStateOf(!pending && logoUrl == null) }
    LaunchedEffect(title) {
        delay(LOGO_WAIT_MS)
        waited = true
    }
    val logo = logoUrl?.takeIf { !failed }
    val asText = if (logo == null) !pending || waited else waited && !loaded
    val logoAlpha by animateFloatAsState(if (asText) 0f else 1f, tween(if (LocalApp.current.lowEnd) 0 else 200), label = "titre")
    Box(modifier, contentAlignment = alignment) {
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = logoAlignment,
                onSuccess = { loaded = true },
                onError = { failed = true },
                modifier = logoModifier.graphicsLayer { alpha = logoAlpha },
            )
        }
        if (asText || logoAlpha < 1f) Box(Modifier.graphicsLayer { alpha = 1f - logoAlpha }) { text() }
    }
}

/** Le titre d'une fiche en cours de chargement : son logo s'il est déjà connu, sinon un bloc à sa place. */
@Composable
private fun TitleSkeleton(title: String?, logoUrl: String?, centered: Boolean = false, topGap: Dp = 0.dp) {
    if (title != null && logoUrl != null) {
        TitleSlot(title, logoUrl, pending = false, centered = centered, topGap = topGap)
    } else {
        Box(Modifier.fillMaxWidth().height(titleSlotHeight(topGap)), contentAlignment = if (centered) Alignment.BottomCenter else Alignment.BottomStart) {
            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(48.dp))
        }
    }
}

/** Lignes de texte grises, à l'interligne du résumé d'une fiche. */
@Composable
private fun TextSkeleton(lines: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        repeat(lines) { i -> SkeletonBlock(Modifier.fillMaxWidth(if (i == lines - 1) 0.6f else 1f).height(14.dp)) }
    }
}

@Composable
private fun ActionsSkeleton(count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(count) { SkeletonBlock(Modifier.size(54.dp), CircleShape) }
    }
}

/** Squelette d'une fiche de la bibliothèque : mêmes marges et mêmes hauteurs que la fiche elle-même. */
@Composable
internal fun PlexDetailSkeleton(isPhone: Boolean, isShow: Boolean, hasSeasonTabs: Boolean, title: String?, logoUrl: String?, summary: String?) = AfterShortDelay {
    val pad = LocalScreenPadding.current
    if (isPhone) {
        PhoneDetailSkeleton(title, logoUrl)
    } else {
        Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
            Column(Modifier.fillMaxWidth(0.72f).padding(horizontal = pad)) {
                if (hasSeasonTabs) {
                    Row(Modifier.padding(start = BACK_ARROW_GUTTER, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(3) { SkeletonBlock(Modifier.width(110.dp).height(36.dp), RoundedCornerShape(10.dp)) }
                    }
                }
                TitleSkeleton(title, logoUrl, topGap = if (hasSeasonTabs) 0.dp else TITLE_UNDER_ARROW)
                SkeletonBlock(Modifier.padding(top = 14.dp).width(280.dp).height(22.dp))
                SkeletonBlock(Modifier.padding(top = 12.dp).width(320.dp).height(32.dp))
                if (summary.isNullOrBlank()) {
                    Column(Modifier.padding(top = 18.dp)) { TextSkeleton(4) }
                } else {
                    // Résumé déjà connu par la liste d'origine : à sa place, avec son vrai nombre de lignes.
                    Text(summary, style = MaterialTheme.typography.bodyLarge, color = Palette.Text.copy(alpha = 0.80f), maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.dp))
                }
                Box(Modifier.padding(top = 20.dp)) { ActionsSkeleton(if (isShow) 2 else 4) }
            }
        }
    }
}

@Composable
private fun PhoneDetailSkeleton(title: String?, logoUrl: String?) {
    val heroHeight = LocalConfiguration.current.screenHeightDp.dp * 0.6f
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().height(heroHeight).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TitleSkeleton(title, logoUrl, centered = true)
            SkeletonBlock(Modifier.padding(top = 10.dp).width(200.dp).height(22.dp))
            SkeletonBlock(Modifier.padding(top = 12.dp).width(240.dp).height(32.dp))
        }
        Column(Modifier.padding(horizontal = LocalScreenPadding.current).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SkeletonBlock(Modifier.fillMaxWidth().height(54.dp), RoundedCornerShape(14.dp))
            TextSkeleton(4)
        }
    }
}

/**
 * Image d'en-tête d'une fiche sur téléphone : pleine largeur en 16:9, sans dépasser 60 % de la hauteur, pour
 * laisser voir le titre quand le téléphone est à l'horizontale.
 */
@Composable
internal fun Modifier.phoneArtwork(): Modifier = fillMaxWidth().height(phoneArtworkHeight())

/** Hauteur de cette image. */
@Composable
internal fun phoneArtworkHeight(): Dp {
    val screen = LocalConfiguration.current
    return minOf(screen.screenWidthDp * 9f / 16f, screen.screenHeightDp * 0.6f).dp
}

/** Squelette d'une fiche TMDb (Nouveautés, titres associés) : affiche à gauche, infos à droite. */
@Composable
internal fun TmdbDetailSkeleton(isPhone: Boolean) = AfterShortDelay {
    val pad = LocalScreenPadding.current
    val infos: @Composable ColumnScope.() -> Unit = {
        TitleSkeleton(null, null)
        SkeletonBlock(Modifier.padding(top = 8.dp).width(260.dp).height(22.dp))
        SkeletonBlock(Modifier.padding(top = 12.dp).width(200.dp).height(32.dp))
        Box(Modifier.padding(top = 20.dp)) { ActionsSkeleton(3) }
        Column(Modifier.padding(top = 20.dp)) { TextSkeleton(4) }
    }
    if (isPhone) {
        Column {
            SkeletonBlock(Modifier.phoneArtwork(), RoundedCornerShape(0.dp))
            Column(Modifier.padding(horizontal = pad).padding(top = 12.dp), content = infos)
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(start = pad + BACK_ARROW_GUTTER, end = pad).padding(top = 40.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            SkeletonBlock(Modifier.width(220.dp).aspectRatio(2f / 3f), RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f), content = infos)
        }
    }
}

/** Squelette de la page d'un acteur : portrait, nom, biographie puis filmographie. */
@Composable
internal fun ActorSkeleton(isPhone: Boolean, name: String, topPadding: Dp) = AfterShortDelay {
    Column(Modifier.fillMaxSize().padding(top = topPadding)) {
        val pad = LocalScreenPadding.current
        Row(Modifier.padding(start = if (isPhone) pad else pad + BACK_ARROW_GUTTER, end = pad), horizontalArrangement = Arrangement.spacedBy(if (isPhone) 20.dp else 32.dp)) {
            SkeletonBlock(Modifier.width(if (isPhone) 140.dp else 200.dp).aspectRatio(2f / 3f), RoundedCornerShape(12.dp))
            Column(Modifier.fillMaxWidth(if (isPhone) 1f else 0.8f)) {
                Text(
                    name,
                    style = if (isPhone) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                    color = Palette.Text,
                    maxLines = if (isPhone) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                SkeletonBlock(Modifier.padding(top = 6.dp).width(90.dp).height(22.dp))
                SkeletonBlock(Modifier.padding(top = 12.dp).width(200.dp).height(20.dp))
                if (!isPhone) Column(Modifier.padding(top = 40.dp)) { TextSkeleton(5) }
            }
        }
        Box(Modifier.padding(top = 24.dp)) { PosterRowSkeleton() }
    }
}

/** Une rangée d'affiches en attente : même hauteur que [TmdbRow] et [PosterRow]. */
@Composable
internal fun PosterRowSkeleton() {
    Column(Modifier.padding(bottom = 20.dp)) {
        SkeletonBlock(Modifier.padding(start = LocalScreenPadding.current, bottom = 4.dp).width(180.dp).height(28.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            userScrollEnabled = false,
        ) {
            items(6) { PosterSkeleton(Modifier.width(150.dp)) }
        }
    }
}

@Composable
private fun PosterSkeleton(modifier: Modifier) {
    Column(modifier) {
        SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(2f / 3f), RoundedCornerShape(12.dp))
        SkeletonBlock(Modifier.padding(top = 14.dp).fillMaxWidth(0.8f).height(14.dp))
        SkeletonBlock(Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth(0.4f).height(12.dp))
    }
}

/** Visages en attente de la distribution : même hauteur que la rangée « Distribution et équipe ». */
@Composable
internal fun CastRowSkeleton() {
    LazyRow(
        contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        userScrollEnabled = false,
    ) {
        items(7) {
            Column(Modifier.width(130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SkeletonBlock(Modifier.size(120.dp), CircleShape)
                // Le nom puis le rôle, sur leurs deux lignes.
                Text("", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
                Text("", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Grille d'affiches d'une bibliothèque en attente. */
@Composable
internal fun PosterGridSkeleton() = AfterShortDelay {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 8.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        userScrollEnabled = false,
    ) {
        items(18) { PosterSkeleton(Modifier.fillMaxWidth()) }
    }
}

/** Écran d'une bibliothèque dont on attend la liste : la place des filtres, puis la grille. */
@Composable
internal fun LibrarySkeleton() {
    Box(Modifier.fillMaxSize().padding(top = 122.dp)) { PosterGridSkeleton() }
}

/** Liste de cartes pleine largeur en attente (Téléchargements auto, Téléchargements). */
@Composable
internal fun CardListSkeleton(cardHeight: Dp, modifier: Modifier = Modifier) = AfterShortDelay {
    Column(modifier.fillMaxSize().padding(horizontal = LocalScreenPadding.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(4) { SkeletonBlock(Modifier.fillMaxWidth().height(cardHeight), RoundedCornerShape(14.dp)) }
    }
}

/** Fond d'une carte en attente, sans animation : un repère de place, pas un second squelette. */
@Composable
internal fun ReservedCard(height: Dp, text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = LocalScreenPadding.current, vertical = 8.dp).height(height)
            .clip(RoundedCornerShape(16.dp)).background(Palette.Surface.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
    }
}
