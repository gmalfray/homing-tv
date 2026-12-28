package io.github.gmalfray.homing.ui

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gmalfray.homing.data.reported
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.downloadsOf
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.watchlist.WatchlistTitle
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbEpisode
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbReview
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.data.tracking.episodeKey
import io.github.gmalfray.homing.data.tracking.isFrenchDub
import io.github.gmalfray.homing.data.tracking.missingSeasonEpisodes
import io.github.gmalfray.homing.data.tracking.showPacks
import io.github.gmalfray.homing.formatDuration
import io.github.gmalfray.homing.formatSize
import kotlinx.coroutines.launch

@Composable
fun DetailsScreen(
    settings: AppSettings,
    ratingKey: String,
    onPlay: (ratingKey: String, resume: Boolean) -> Unit,
    onShuffle: (episodeKey: String) -> Unit,
    onOpen: (String) -> Unit,
    onOpenActor: (String) -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit = { _, _ -> },
) {
    val app = LocalApp.current
    // État et chargements dans un ViewModel propre à cette fiche (voir DetailsViewModel) : au retour d'une
    // lecture ou d'une fiche associée, tout est déjà là et seul l'état Plex est rafraîchi.
    val model: DetailsViewModel = viewModel(key = "details:${settings.plexServerUrl}:$ratingKey") { DetailsViewModel(app, ratingKey, settings.plexServerUrl) }
    val state = model.state
    val item = state.item
    val error = state.error
    LifecycleResumeEffect(ratingKey) {
        model.refresh(settings)
        onPauseOrDispose { }
    }

    val version by remember(settings.plexServerName, ratingKey) { app.versions.chosen(settings, ratingKey) }.collectAsStateWithLifecycle(null)

    val isPhone = LocalIsPhone.current
    // Le fond est posé dès l'ouverture (connu par la liste d'origine) et reste en place quand la fiche arrive.
    Box(Modifier.fillMaxSize().background(Palette.Night)) {
        val backdrop = (item ?: model.preview)?.backdropPath
        if (!isPhone) Backdrop(PlexClient.imageUrl(settings, backdrop, 1280, 720))
        when {
            item != null -> DetailsContent(settings, model, item.withVersion(version), onPlay, onShuffle, onOpen, onOpenActor, onOpenDiscover)
            error != null -> FailureMessage(error) { model.refresh(settings) }
            else -> PlexDetailSkeleton(
                isPhone,
                isShow = model.preview?.type == "show",
                hasSeasonTabs = model.preview?.type == "show" && (model.preview.childCount ?: 0) > 1,
                title = model.preview?.displayTitle,
                logoUrl = model.preview?.let { LocalApp.current.knownRailLogo(it) },
                summary = model.preview?.summary,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DetailsContent(
    settings: AppSettings,
    model: DetailsViewModel,
    current: PlexItem,
    onPlay: (ratingKey: String, resume: Boolean) -> Unit,
    onShuffle: (episodeKey: String) -> Unit,
    onOpen: (String) -> Unit,
    onOpenActor: (String) -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val isPhone = LocalIsPhone.current
    val ratingKey = current.ratingKey
    val state = model.state
    val related = state.related
    val followed = rememberFollowed()
    val relatedInLibrary = state.relatedInLibrary
    val reviews = state.reviews
    val seasons = state.seasons
    val selectedSeason = state.selectedSeason
    val episodes = state.episodes
    val showReleases = state.showReleases
    val seasonStills = state.seasonStills
    var pickedRelease by remember(ratingKey) { mutableStateOf<Release?>(null) }
    var downloadNotice by remember(ratingKey) { mutableStateOf<String?>(null) }
    var showAgeInfo by remember(ratingKey) { mutableStateOf(false) }
    // Première action de la fiche (lecture, ou bande-annonce d'une série) : elle prend le focus à l'ouverture.
    val playFocus = remember { FocusRequester() }
    val hasActions = current.isPlayable || (current.type == "show" && (current.shuffles || settings.tmdbReady || (settings.indexerReady && settings.delugeReady)))
    // La fleche de retour (en surimpression) renvoie sur les actions via Bas/Droite, pour ne pas rester
    // coince dessus. Sans action (fiche d'une saison), c'est le contenu qui le prend.
    val contentFocus = remember { FocusRequester() }
    val startFocus = if (hasActions) playFocus else contentFocus
    val detailTarget = LocalDetailFocusTarget.current
    DisposableEffect(startFocus) {
        detailTarget?.value = startFocus
        onDispose { if (detailTarget?.value == startFocus) detailTarget.value = null }
    }
    val scrollState = rememberScrollState()
    val underArrowPx = with(LocalDensity.current) { phoneHeroHeight().toPx() } * 0.5f - phoneBarHeightPx()
    // Sur téléphone, la flèche reste sur l'image tant que le titre n'arrive pas dessous.
    HideClockWhen { scrollState.value > if (isPhone) underArrowPx.toInt() else 0 }
    // Choisir une saison recharge les épisodes plus bas (hors écran). Comme Plex met sa liste juste sous le
    // sélecteur, on fait défiler jusqu'aux épisodes dès qu'ils sont là, pour que le clic se voie. Sur la télé,
    // le focus y descend aussi : Bas et Droite parcourent les épisodes au lieu de repartir du haut.
    val episodesBring = remember { BringIntoViewRequester() }
    val episodesFocus = remember { FocusRequester() }
    var goToEpisodes by remember(ratingKey) { mutableStateOf(false) }
    val episodesReady = episodes.isNotEmpty() && episodes.first().parentRatingKey.let { it == null || it == selectedSeason }
    LaunchedEffect(goToEpisodes, episodesReady) {
        if (!goToEpisodes || !episodesReady) return@LaunchedEffect
        if (!isPhone) episodesFocus.requestWhenReady()
        runCatching { episodesBring.bringIntoView() }
        goToEpisodes = false
    }
    // Vrai tant que le focus est dans le haut de la fiche (onglets de saison ou actions).
    val headFocused = remember { mutableStateOf(false) }
    // Sur la télé, le contenu au-dessus des boutons (logo, infos) n'est pas focalisable : en remontant, le
    // focus cale le premier bouton en haut de l'écran et recoupe le logo. On force donc le retour en haut dès
    // que les actions prennent le focus (à l'ouverture comme au retour par le haut), le temps que passe le
    // défilement automatique du focus ; on s'arrête net s'il repart plus bas, pour ne pas le contrarier.
    val scrollToTop: () -> Unit = {
        if (!isPhone) scope.launch {
            repeat(5) {
                kotlinx.coroutines.delay(40)
                if (headFocused.value && scrollState.value != 0) runCatching { scrollState.scrollTo(0) }
            }
        }
    }
    // Focus de départ à la première ouverture ; au retour d'un écran empilé, il revient où il était et la
    // page ne remonte pas.
    val returnFocus = rememberReturnFocus()
    LaunchedEffect(ratingKey) {
        if (!returnFocus.awaitRestored()) startFocus.requestWhenReady()
    }
    val onToggleWatched: () -> Unit = { model.toggleWatched(settings) }
    val logoUrl = state.logoUrl
    val logoPending = state.logoPending

    // Épisodes de la saison affichée présents sur l'indexeur mais pas dans la bibliothèque, VF d'abord.
    // La seedbox (Deluge) sert d'état partagé : un épisode déjà en cours de téléchargement, lancé ici
    // ou depuis un autre appareil, est exclu pour éviter un doublon. Seuls comptent les torrents de cette série.
    val downloads by app.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val seasonNum = episodes.firstOrNull()?.parentIndex
    val showTorrents = remember(downloads, showReleases, current.displayTitle) { downloadsOf(downloads, listOf(current.displayTitle), showReleases.orEmpty()) }
    val missingEpisodes: List<MissingEpisode> = run {
        val rels = showReleases.orEmpty()
        if (seasonNum == null || rels.isEmpty()) return@run emptyList()
        // La saison entière, ou la série, est en route : ses épisodes arrivent avec elle.
        val onTheWay = showPacks(showTorrents.filter { !it.isComplete }.map { it.asRelease() }, state.seasonCount)
        if (onTheWay.any { it.seasons == null || seasonNum in it.seasons }) return@run emptyList()
        val prefix = "S%02d".format(seasonNum)
        val inLibrary = episodes.mapNotNull { it.index }
        val downloading = showTorrents.mapNotNull { t ->
            episodeKey(t.name)?.takeIf { it.startsWith(prefix) }?.substringAfter('E')?.toIntOrNull()
        }
        missingSeasonEpisodes(seasonNum, (inLibrary + downloading).toSet(), rels).map { (number, release) ->
            MissingEpisode(number, seasonStills[number], release)
        }
    }

    // Ces épisodes viennent de l'indexeur, parfois plusieurs secondes après la fiche.
    // Nouvel essai demandé d'ici après une panne : ce qu'il trouve s'affiche tout de suite, à la place du message.
    var retried by remember(ratingKey) { mutableStateOf(false) }
    val showMissing = rememberShownAtTop(ratingKey, missingEpisodes.isNotEmpty() && !current.isPlayable) { scrollState.value == 0 || retried }

    // Série, saisons et épisodes à prendre, y compris les saisons dont Plex n'a encore rien (elles n'ont pas d'onglet).
    val packs = remember(showReleases, state.seasonCount, state.progress, state.progressChecked, showTorrents, settings.recommend) {
        if (current.type != "show" || !state.progressChecked) return@remember ShowOffers.NONE
        val offers = showOffers(showReleases.orEmpty(), state.seasonCount, state.progress, showTorrents, settings.recommend)
        // Les épisodes manquants d'une saison de la bibliothèque sont déjà sous son onglet.
        val tabs = state.progress?.owned.orEmpty()
        offers.copy(episodes = offers.episodes.filter { tabs[it.pack.seasons?.first].isNullOrEmpty() })
    }
    val showPacksRow = rememberShownAtTop("packs:$ratingKey", !packs.isEmpty) { scrollState.value == 0 || retried }
    // Indexeur muet : le dire à la place des téléchargements, sinon la série semble au complet.
    val releasesError = state.releasesError
    val showReleasesError = rememberShownAtTop("panne:$ratingKey", releasesError != null) { scrollState.value == 0 }
    val choicesFocus = remember { FocusRequester() }
    // Depuis un épisode de droite, Bas passerait par-dessus les boutons du bloc « Télécharger », rangés à gauche.
    val toChoices = if (showPacksRow) Modifier.focusProperties { down = choicesFocus } else Modifier
    var packNotice by remember(ratingKey) { mutableStateOf<String?>(null) }

    // Épisode envoyé à la seedbox : dès que Deluge l'annonce, sa carte s'en va avec le focus. On le rend à sa
    // voisine, sinon au haut de la fiche, sauf si la télécommande est déjà ailleurs dans la page.
    var sentEpisode by remember(ratingKey) { mutableStateOf<Int?>(null) }
    var pageFocused by remember { mutableStateOf(false) }
    val nextMissing = remember { FocusRequester() }
    val sentGone = sentEpisode?.takeIf { sent -> missingEpisodes.none { it.number == sent } }
    val heir = sentGone?.let { sent -> missingEpisodes.firstOrNull { it.number > sent } ?: missingEpisodes.lastOrNull() }?.number
    LaunchedEffect(sentGone) {
        if (sentGone == null) return@LaunchedEffect
        withFrameNanos { }
        if (!isPhone && !pageFocused) (if (heir != null) nextMissing else startFocus).requestWhenReady()
        sentEpisode = null
    }

    // Nouvel essai réussi : son bouton a disparu, le focus passe à ce qu'il a trouvé, sinon au haut de la fiche.
    LaunchedEffect(retried, releasesError) {
        if (!retried || releasesError != null) return@LaunchedEffect
        withFrameNanos { }
        if (!isPhone) (if (packs.isEmpty) startFocus else choicesFocus).requestWhenReady()
        retried = false
    }

    CompositionLocalProvider(LocalReturnFocus provides returnFocus) {
        Column(Modifier.fillMaxSize().onFocusEvent { pageFocused = it.hasFocus }.focusRequester(contentFocus).focusGroup().verticalScroll(scrollState).padding(bottom = 40.dp, top = if (isPhone) 0.dp else 40.dp)) {
            if (isPhone) {
                // Comme Plex : l'art en plein écran en haut, fondu vers le bas, logo + infos par-dessus.
                DetailHero(current, settings, logoUrl, logoPending) { showAgeInfo = true }
                Column(Modifier.padding(horizontal = LocalScreenPadding.current)) {
                    if (current.type == "show" && seasons.size > 1) {
                        SeasonTabsRow(seasons, selectedSeason, { model.selectSeason(it, settings); goToEpisodes = true }, scrollToTop, Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    DetailPhoneActions(current, settings, playFocus, onPlay, onShuffle, onOpen, onToggleWatched, onOpenDiscover)
                    DetailMeta(current, settings)
                }
            } else {
                // Comme Plex : pas d'affiche, l'art occupe le fond (fondu à gauche via Backdrop), les infos
                // tiennent sur la gauche et le titre est le logo du média.
                Column(Modifier.fillMaxWidth(0.72f).padding(horizontal = LocalScreenPadding.current).onFocusEvent { headFocused.value = it.hasFocus }) {
                    // Onglets de saison tout en haut, au-dessus du logo, façon Plex.
                    if (current.type == "show" && seasons.size > 1) {
                        SeasonTabsRow(seasons, selectedSeason, { model.selectSeason(it, settings); goToEpisodes = true }, scrollToTop, Modifier.padding(start = BACK_ARROW_GUTTER, bottom = 14.dp), LocalBackArrowLink.current)
                    }
                    TitleSlot(current.displayTitle, logoUrl, logoPending, topGap = if (current.type == "show" && seasons.size > 1) 0.dp else TITLE_UNDER_ARROW)
                    Text(detailMetaLine(current), style = MaterialTheme.typography.titleMedium, color = Palette.Text.copy(alpha = 0.82f), modifier = Modifier.padding(top = 14.dp))
                    RatingsRow(current, Modifier.padding(top = 12.dp)) { showAgeInfo = true }
                    DetailHeaderBody(current, settings, playFocus, onPlay, onShuffle, onOpen, onToggleWatched, onOpenDiscover, scrollToTop)
                }
            }

            if (episodes.isNotEmpty() && !current.isPlayable) {
                Column(Modifier.bringIntoViewRequester(episodesBring)) {
                    Text("Épisodes", style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(start = LocalScreenPadding.current, top = 16.dp))
                    // Une position par saison : en changer repart du premier épisode.
                    LazyRow(
                        state = key(episodes.first().parentRatingKey) { rememberLazyListState() },
                        modifier = Modifier.focusRequester(episodesFocus).focusGroup(),
                        contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(episodes, key = { it.ratingKey }) { episode ->
                            Box(if (showMissing) Modifier else toChoices) {
                                EpisodeCard(episode, settings) { onPlay(episode.ratingKey, (episode.viewOffset ?: 0) > 0) }
                            }
                        }
                    }
                }
            }
            if (showMissing) {
                Text("Disponibles à télécharger", style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(start = LocalScreenPadding.current, top = 20.dp))
                downloadNotice?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Good, modifier = Modifier.padding(start = LocalScreenPadding.current, top = 4.dp))
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(missingEpisodes, key = { it.number }) { missing ->
                        Box(toChoices) {
                            MissingEpisodeCard(missing, if (missing.number == heir) Modifier.focusRequester(nextMissing) else Modifier) { pickedRelease = missing.release }
                        }
                    }
                }
            }

            if (showPacksRow) ShowPacksRow(packs, Modifier.padding(top = 20.dp), choicesFocus, packNotice) { pickedRelease = it }

            if (showReleasesError && releasesError != null) {
                Column(Modifier.padding(horizontal = LocalScreenPadding.current).padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Télécharger", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                    Text(releasesError, style = MaterialTheme.typography.bodyLarge, color = Palette.Danger)
                    PillButton(if (state.searchingReleases) "Recherche en cours…" else "Réessayer", {
                        retried = true
                        model.loadReleases(settings)
                        // La télécommande est repartie ailleurs pendant l'essai : on ne la ramène pas.
                    }, Modifier.onFocusEvent { if (!it.hasFocus && state.releasesError != null) retried = false })
                }
            }

            // La distribution ferme la fiche, sous les épisodes (comme sur Plex).
            CastRow(settings, current.roles, onOpenActor)

            if (reviews.isNotEmpty()) ReviewsSection(reviews)
            if (related.isNotEmpty()) {
                Box(Modifier.padding(top = 28.dp)) {
                    TmdbRow(
                        if (current.type == "show") "Séries associées" else "Films associés",
                        related,
                        badgeOf = { unverifiedBadge(it.id in relatedInLibrary, settings.indexerReady, followed(it.kind, it.id)) },
                    ) { onOpenDiscover(it.kind, it.id) }
                }
            }
        }
    }

    pickedRelease?.let { release ->
        DownloadDialog(release, settings, onDismiss = { pickedRelease = null }, onAdded = {
            sentEpisode = missingEpisodes.firstOrNull { it.release.downloadUrl == release.downloadUrl }?.number
            pickedRelease = null
            val sent = "Téléchargement lancé sur la seedbox."
            if (packs.all.any { it.release.downloadUrl == release.downloadUrl }) packNotice = sent else downloadNotice = sent
        })
    }

    if (showAgeInfo) AgeRatingDialog(current) { showAgeInfo = false }
}

/** Un épisode présent sur l'indexeur mais absent de la bibliothèque. */
private data class MissingEpisode(val number: Int, val tmdb: TmdbEpisode?, val release: Release)

/**
 * Onglets de saison façon Plex, en haut de la fiche : la saison active prend une pastille arrondie, les
 * autres restent en texte discret. Les épisodes affichés suivent l'onglet choisi.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SeasonTabsRow(
    seasons: List<PlexItem>,
    selected: String?,
    onSelect: (String) -> Unit,
    onFocusTab: () -> Unit,
    modifier: Modifier = Modifier,
    backArrow: BackArrowLink? = null,
) {
    // En remontant vers les onglets, on arrive sur la saison affichée et non sur l'onglet le plus proche.
    val selectedFocus = remember { FocusRequester() }
    val anySelected = seasons.any { it.ratingKey == selected }
    // Droite depuis la flèche de retour mène ici, et Gauche depuis le premier onglet y retourne.
    if (anySelected && backArrow != null) {
        DisposableEffect(backArrow) {
            backArrow.right = selectedFocus
            onDispose { if (backArrow.right == selectedFocus) backArrow.right = null }
        }
    }
    Row(
        modifier
            .focusProperties { enter = { if (anySelected) selectedFocus else FocusRequester.Default } }
            .focusGroup()
            .horizontalScroll(rememberScrollState())
            // Place pour l'onglet sélectionné, qui grossit : sans elle, le premier serait rogné à gauche.
            .padding(horizontal = if (LocalIsPhone.current) 0.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        seasons.forEachIndexed { index, season -> key(season.ratingKey) {
            val active = season.ratingKey == selected
            val toArrow = if (index == 0) Modifier.focusProperties { backArrow?.arrow?.let { left = it } } else Modifier
            FocusBox(
                onClick = { onSelect(season.ratingKey) },
                modifier = if (active) toArrow.focusRequester(selectedFocus) else toArrow,
                onFocus = onFocusTab,
                shape = RoundedCornerShape(10.dp),
                focusedScale = 1.05f,
            ) { focused ->
                val background = when {
                    focused -> Palette.Focus
                    active -> Palette.Text.copy(alpha = 0.15f)
                    else -> Color.Transparent
                }
                val foreground = when {
                    focused -> Palette.OnFocus
                    active -> Palette.Text
                    else -> Palette.Muted
                }
                Text(
                    seasonLabel(season),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (active || focused) FontWeight.SemiBold else FontWeight.Normal,
                    color = foreground,
                    maxLines = 1,
                    modifier = Modifier
                        .background(background, RoundedCornerShape(10.dp))
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
        } }
    }
}

/** Libellé d'un onglet de saison en français : « Saison 2 », « Spéciaux » (saison 0), ou le titre Plex. */
private fun seasonLabel(season: PlexItem): String = when (season.index) {
    null -> season.title
    0 -> "Spéciaux"
    else -> "Saison ${season.index}"
}

/**
 * Actions de la fiche sur une seule ligne. Elle peut déborder de la colonne de gauche : un bouton s'allonge
 * quand il prend le focus, et un retour à la ligne décalerait toute la suite.
 */
@Composable
private fun ActionsRow(onFocus: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier
            .padding(top = 20.dp)
            .onFocusEvent { if (it.hasFocus) onFocus() }
            .wrapContentWidth(Alignment.Start, unbounded = true),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

/** Boutons d'action puis synopsis et crédits (colonne gauche de la vue télé). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DetailHeaderBody(
    current: PlexItem,
    settings: AppSettings,
    playFocus: FocusRequester,
    onPlay: (ratingKey: String, resume: Boolean) -> Unit,
    onShuffle: (episodeKey: String) -> Unit,
    onOpen: (String) -> Unit,
    onToggleWatched: () -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
    scrollToTop: () -> Unit,
) {
    // Ordre Plex : résumé puis réalisation au-dessus des boutons. Le logo reste visible à l'ouverture
    // car le défilement est maintenu en haut tant que la rangée d'actions garde le focus.
    if (!current.summary.isNullOrBlank()) {
        ExpandableText(current.displayTitle, current.summary, maxLines = 4, modifier = Modifier.padding(top = 18.dp), onFocus = scrollToTop)
    }
    Credits("Réalisation", current.directors.map { it.tag })
    if (current.isPlayable) {
        ActionsRow(scrollToTop) {
            // Un seul bouton de lecture, dont le libellé change : au retour du lecteur, il garde le focus.
            val offset = current.viewOffset ?: 0
            PlayActionButton(
                if (offset > 0) "Reprendre à ${formatDuration(offset).ifBlank { "0 min" }}" else "Lecture",
                { onPlay(current.ratingKey, offset > 0) },
                Modifier.focusRequester(playFocus),
            )
            if (offset > 0) CircleActionButton(Icons.Default.Replay, "Depuis le début", { onPlay(current.ratingKey, false) })
            if (settings.tmdbReady && current.type == "movie") {
                TrailerButton(MediaKind.MOVIE, current.displayTitle, current.year, current.tmdbId)
            }
            if (current.versions.size > 1) VersionButton(current, settings)
            CircleActionButton(Icons.Default.Check, if (current.watched) "Vu" else "Pas vu", onToggleWatched, active = current.watched)
            if (current.type == "movie" || current.type == "show") {
                WatchlistButton(watchlistTitle(current))
            }
            if (current.type == "episode" && (current.grandparentRatingKey != null || current.parentRatingKey != null)) {
                EpisodeMoreButton(current, onOpen)
            } else if (current.type == "movie") {
                MovieMoreButton(current, settings, onToggleWatched, onOpenDiscover)
            }
        }
    }
    if (!current.isPlayable && current.type == "show") {
        ActionsRow(scrollToTop, Modifier.focusRequester(playFocus).focusGroup()) {
            if (settings.tmdbReady) {
                TrailerButton(MediaKind.TV, current.displayTitle, current.year, current.tmdbId)
            }
            if (current.shuffles) ShuffleButton(current.ratingKey, onShuffle)
            if (settings.indexerReady && settings.delugeReady) {
                TrackButton(
                    TrackedShow.keyFor(current.tmdbId, current.displayTitle),
                    build = {
                        TrackedShow(
                            key = TrackedShow.keyFor(current.tmdbId, current.displayTitle),
                            title = current.displayTitle,
                            tmdbId = current.tmdbId,
                            plexRatingKey = current.ratingKey,
                            plexThumb = current.posterPath,
                            addedAt = System.currentTimeMillis(),
                        )
                    },
                )
            }
        }
    }
    // Studio / réseau sous les boutons (le studio ferme l'en-tête, comme sur Plex).
    if (settings.tmdbReady) {
        when (current.type) {
            "movie" -> BrandLine(MediaKind.MOVIE, current.tmdbId)
            "show" -> BrandLine(MediaKind.TV, current.tmdbId)
        }
    }
}

private val PlexItem.shuffles get() = (leafCount ?: 0) > 1

/** Lance un épisode au hasard, puis d'autres à sa suite. */
@Composable
private fun ShuffleButton(showKey: String, onShuffle: (episodeKey: String) -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    CircleActionButton(Icons.Default.Shuffle, "Épisode au hasard", {
        if (!looking) scope.launch {
            looking = true
            val picked = runCatching { app.plex.randomEpisode(showKey) }.reported("Fiche · épisode au hasard").getOrNull()
            if (picked != null) onShuffle(picked.ratingKey)
            else android.widget.Toast.makeText(context, "Plex ne répond pas pour le moment.", android.widget.Toast.LENGTH_SHORT).show()
            looking = false
        }
    })
}

/** Choix du fichier à lire, quand Plex en a plusieurs pour ce titre. Il est retenu. */
@Composable
private fun VersionButton(current: PlexItem, settings: AppSettings) {
    val app = LocalApp.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        CircleActionButton(Icons.Default.HighQuality, "Version ${versionQuality(current.media.first())}".trim(), { expanded = true })
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Palette.Raised),
        ) {
            current.versions.forEach { version ->
                val chosen = version.id == current.media.first().id
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(versionTitle(version), color = Palette.Text)
                            val details = versionDetails(version)
                            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                        }
                    },
                    leadingIcon = { if (chosen) Icon(Icons.Default.Check, contentDescription = "Choisie", tint = Palette.Beacon) else Spacer(Modifier.size(24.dp)) },
                    onClick = {
                        expanded = false
                        app.scope.launch { app.versions.set(settings, current.ratingKey, version.id) }
                    },
                )
            }
        }
    }
}

/** Bouton « ⋮ » d'un épisode : ouvre un menu pour remonter à la saison ou à la série (comme Plex). */
@Composable
private fun EpisodeMoreButton(current: PlexItem, onOpen: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        CircleActionButton(Icons.Default.MoreVert, "Plus", { expanded = true })
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Palette.Raised),
        ) {
            current.grandparentRatingKey?.let { key ->
                DropdownMenuItem(
                    text = { Text("Aller à la série", color = Palette.Text) },
                    leadingIcon = { Icon(Icons.Default.Tv, contentDescription = null, tint = Palette.Muted) },
                    onClick = { expanded = false; onOpen(key) },
                )
            }
            current.parentRatingKey?.let { key ->
                val label = when (val n = current.parentIndex) {
                    null -> "Aller à la saison"
                    0 -> "Aller aux épisodes spéciaux"
                    else -> "Aller à la saison $n"
                }
                DropdownMenuItem(
                    text = { Text(label, color = Palette.Text) },
                    leadingIcon = { Icon(Icons.Default.Tv, contentDescription = null, tint = Palette.Muted) },
                    onClick = { expanded = false; onOpen(key) },
                )
            }
        }
    }
}

/** Bouton « ⋮ » d'un film façon Plex : ouvre la fiche TMDb (recommandations, critiques) et bascule « vu ». */
@Composable
private fun MovieMoreButton(
    current: PlexItem,
    settings: AppSettings,
    onToggleWatched: () -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        CircleActionButton(Icons.Default.MoreVert, "Plus", { expanded = true })
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Palette.Raised),
        ) {
            val tmdbId = current.tmdbId
            if (settings.tmdbReady && tmdbId != null) {
                DropdownMenuItem(
                    text = { Text("Voir la fiche TMDb", color = Palette.Text) },
                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = Palette.Muted) },
                    onClick = { expanded = false; onOpenDiscover(MediaKind.MOVIE, tmdbId) },
                )
            }
            DropdownMenuItem(
                text = { Text(if (current.watched) "Marquer comme non vu" else "Marquer comme vu", color = Palette.Text) },
                leadingIcon = { Icon(Icons.Default.Check, contentDescription = null, tint = Palette.Muted) },
                onClick = { expanded = false; onToggleWatched() },
            )
        }
    }
}

/** Synopsis + studio + genres + réalisation, partagé entre la colonne (télé) et le plein écran (téléphone). */
@Composable
private fun DetailMeta(current: PlexItem, settings: AppSettings) {
    if (!current.summary.isNullOrBlank()) {
        ExpandableText(current.displayTitle, current.summary, maxLines = 8, modifier = Modifier.padding(top = 20.dp), color = Palette.Muted)
    }
    if (settings.tmdbReady) {
        when (current.type) {
            "movie" -> BrandLine(MediaKind.MOVIE, current.tmdbId)
            "show" -> BrandLine(MediaKind.TV, current.tmdbId)
        }
    }
    Credits("Réalisation", current.directors.map { it.tag })
}

/** Ligne de méta d'un média : saison/épisode ou année · durée · résolution. */
private fun detailMetaLine(current: PlexItem): String = listOfNotNull(
    current.subtitle.takeIf { it.isNotBlank() },
    formatDuration(current.duration).takeIf { it.isNotBlank() },
    current.genres.take(2).joinToString(", ") { frGenre(it.tag) }.takeIf { it.isNotBlank() },
    current.media.firstOrNull()?.resolutionLabel(),
).joinToString("  ·  ")

/** Hauteur de l'image d'en-tête sur téléphone. */
@Composable
private fun phoneHeroHeight() = LocalConfiguration.current.screenHeightDp.dp * 0.6f

/** En-tête téléphone façon Plex : art plein écran en haut, fondu vers le bas, logo + méta + notes centrés. */
@Composable
private fun DetailHero(current: PlexItem, settings: AppSettings, logoUrl: String?, logoPending: Boolean, onAgeClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(phoneHeroHeight())) {
        val art = PlexClient.imageUrl(settings, current.backdropPath, 1080, 1350)
        if (art != null) {
            AsyncImage(art, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(Palette.Raised))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Palette.Night.copy(alpha = 0.25f),
                    0.45f to Color.Transparent,
                    0.82f to Palette.Night.copy(alpha = 0.92f),
                    1f to Palette.Night,
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TitleSlot(current.displayTitle, logoUrl, logoPending, centered = true)
            val meta = detailMetaLine(current)
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.titleMedium, color = Palette.Text.copy(alpha = 0.82f), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
            }
            Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                RatingsRow(current, Modifier.wrapContentWidth(), onAgeClick)
            }
        }
    }
}

/** Zone d'actions du téléphone : bouton principal pleine largeur puis actions secondaires centrées. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DetailPhoneActions(
    current: PlexItem,
    settings: AppSettings,
    playFocus: FocusRequester,
    onPlay: (ratingKey: String, resume: Boolean) -> Unit,
    onShuffle: (episodeKey: String) -> Unit,
    onOpen: (String) -> Unit,
    onToggleWatched: () -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (current.isPlayable) {
            val offset = current.viewOffset ?: 0
            val remaining = ((current.duration ?: 0) - offset).coerceAtLeast(0)
            val primary = if (offset > 0) "Reprendre · il reste ${formatDuration(remaining).ifBlank { "0 min" }}" else "Lecture"
            PlayActionButton(primary, { onPlay(current.ratingKey, offset > 0) }, Modifier.fillMaxWidth().focusRequester(playFocus), fillWidth = true)
            PhoneActions(Modifier.padding(top = 16.dp)) {
                if (offset > 0) CircleActionButton(Icons.Default.Replay, "Depuis le début", { onPlay(current.ratingKey, false) })
                if (settings.tmdbReady && current.type == "movie") TrailerButton(MediaKind.MOVIE, current.displayTitle, current.year, current.tmdbId)
                if (current.versions.size > 1) VersionButton(current, settings)
                CircleActionButton(Icons.Default.Check, if (current.watched) "Vu" else "Pas vu", onToggleWatched, active = current.watched)
                if (current.type == "movie" || current.type == "show") {
                    WatchlistButton(watchlistTitle(current))
                }
                if (current.type == "episode" && (current.grandparentRatingKey != null || current.parentRatingKey != null)) {
                    EpisodeMoreButton(current, onOpen)
                } else if (current.type == "movie") {
                    MovieMoreButton(current, settings, onToggleWatched, onOpenDiscover)
                }
            }
        } else if (current.type == "show") {
            PhoneActions {
                if (settings.tmdbReady) TrailerButton(MediaKind.TV, current.displayTitle, current.year, current.tmdbId)
                if (current.shuffles) ShuffleButton(current.ratingKey, onShuffle)
                if (settings.indexerReady && settings.delugeReady) {
                    TrackButton(
                        TrackedShow.keyFor(current.tmdbId, current.displayTitle),
                        build = {
                            TrackedShow(
                                key = TrackedShow.keyFor(current.tmdbId, current.displayTitle),
                                title = current.displayTitle,
                                tmdbId = current.tmdbId,
                                plexRatingKey = current.ratingKey,
                                plexThumb = current.posterPath,
                                addedAt = System.currentTimeMillis(),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CastRow(settings: AppSettings, roles: List<io.github.gmalfray.homing.data.plex.PlexTag>, onOpenActor: (String) -> Unit) {
    val cast = roles.filter { it.tag.isNotBlank() }.take(24)
    if (cast.isEmpty()) return
    Column(Modifier.padding(top = 28.dp)) {
        Text("Distribution et équipe", style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(start = LocalScreenPadding.current))
        LazyRow(
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(cast, key = { it.tag + (it.role ?: "") }) { person ->
                CastCard(settings, person) { onOpenActor(person.tag) }
            }
        }
    }
}

@Composable
private fun CastCard(settings: AppSettings, person: io.github.gmalfray.homing.data.plex.PlexTag, onClick: () -> Unit) {
    Column(Modifier.width(130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusBox(onClick = onClick, shape = androidx.compose.foundation.shape.CircleShape) {
            AsyncImage(
                model = PlexClient.imageUrl(settings, person.thumb, 260, 260),
                contentDescription = person.tag,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(120.dp).aspectRatio(1f).clip(androidx.compose.foundation.shape.CircleShape).background(Palette.Raised),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            person.tag, style = MaterialTheme.typography.bodyMedium, color = Palette.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        // Ligne toujours présente, même vide : la hauteur de la rangée ne dépend pas des visages affichés.
        person.role.orEmpty().let {
            Text(
                it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Credits(label: String, names: List<String>) {
    if (names.isEmpty()) return
    Row(Modifier.padding(top = 10.dp)) {
        Text("$label  ", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        Text(names.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MissingEpisodeCard(episode: MissingEpisode, cardModifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(Modifier.width(260.dp)) {
        FocusBox(onClick = onClick, modifier = cardModifier.fillMaxWidth().aspectRatio(16f / 9f)) { focused ->
            Box(Modifier.fillMaxSize().background(Palette.Raised)) {
                val still = TmdbClient.still(episode.tmdb?.stillPath)
                if (still != null) {
                    AsyncImage(
                        model = still,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Voile par-dessus la vignette : l'épisode n'est pas encore dans la bibliothèque.
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (still != null) 0.55f else 0.25f)))
                Box(
                    Modifier.align(Alignment.Center).size(52.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (focused) Palette.Focus else Palette.Night.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Download,
                        contentDescription = "Télécharger",
                        tint = if (focused) Palette.OnFocus else Palette.Text,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            listOfNotNull("Épisode ${episode.number}", episode.tmdb?.name?.takeIf { it.isNotBlank() }).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(
                formatSize(episode.release.sizeBytes).takeIf { episode.release.sizeBytes > 0 },
                "VF".takeIf { isFrenchDub(episode.release.title) },
                "pas dans la bibliothèque",
            ).joinToString("  ·  "),
            style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EpisodeCard(episode: PlexItem, settings: AppSettings, onClick: () -> Unit) {
    Column(Modifier.width(260.dp)) {
        FocusBox(onClick = onClick, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Box(Modifier.fillMaxSize().background(Palette.Raised)) {
                AsyncImage(
                    model = PlexClient.imageUrl(settings, episode.thumb, 520, 292),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (episode.watched && episode.progress == null) WatchedBadge(Modifier.align(Alignment.TopEnd))
                episode.progress?.let { CardProgress(it) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            listOfNotNull(episode.index?.let { "$it." }, episode.title).joinToString(" "),
            style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(formatDuration(episode.duration), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        // Trois lignes réservées : la rangée garde sa hauteur d'un épisode à l'autre pendant le défilement.
        episode.summary.orEmpty().let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Le titre d'une fiche de la bibliothèque, tel qu'on le cherche dans la watchlist Plex. */
private fun watchlistTitle(item: PlexItem) = WatchlistTitle(
    type = item.type,
    titles = listOf(item.displayTitle),
    year = item.year,
    plexId = WatchlistTitle.plexIdOf(item.guid),
    tmdbId = item.tmdbId,
)
