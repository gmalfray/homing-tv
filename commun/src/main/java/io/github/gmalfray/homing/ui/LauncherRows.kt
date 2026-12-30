package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.data.reported
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.freebox.FbxLiveItem
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.data.tmdb.ReleaseStep
import io.github.gmalfray.homing.data.tmdb.UpcomingReleases
import io.github.gmalfray.homing.data.tmdb.isoDate
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbNextEpisode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Emplacement d'une rangée pas encore prête : mêmes dimensions et même teinte de carte que la vraie, qui
 * prend sa place sans que rien ne bouge. Volontairement immobile (pas de reflet animé) pour les petites box.
 */
@Composable
internal fun WaitingRail() {
    val layout = rememberRailLayout()
    val pad = LocalScreenPadding.current
    Column(Modifier.padding(bottom = 18.dp)) {
        Box(Modifier.padding(start = pad, bottom = 2.dp), contentAlignment = Alignment.CenterStart) {
            // Texte vide : réserve exactement la hauteur du titre.
            Text("", style = MaterialTheme.typography.titleMedium)
            Box(Modifier.width(170.dp).height(14.dp).background(TvPalette.Card, RoundedCornerShape(4.dp)))
        }
        Row(
            Modifier.fillMaxWidth().wrapContentWidth(Alignment.Start, unbounded = true)
                .padding(horizontal = pad, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(RAIL_SPACING),
        ) {
            repeat(layout.count) { Box(Modifier.width(layout.cardWidth).aspectRatio(16f / 9f).background(TvPalette.Card, RoundedCornerShape(12.dp))) }
        }
    }
}

/** Dernière carte du launcher à avoir eu le focus, pour y revenir depuis le bouton son de l'aperçu. */
internal class LastCard {
    var requester: FocusRequester? = null

    /** Rangée de cette carte, pour passer à la suivante sans la télécommande. */
    var rail: RailWalk? = null
}

/** Rangée parcourue toute seule : son nombre de cartes, et le passage de la sélection à la suivante (la première après la dernière). */
internal class RailWalk(val cards: () -> Int, val selectNext: suspend () -> Boolean)

internal val LocalLastCard = staticCompositionLocalOf { LastCard() }

/** Carte 16:9 d'une rangée ; elle se signale à [LocalLastCard] quand elle prend le focus. */
@Composable
private fun RailCard(onClick: () -> Unit, onFocus: () -> Unit, onLongClick: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit) {
    val last = LocalLastCard.current
    val requester = remember { FocusRequester() }
    val width = rememberRailLayout().cardWidth
    DisposableEffect(last) { onDispose { if (last.requester === requester) last.requester = null } }
    FocusBox(
        onClick = onClick,
        onFocus = { last.requester = requester; onFocus() },
        onLongClick = onLongClick,
        focusBorderColor = TvPalette.Focus,
        modifier = Modifier.snowCap().focusRequester(requester).width(width).aspectRatio(16f / 9f),
    ) { content() }
}

/** Image de fond d'une carte : apparaît en fondu (sauf appareil d'entrée de gamme ou image déjà en mémoire). */
@Composable
private fun CardImage(url: String?, description: String) {
    val request = rememberFadingImage(url, fade = !LocalApp.current.lowEnd)
    AsyncImage(model = request, contentDescription = description, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

/**
 * Titre d'une carte, en bas à gauche : le logo-titre du média, sinon son nom en texte. [known] est le logo déjà
 * connu ; à défaut [resolve] le cherche. Le nom n'apparaît qu'en l'absence de logo ou si la réponse tarde, pour
 * ne pas voir un texte aussitôt remplacé par un logo. Sans [showLogo] (recherche), toujours le nom.
 */
@Composable
private fun BoxScope.CardTitle(title: String, key: String, known: String?, showLogo: Boolean, textWidth: Float = 0.92f, lift: Dp = 0.dp, resolve: suspend () -> String?) {
    var logo by remember(key) { mutableStateOf(known.takeIf { showLogo }) }
    var showText by remember(key) { mutableStateOf(!showLogo) }
    LaunchedEffect(key) {
        if (!showLogo || logo != null) return@LaunchedEffect
        val found = async { runCatching { resolve() }.getOrNull() }
        if (withTimeoutOrNull(CARD_LOGO_WAIT_MS) { found.join() } == null) showText = true
        logo = found.await()
        if (logo == null) showText = true
    }
    val shown = logo
    if (shown != null) {
        AsyncImage(
            model = shown,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            // Logo illisible ou introuvable : on revient au nom en texte.
            onError = { logo = null; showText = true },
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = lift).padding(10.dp).fillMaxWidth(0.74f).heightIn(max = 34.dp),
        )
    } else if (showText) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = lift).padding(10.dp).fillMaxWidth(textWidth),
        )
    }
}

/** Temps laissé au logo-titre d'une carte avant d'afficher le nom en texte. */
private const val CARD_LOGO_WAIT_MS = 600L

// --- Rangées de contenu en cartes paysage 16:9 ---

@Composable
internal fun LandscapeRow(
    title: String,
    items: List<PlexItem>,
    settings: AppSettings,
    onOpen: (PlexItem) -> Unit,
    onFocus: (PlexItem) -> Unit,
    onLongClick: ((PlexItem) -> Unit)? = null,
    pinHead: Boolean = false,
    progressOf: (PlexItem) -> Float? = { null },
    cornerOf: (PlexItem) -> String? = { it.episodeBadge },
    showLogos: Boolean = true,
) {
    LauncherRail(title, items, { it.ratingKey }, pinHead) { item ->
        LandscapeCard(
            item = item,
            title = item.displayTitle,
            imageUrl = PlexClient.imageUrl(settings, item.backdropPath ?: item.posterPath, 480, 270),
            progress = progressOf(item),
            corner = cornerOf(item),
            showLogo = showLogos,
            onClick = { onOpen(item) },
            onFocus = { onFocus(item) },
            onLongClick = onLongClick?.let { { it(item) } },
        )
    }
}

@Composable
private fun LandscapeCard(
    item: PlexItem,
    title: String,
    imageUrl: String?,
    progress: Float?,
    corner: String?,
    showLogo: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    // Le logo de Plex n'est pas posé d'office : il peut porter le titre québécois. Résolu une fois, puis gardé.
    val app = LocalApp.current
    RailCard(onClick, onFocus, onLongClick) {
        Box(Modifier.fillMaxSize().background(TvPalette.Card)) {
            CardImage(imageUrl, title)
            // Titre en surimpression, comme sur les fiches détail : le logo (« title treatment ») du média si
            // Plex en a un, sinon son nom en texte. Dégradé sous le titre pour la lisibilité sur image claire.
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.6f)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))),
            )
            val started = progress != null && progress > 0f
            CardTitle(title, item.ratingKey, app.knownRailLogo(item), showLogo, lift = if (started) CARD_PROGRESS_SPACE else 0.dp) { app.railTitleLogo(item) }
            // Badge « à voir » en coin, façon Plex : nombre d'épisodes non vus d'une série ou d'une saison.
            item.unwatchedLeafCount?.let { count ->
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
            // Repère en coin, en transparence : l'épisode qu'on reprend (« S3 · E4 »), ou l'année dans la recherche.
            corner?.let { CornerLabel(it, Modifier.align(Alignment.TopStart)) }
            if (progress != null && started) CardProgress(progress, Color.White)
        }
    }
}

@Composable
private fun CornerLabel(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier.padding(6.dp)
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

// --- Rangées TMDb en cartes paysage 16:9 (Nouveautés, Tendances, Cinéma) ---
// Même gabarit 16:9 que les rangées Plex, pour ne pas jurer avec elles ni dépasser sous le hero compact
// (les affiches portrait 2:3 étaient trop hautes et se faisaient couper). Fond = image large (backdrop),
// logo-titre TMDb demandé carte par carte, seulement pour les cartes affichées, puis gardé en mémoire.

@Composable
internal fun TmdbLandscapeRow(
    title: String,
    items: List<TmdbItem>,
    onOpen: (TmdbItem) -> Unit,
    onFocus: (TmdbItem) -> Unit,
    pinHead: Boolean = false,
    cornerOf: (TmdbItem) -> String? = { null },
    badgeOf: (TmdbItem) -> LibraryBadge? = { null },
    showLogos: Boolean = true,
) {
    LauncherRail(title, items, { "${it.kind.path}:${it.id}" }, pinHead) { item ->
        TmdbLandscapeCard(item, onClick = { onOpen(item) }, onFocus = { onFocus(item) }, corner = cornerOf(item), badge = badgeOf(item), showLogo = showLogos)
    }
}

@Composable
private fun TmdbLandscapeCard(
    item: TmdbItem,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    corner: String? = null,
    badge: LibraryBadge? = null,
    showLogo: Boolean = true,
) {
    val app = LocalApp.current
    RailCard(onClick, onFocus) {
        Box(Modifier.fillMaxSize().background(TvPalette.Card)) {
            CardImage(TmdbClient.backdrop(item.backdropPath, "w780") ?: TmdbClient.poster(item.posterPath, "w342"), item.displayTitle)
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.6f)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))),
            )
            // La pastille occupe le coin en bas à droite : le titre s'arrête avant.
            CardTitle(item.displayTitle, "${item.kind.path}:${item.id}", app.knownRailLogo(item), showLogo, textWidth = if (badge == null) 0.92f else 0.74f) { app.railTitleLogo(item) }
            corner?.let { CornerLabel(it, Modifier.align(Alignment.TopStart)) }
            badge?.let { LibraryBadgeView(it, Modifier.align(Alignment.BottomEnd)) }
        }
    }
}

// --- Rangées « Téléchargements auto à venir » (titres suivis) et « Sorties à venir » (toutes les sorties) ---

/** Date au format ISO (AAAA-MM-JJ) dans le cache disque. */
internal object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

/** Un prochain épisode à diffuser, ou une sortie ([label] : « Cinéma », « Première »), avec sa date, pour les rangées « Téléchargements auto à venir » et « Sorties à venir ». */
@Serializable
internal data class UpcomingItem(
    val tmdbId: Int,
    val plexRatingKey: String?,
    val showTitle: String,
    val episode: TmdbNextEpisode?,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val imageUrl: String?,
    val kind: MediaKind = MediaKind.TV,
    val label: String? = null,
    val overview: String? = null,
) {
    val openRoute: String
        get() = plexRatingKey?.let { "details/$it" } ?: "discover/${kind.path}/$tmdbId"

    val key: String
        get() = "${kind.path}-$tmdbId-${episode?.seasonNumber}-${episode?.episodeNumber}"

    /** Ce qui sort : « S2 E3 · Titre », « Cinéma »… */
    val caption: String
        get() = episode?.let { ep -> "S${ep.seasonNumber} E${ep.episodeNumber}" + (ep.name?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") }
            ?: label.orEmpty()
}

/**
 * Agrège ce qui arrive parmi les titres suivis qui ont un identifiant TMDb : prochain épisode (ou première) d'une
 * série, prochaine sortie d'un film. Trié par date, le plus proche d'abord.
 */
internal suspend fun loadUpcoming(app: HomingApp, settings: AppSettings): List<UpcomingItem> {
    val entries = runCatching { app.trackingRepo.entries() }.reported("Launcher · Téléchargements auto").getOrDefault(emptyList())
    val today = LocalDate.now()
    return coroutineScope {
        entries.map { e ->
            async {
                val tmdbId = TrackedShow.tmdbIdOf(e.key) ?: return@async null
                val kind = if (TrackedShow.isMovieKey(e.key)) MediaKind.MOVIE else MediaKind.TV
                val item = runCatching { app.tmdb.detail(kind, tmdbId) }.reported("Launcher · TMDb detail").getOrNull()
                    ?: return@async null
                val next = item.nextEpisodeToAir
                if (kind == MediaKind.MOVIE || next == null) {
                    val (label, date) = nextRelease(item, today) ?: return@async null
                    val image = TmdbClient.backdrop(item.backdropPath, "w780") ?: TmdbClient.poster(e.tmdbPoster)
                    return@async UpcomingItem(tmdbId, e.plexRatingKey, e.title, null, date, image, kind, label)
                }
                val date = isoDate(next.airDate) ?: return@async null
                if (date.isBefore(today)) return@async null
                val image = TmdbClient.still(next.stillPath)
                    ?: TmdbClient.poster(e.tmdbPoster)
                    ?: e.plexThumb?.let { PlexClient.imageUrl(settings, it, 480, 270) }
                UpcomingItem(tmdbId, e.plexRatingKey, e.title, next, date, image)
            }
        }.awaitAll().filterNotNull().sortedBy { it.date }
    }
}

/** Nombre de titres de la rangée « Sorties à venir » : l'écran du même nom les montre tous. */
private const val RELEASES_SHOWN = 20

/**
 * Rangée « Sorties à venir » : les plus attendus parmi les films et les nouvelles séries, par date. Un film attendu au
 * cinéma puis en numérique n'y est qu'une fois, à sa première date.
 */
internal fun releasesRail(releases: UpcomingReleases, today: LocalDate): List<UpcomingItem> =
    listOf(ReleaseStep.CINEMA.label to releases.cinema, ReleaseStep.DIGITAL.label to releases.digital, "Première" to releases.shows)
        .flatMap { (label, items) -> items.mapNotNull { item -> isoDate(item.releaseDate ?: item.firstAirDate)?.let { Triple(item, label, it) } } }
        .filter { (_, _, date) -> !date.isBefore(today) }
        .sortedBy { (_, _, date) -> date }
        .distinctBy { (item) -> item.kind to item.id }
        .sortedByDescending { (item) -> item.popularity }
        .take(RELEASES_SHOWN)
        .sortedBy { (_, _, date) -> date }
        .map { (item, label, date) ->
            val image = TmdbClient.backdrop(item.backdropPath, "w780") ?: TmdbClient.poster(item.posterPath)
            UpcomingItem(item.id, null, item.displayTitle, null, date, image, item.kind, label, item.overview)
        }

/** Prochaine étape de la sortie d'un titre et sa date, ou null si rien n'est annoncé. */
internal fun nextRelease(item: TmdbItem, today: LocalDate): Pair<String, LocalDate>? {
    if (item.kind == MediaKind.TV) return item.firstRelease?.takeIf { !it.isBefore(today) }?.let { "Première" to it }
    return item.frenchReleases.filter { !it.second.isBefore(today) }.minByOrNull { it.second }?.let { (step, date) -> step.label to date }
        ?: item.firstRelease?.takeIf { !it.isBefore(today) }?.let { "Sortie" to it }
}

@Composable
internal fun UpcomingRow(title: String, items: List<UpcomingItem>, onOpen: (UpcomingItem) -> Unit, onFocus: (UpcomingItem) -> Unit = {}, pinHead: Boolean = false, isFollowed: (UpcomingItem) -> Boolean = { false }) {
    LauncherRail(title, items, { it.key }, pinHead) { item ->
        UpcomingCard(item, onClick = { onOpen(item) }, onFocus = { onFocus(item) }, followed = isFollowed(item))
    }
}

@Composable
private fun UpcomingCard(item: UpcomingItem, onClick: () -> Unit, onFocus: () -> Unit, followed: Boolean) {
    RailCard(onClick, onFocus) {
        Box(Modifier.fillMaxSize().background(TvPalette.Card)) {
            CardImage(item.imageUrl, item.showTitle)
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.6f)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))),
            )
            // Date de diffusion, bien en évidence.
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Palette.Beacon, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(formatUpcomingDate(item.date), style = MaterialTheme.typography.labelMedium, color = Palette.OnBeacon, fontWeight = FontWeight.SemiBold)
            }
            if (followed) LibraryBadgeView(LibraryBadge.FOLLOWED, Modifier.align(Alignment.BottomEnd))
            // L'horloge occupe le coin en bas à droite : le texte s'arrête avant.
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth(if (followed) 0.8f else 0.95f)) {
                Text(item.showTitle, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.caption, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Date courte en français, avec raccourcis « Aujourd'hui » / « Demain » pour les plus proches. */
private fun formatUpcomingDate(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "Aujourd'hui"
        today.plusDays(1) -> "Demain"
        else -> date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)).replaceFirstChar { it.uppercase() }
    }
}

// --- Rangée « En ce moment à la TV » : direct Freebox ---

@Composable
internal fun LiveTvRow(items: List<FbxLiveItem>, onOpen: (FbxLiveItem) -> Unit, onFocus: (FbxLiveItem) -> Unit, pinHead: Boolean = false) {
    LauncherRail(LIVE_TITLE, items, { it.channel }, pinHead) { item ->
        LiveTvCard(item, onClick = { onOpen(item) }, onFocus = { onFocus(item) })
    }
}

@Composable
private fun LiveTvCard(item: FbxLiveItem, onClick: () -> Unit, onFocus: () -> Unit) {
    RailCard(onClick, onFocus) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color(0xFF2A2D36), 1f to Color(0xFF121318)),
            ),
        ) {
            if (item.picture != null) {
                CardImage(item.picture, item.title)
            }
            // Dégradé pour garder logo et titre lisibles par-dessus l'image.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f)),
                ),
            )
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.channel,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(28.dp).widthIn(max = 76.dp)
                        .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 4.dp),
                ) {
                    Box(Modifier.size(7.dp).background(Color(0xFFE2504B), CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text("EN DIRECT", style = MaterialTheme.typography.labelSmall, color = Color.White, letterSpacing = 0.6.sp)
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 8.dp).fillMaxWidth()) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp,
                )
                item.subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                if (item.durationSec > 0) {
                    Box(
                        Modifier.padding(top = 5.dp).fillMaxWidth().height(3.dp)
                            .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(2.dp)),
                    ) {
                        Box(Modifier.fillMaxWidth(item.progress).fillMaxHeight().background(Palette.Beacon, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
    }
}

// --- Helpers rangées ---

