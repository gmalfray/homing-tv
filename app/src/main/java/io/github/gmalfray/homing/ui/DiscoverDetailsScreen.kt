package io.github.gmalfray.homing.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gmalfray.homing.data.reported
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.recommendedRelease
import io.github.gmalfray.homing.data.tracking.recommendedForShow
import io.github.gmalfray.homing.data.indexer.downloadsOf
import io.github.gmalfray.homing.data.indexer.matchingDownload
import io.github.gmalfray.homing.data.indexer.sentVersions
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbCastMember
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbReview
import io.github.gmalfray.homing.data.tmdb.isoDate
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.data.watchlist.WatchlistTitle
import io.github.gmalfray.homing.formatDuration
import io.github.gmalfray.homing.longDate
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hauteur habituelle de la carte « Recommandé » (étiquettes sur une ligne), sans ses marges. */
private val RECO_CARD_HEIGHT = 142.dp

/** Lignes du synopsis montrées sur la fiche du téléphone ; la suite s'ouvre d'un appui. Sur la télé, l'écran décide. */
private const val OVERVIEW_LINES = 7

/** Marges de la fiche au-dessus du titre et, sur la télé, sous le synopsis. */
private val PAGE_TOP = 40.dp
private val OVERVIEW_BOTTOM = 24.dp

/** Carte recommandée et bouton « Toutes les versions », marges comprises. */
private val DOWNLOAD_SLOT_HEIGHT = 210.dp

@Composable
fun DiscoverDetailsScreen(
    settings: AppSettings,
    kind: MediaKind,
    tmdbId: Int,
    onOpenLibrary: (String) -> Unit,
    onOpenActor: (String) -> Unit = {},
    onOpen: (MediaKind, Int) -> Unit = { _, _ -> },
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val downloads by app.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    // État et chargements dans un ViewModel propre à cette fiche (voir DiscoverDetailsViewModel).
    val model: DiscoverDetailsViewModel = viewModel(key = "discover:${kind.path}:$tmdbId") { DiscoverDetailsViewModel(app, kind, tmdbId) }
    val state = model.state
    val item = state.item
    val error = state.error
    val inLibrary = state.inLibrary
    val releases = state.releases
    val searching = state.searching
    val cast = state.cast
    val related = state.related
    val followed = rememberFollowed()
    val relatedInLibrary = state.relatedInLibrary
    val reviews = state.reviews
    var picked by remember(tmdbId) { mutableStateOf<Release?>(null) }
    var showAllVersions by rememberSaveable(tmdbId) { mutableStateOf(false) }
    LaunchedEffect(tmdbId, settings.tmdbReady, settings.indexerReady, settings.delugeReady) { model.load(settings) }

    val current = item
    if (current == null) {
        if (error == null) TmdbDetailSkeleton(LocalIsPhone.current) else FailureMessage(error) { model.load(settings) }
        return
    }

    // Les versions proposées sont bien ce titre, parfois par leur seul identifiant TMDb : un torrent qui est l'une
    // d'elles l'est aussi, même si son nom ou son année ne sont pas ceux de la fiche.
    // Deluge est relu toutes les trois secondes : on ne recompare que si un torrent arrive ou part.
    val versions by produceState<Map<Release, Set<String>>?>(null, releases, downloads.map { Triple(it.id, it.name, it.totalSize) }) {
        value = withContext(Dispatchers.Default) { sentVersions(releases.orEmpty(), downloads) }
    }
    val torrent = remember(downloads, current, versions, state.sentTorrents) {
        val known = versions.orEmpty().values.flatten().toSet() + state.sentTorrents.keys
        matchingDownload(downloads, listOfNotNull(current.title, current.name, current.originalTitle, current.originalName), current.year, known)
    }
    // Film déjà là, ou en route : la fiche ne le propose plus, elle laisse seulement choisir une autre version. Un
    // torrent en erreur ne compte pas. Une série a sa propre règle : elle garde ses épisodes manquants.
    val owned = when {
        kind != MediaKind.MOVIE -> null
        inLibrary != null -> "Déjà dans ta bibliothèque"
        torrent != null && torrent.state != "Error" -> if (torrent.isComplete) "Déjà sur la seedbox" else "Téléchargement en cours"
        else -> null
    }
    // Tant que Plex n'a pas répondu, la fiche d'un film n'affiche rien qu'il faudrait ensuite retirer.
    val libraryPending = kind == MediaKind.MOVIE && settings.plexReady && !state.libraryChecked && inLibrary == null
    // Un torrent en erreur peut être renvoyé.
    val running = downloads.filter { it.state != "Error" }.mapTo(HashSet()) { it.id }
    val sent = remember(versions, running, state.sentTorrents) {
        versions?.filterValues { ids -> ids.any { it in running } }?.keys?.plus(state.sentTorrents.filterKeys { it in running }.values)
    }
    // Téléchargement terminé pendant que la fiche est ouverte : « Dans ta biblio » apparaît dès que Plex le connaît.
    LaunchedEffect(torrent?.id, torrent?.isComplete) { torrent?.let { model.onDownload(it.isComplete, settings) } }

    // Ce qu'on peut prendre d'une série : tout, des saisons ou des épisodes. Seuls comptent les torrents de cette série.
    val torrentNames = downloads.map { it.name }
    val packs = remember(releases, torrentNames, state.progress, current, settings.recommend) {
        if (kind != MediaKind.TV || releases.isNullOrEmpty()) return@remember ShowOffers.NONE
        val titles = listOfNotNull(current.displayTitle, current.originalTitle, current.originalName)
        showOffers(releases, current.seasonCount, state.progress, downloadsOf(downloads, titles, releases), settings.recommend)
    }

    val isPhone = LocalIsPhone.current
    val listState = rememberLazyListState()
    val artworkPx = with(LocalDensity.current) { phoneArtworkHeight().toPx() }
    val barPx = phoneBarHeightPx()
    // Sur téléphone, la flèche reste sur l'image tant que celle-ci est dessous.
    HideClockWhen {
        if (isPhone) listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > artworkPx - barPx
        else listState.canScrollBackward
    }
    // Sur la tele, le contenu au-dessus des boutons (logo-titre, affiche) n'est pas focalisable : le focus
    // initial cale le premier bouton et fait defiler le haut hors de l'ecran (logo et affiche coupes). On
    // remet le defilement en haut quand la rangee d'actions prend le focus, a l'ouverture comme au retour
    // par le haut. Le court delai laisse passer le defilement automatique du focus avant de corriger.
    // On s'arrete net si le focus repart plus bas, pour ne pas le contrarier.
    val headFocused = remember { mutableStateOf(false) }
    val scrollToTop: () -> Unit = {
        if (!isPhone) scope.launch {
            repeat(6) {
                delay(40)
                if (!headFocused.value) return@launch
                if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                    runCatching { listState.scrollToItem(0) }
                }
            }
        }
    }
    val actionsFocus = remember { FocusRequester() }
    val recoFocus = remember { FocusRequester() }
    val choicesFocus = remember { FocusRequester() }
    // « Chercher sur… » vient d'être choisi : le bouton reste en place pendant la recherche.
    var asked by remember(tmdbId) { mutableStateOf(false) }
    // Contenu commun de la fiche (titre, méta, actions, synopsis), rendu soit à droite de l'affiche sur grand
    // écran, soit en pleine largeur sous l'image héro sur téléphone.
    val headContent: @Composable ColumnScope.() -> Unit = {
        TitleSlot(current.displayTitle, state.logoUrl, state.logoPending)
        val meta = listOfNotNull(
            current.year?.toString(),
            current.minutes?.let { formatDuration(it * 60_000L) + if (kind == MediaKind.TV) " par épisode" else "" },
            current.genres.take(3).joinToString(", ") { frGenre(it.name) }.takeIf { it.isNotBlank() },
        ).joinToString("  ·  ")
        Text(meta, style = MaterialTheme.typography.titleMedium, color = Palette.Text.copy(alpha = 0.82f), modifier = Modifier.padding(top = 8.dp))
        releaseLine(current)?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = Palette.Beacon, modifier = Modifier.padding(top = 6.dp))
        }
        RatingsRow(current.certificationAge, current.rating, Modifier.padding(top = 12.dp))

        DiscoverActions(
            kind = kind,
            item = current,
            settings = settings,
            inLibrary = inLibrary,
            libraryPending = libraryPending,
            onOpenLibrary = onOpenLibrary,
            modifier = Modifier.padding(top = 20.dp).focusRequester(actionsFocus).onFocusEvent { if (it.hasFocus) scrollToTop() },
        )

        // Sur la télé, l'avancement est sous l'affiche : il laisse toute la hauteur au synopsis.
        if (isPhone) DownloadProgress(torrent, state.notice, narrow = false, Modifier.padding(top = 20.dp))

        if (!current.overview.isNullOrBlank()) {
            // Sur la télé, le synopsis s'arrête au bas de l'écran : un texte simple n'est pas sélectionnable, et Bas
            // sauterait par-dessus les lignes restées dessous. Trop long, il devient sélectionnable et s'ouvre d'un appui.
            ExpandableText(
                current.displayTitle, current.overview,
                maxLines = if (isPhone) OVERVIEW_LINES else Int.MAX_VALUE,
                modifier = Modifier.padding(top = 20.dp).then(if (isPhone) Modifier else Modifier.weight(1f, fill = false)),
                onFocus = scrollToTop,
                fitHeight = !isPhone,
            )
        }
    }
    // Suite de la fiche, sous le synopsis : elle peut dépasser de l'écran.
    val belowOverview: @Composable () -> Unit = {
        if (settings.tmdbReady) BrandLine(kind, current.id)

        DiscoverDownloadStatus(
            item = current,
            settings = settings,
            searching = searching,
            owned = owned != null,
            libraryPending = libraryPending,
            releases = releases,
            searchError = state.searchError,
            asked = asked,
            onSearch = { asked = true; model.search(settings) },
        )
    }
    // Recherche relancée à la main et aboutie : son bouton a disparu, le focus passe à ce qu'elle a trouvé.
    LaunchedEffect(asked, releases != null, searching) {
        if (!asked || searching || releases == null) return@LaunchedEffect
        if (!isPhone) (if (releases.isEmpty()) actionsFocus else recoFocus).requestWhenReady()
        asked = false
    }

    // Le contenu prend le focus a l'ouverture (sinon, sur TV, la fleche de retour en surimpression capte
    // le focus et on reste bloque dessus), sur la premiere action : viser toute la page le posait plus bas quand
    // la fiche n'a ni synopsis ni acteurs. Au retour d'un ecran empile, il revient ou il etait, sans remonter la page.
    val returnFocus = rememberReturnFocus()
    LaunchedEffect(current.id) { if (!returnFocus.awaitRestored()) actionsFocus.requestWhenReady() }
    // La fleche de retour (en surimpression) renvoie ici sur Bas/Droite, pour ne pas y rester coince.
    val detailTarget = LocalDetailFocusTarget.current
    DisposableEffect(actionsFocus) {
        detailTarget?.value = actionsFocus
        onDispose { if (detailTarget?.value == actionsFocus) detailTarget.value = null }
    }
    val awaitingReleases = settings.indexerReady && settings.delugeReady &&
        (searching || (releases == null && state.searchError == null) || (settings.plexReady && !state.libraryChecked))
    // Recherche finie sans résultat : l'emplacement ne se referme que si le haut de la fiche est à l'écran.
    val slotClosed = rememberShownAtTop(tmdbId, !awaitingReleases) {
        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
    }
    val keepDownloadSlot = awaitingReleases || !slotClosed
    CompositionLocalProvider(LocalReturnFocus provides returnFocus) {
    BoxWithConstraints(Modifier.fillMaxSize().focusGroup()) {
        val overviewLimit = maxHeight - PAGE_TOP - OVERVIEW_BOTTOM
        // Sur téléphone, l'image passe en héro pleine largeur (pas de fond paysage qui bave à droite).
        Backdrop(if (isPhone) null else TmdbClient.backdrop(current.backdropPath))
        LazyColumn(state = listState, contentPadding = PaddingValues(top = if (isPhone) 0.dp else PAGE_TOP, bottom = 40.dp)) {
            item("head") {
                val pad = LocalScreenPadding.current
                if (isPhone) {
                    Column {
                        Box(Modifier.phoneArtwork().background(Palette.Raised)) {
                            AsyncImage(
                                model = TmdbClient.backdrop(current.backdropPath, "w780") ?: TmdbClient.poster(current.posterPath, "w780"),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            // Dégradé bas pour fondre l'image dans le fond et poser le titre juste dessous.
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.Night)))
                        }
                        Column(Modifier.padding(horizontal = pad).padding(top = 12.dp)) {
                            headContent()
                            belowOverview()
                        }
                    }
                } else {
                    // L'affiche laisse sa place à la flèche de retour, posée par-dessus la page.
                    Row(Modifier.padding(start = pad + BACK_ARROW_GUTTER, end = pad), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Column(Modifier.width(220.dp)) {
                            AsyncImage(
                                model = TmdbClient.poster(current.posterPath, "w342"),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(Palette.Raised),
                            )
                            DownloadProgress(torrent, state.notice, narrow = true, Modifier.padding(top = 16.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Column(Modifier.heightIn(max = overviewLimit).onFocusEvent { headFocused.value = it.hasFocus }) { headContent() }
                            belowOverview()
                        }
                    }
                }
            }
            val all = releases.orEmpty()
            // Série déjà commencée : rien de ce qui est dans la bibliothèque, d'abord l'épisode qui manque.
            val choices = state.progress?.takeIf { kind == MediaKind.TV }?.next(all) ?: all
            val alreadySent = sent.orEmpty()
            val others = all.count { it !in alreadySent }
            val reco = when {
                awaitingReleases -> null
                kind == MediaKind.TV -> recommendedForShow(all, state.progress, settings.recommend)
                else -> recommendedRelease(all, settings.recommend)
            }
            val nothingNew = all.isNotEmpty() && choices.isEmpty()
            // Les autres versions restent repliées : on les déplie à la demande.
            val rest = if (reco != null && owned == null) all.filter { it.downloadUrl != reco.downloadUrl } else all
            // L'emplacement du téléchargement est réservé pendant la recherche : la distribution, juste dessous,
            // ne bouge pas quand la version recommandée arrive.
            if (owned != null) {
                if (awaitingReleases || releases != null) item("reco") {
                    Column(Modifier.padding(top = 10.dp).heightIn(min = if (keepDownloadSlot) DOWNLOAD_SLOT_HEIGHT else 0.dp)) {
                        Text(owned, style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(start = LocalScreenPadding.current, bottom = 12.dp))
                        if (awaitingReleases || sent == null) {
                            Text("Recherche d'autres versions ${settings.onIndexer}", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.padding(horizontal = LocalScreenPadding.current))
                        } else if (others == 0) {
                            Text("Aucune autre version ${settings.onIndexer}.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.padding(horizontal = LocalScreenPadding.current))
                        } else {
                            VersionsToggle("Télécharger une autre version ($others)", showAllVersions, focus = recoFocus) { showAllVersions = !showAllVersions }
                        }
                    }
                }
            } else if (reco != null || awaitingReleases || nothingNew || (keepDownloadSlot && all.isEmpty())) {
                item("reco") {
                    // La place du bloc « Télécharger » est gardée elle aussi pendant la recherche.
                    val packsSlot = kind == MediaKind.TV && (keepDownloadSlot || !packs.isEmpty)
                    // Rien de nouveau : une fois la recherche finie, la distribution remonte sous le message.
                    val slot = (if (nothingNew && !keepDownloadSlot) 0.dp else DOWNLOAD_SLOT_HEIGHT) + if (packsSlot) PACKS_ROW_HEIGHT else 0.dp
                    Column(Modifier.padding(top = 10.dp).heightIn(min = slot)) {
                        if (nothingNew && !awaitingReleases) {
                            Text(
                                "Rien de nouveau : tout ce qui est proposé est déjà dans ta bibliothèque.",
                                style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
                                modifier = Modifier.padding(horizontal = LocalScreenPadding.current),
                            )
                            VersionsToggle("Toutes les versions (${all.size})", showAllVersions, Modifier.padding(top = 16.dp)) { showAllVersions = !showAllVersions }
                        } else if (reco == null) {
                            ReservedCard(RECO_CARD_HEIGHT, if (awaitingReleases) "Recherche ${settings.onIndexer}" else "Rien à télécharger pour l'instant")
                        } else {
                            // Le bouton est à droite : sans cela, Bas sauterait par-dessus les choix, rangés à gauche.
                            Box(if (packs.isEmpty) Modifier else Modifier.focusProperties { down = choicesFocus }) {
                                RecommendedCard(reco, recoFocus) { picked = reco }
                            }
                            if (!packs.isEmpty) ShowPacksRow(packs, Modifier.padding(top = 10.dp), choicesFocus) { picked = it }
                            if (rest.isNotEmpty()) {
                                VersionsToggle("Toutes les versions (${rest.size})", showAllVersions, Modifier.padding(top = 8.dp)) { showAllVersions = !showAllVersions }
                            }
                        }
                    }
                }
            }
            if (showAllVersions && !awaitingReleases && (owned == null || others > 0)) {
                items(rest, key = { it.downloadUrl }) { release ->
                    Box(Modifier.padding(top = 10.dp)) { ReleaseRow(release, sent = release in alreadySent) { picked = release } }
                }
            }
            // Casting tout en bas : il complète la fiche sans jamais repousser le lien recommandé.
            if (cast == null || cast.isNotEmpty()) {
                item("cast") { DiscoverCastRow(cast, onOpenActor) }
            }
            if (reviews.isNotEmpty()) {
                item("reviews") { ReviewsSection(reviews) }
            }
            if (related.isNotEmpty()) {
                item("related") {
                    Box(Modifier.padding(top = 28.dp)) {
                        TmdbRow(
                            if (kind == MediaKind.TV) "Séries associées" else "Films associés",
                            related,
                            badgeOf = { unverifiedBadge(it.id in relatedInLibrary, settings.indexerReady, followed(it.kind, it.id)) },
                        ) { onOpen(it.kind, it.id) }
                    }
                }
            }
        }
    }
    }

    picked?.let { release ->
        val reminder = when {
            release in sent.orEmpty() -> "Cette version est déjà sur la seedbox."
            kind == MediaKind.TV && state.progress?.hasPartOf(release) == true -> "Des épisodes de ce lot sont déjà dans ta bibliothèque. Cette version s'y ajoutera."
            owned == null -> null
            inLibrary != null -> "Ce film est déjà dans ta bibliothèque. Cette version s'y ajoutera."
            torrent?.isComplete == true -> "Ce film est déjà sur la seedbox. Cette version s'y ajoutera."
            else -> "Ce film est déjà en cours de téléchargement. Cette version s'y ajoutera."
        }
        DownloadDialog(release, settings, owned = reminder, onDismiss = { picked = null }, onAdded = { id ->
            picked = null
            state.sentTorrents += id to release
            state.notice = "Téléchargement lancé sur la seedbox."
            // La version choisie est plus bas dans la page : on revient en haut, où s'affiche l'avancement.
            scope.launch {
                listState.scrollToItem(0)
                if (!isPhone) actionsFocus.requestWhenReady()
            }
        })
    }
}

/**
 * Dates à connaître sur la fiche : sorties d'un film tant que l'une est à venir ou récente, première d'une série ou
 * son prochain épisode. Null si tout est passé.
 */
internal fun releaseLine(item: TmdbItem, today: LocalDate = LocalDate.now()): String? {
    if (item.kind == MediaKind.MOVIE) {
        val dates = item.frenchReleases.ifEmpty { return item.firstRelease?.takeIf { it.isAfter(today) }?.let { "Sortie le ${longDate(it)}" } }
        if (dates.none { it.second.isAfter(today.minusMonths(RECENT_MONTHS)) }) return null
        return dates.joinToString("  ·  ") { (step, date) -> "${step.label} ${longDate(date)}" }
    }
    item.firstRelease?.takeIf { it.isAfter(today) }?.let { return "Première le ${longDate(it)}" }
    val next = item.nextEpisodeToAir ?: return null
    val date = isoDate(next.airDate)?.takeIf { !it.isBefore(today) } ?: return null
    return "Saison ${next.seasonNumber}, épisode ${next.episodeNumber} le ${longDate(date)}"
}

/** Ancienneté au-delà de laquelle les dates de sortie d'un film n'apprennent plus rien. */
private const val RECENT_MONTHS = 6L

/** Carte d'un membre de la distribution sur la fiche Découverte ; ouvre sa page acteur. */
@Composable
private fun DiscoverCastCard(person: TmdbCastMember, onClick: () -> Unit) {
    Column(Modifier.width(130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusBox(onClick = onClick, shape = CircleShape) {
            AsyncImage(
                model = TmdbClient.profile(person.profilePath),
                contentDescription = person.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(120.dp).aspectRatio(1f).clip(CircleShape).background(Palette.Raised),
            )
        }
        Text(
            person.name,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp),
        )
        // Ligne toujours présente, même vide : la hauteur de la rangée ne dépend pas des visages affichés.
        person.character.orEmpty().let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/** En-tête dépliable des autres versions d'un téléchargement (replié par défaut). */
@Composable
private fun VersionsToggle(label: String, expanded: Boolean, modifier: Modifier = Modifier, focus: FocusRequester = remember { FocusRequester() }, onToggle: () -> Unit) {
    FocusBox(onClick = onToggle, modifier = modifier.padding(start = LocalScreenPadding.current).focusRequester(focus), shape = CircleShape, focusedScale = 1.03f) { focused ->
        val fg = if (focused) Palette.OnFocus else Palette.Text
        Row(
            Modifier.background(if (focused) Palette.Focus else Palette.Surface.copy(alpha = 0.85f)).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (expanded) "Masquer les autres versions" else label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
            )
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Boutons d'action de la fiche Découverte : bande-annonce, suivi (séries), Ma liste et, si le titre est déjà
 * dans Plex, accès direct à sa fiche bibliothèque.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DiscoverActions(
    kind: MediaKind,
    item: TmdbItem,
    settings: AppSettings,
    inLibrary: PlexItem?,
    libraryPending: Boolean,
    onOpenLibrary: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (settings.tmdbReady) TrailerButton(kind, item.displayTitle, item.year, item.id)
        val track: @Composable () -> Unit = {
            if (settings.indexerReady && settings.delugeReady) TrackButton(TrackedShow.keyFor(item), build = { TrackedShow.of(item, inLibrary?.ratingKey) })
        }
        if (kind == MediaKind.TV) track()
        WatchlistButton(
            WatchlistTitle(
                type = if (kind == MediaKind.TV) "show" else "movie",
                titles = listOfNotNull(item.displayTitle, item.originalTitle, item.originalName),
                year = item.year,
                tmdbId = item.id,
            ),
        )
        // Un film déjà dans la bibliothèque n'a plus rien à attendre ; une série, si. En dernier : « Téléchargement auto »
        // ou « Dans ta biblio » arrive avec la réponse de Plex, sans déplacer les autres boutons.
        if (kind == MediaKind.MOVIE && inLibrary == null && !libraryPending) track()
        inLibrary?.let {
            CircleActionButton(Icons.Default.VideoLibrary, "Dans ta biblio", { onOpenLibrary(it.ratingKey) }, active = true)
        }
    }
}

/** Avancement du titre dans Deluge ou, le temps que Deluge le montre, l'annonce du lancement. */
@Composable
private fun DownloadProgress(torrent: Torrent?, notice: String?, narrow: Boolean, modifier: Modifier) {
    // La carte arrive après la fiche : ce qui est dessous glisse vers le bas au lieu de sauter.
    Box(Modifier.fillMaxWidth().animateContentSize()) {
        when {
            torrent != null -> if (narrow) NarrowTorrentGauge(torrent, modifier) else CompactTorrentGauge(torrent, modifier)
            notice != null -> Text(notice, style = MaterialTheme.typography.bodyLarge, color = Palette.Good, modifier = modifier)
        }
    }
}

/** Bloc téléchargement de la fiche : état de la recherche sur l'indexeur. [owned] : on a déjà le film, son titre est plus bas. */
@Composable
private fun DiscoverDownloadStatus(
    item: TmdbItem,
    settings: AppSettings,
    searching: Boolean,
    owned: Boolean,
    libraryPending: Boolean,
    releases: List<Release>?,
    searchError: String?,
    asked: Boolean,
    onSearch: () -> Unit,
) {
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Au-dessus du bouton : dessous, le message pouvait rester hors de l'écran.
        searchError?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Palette.Danger) }
        when {
            !settings.indexerReady || !settings.delugeReady ->
                Text("Renseigne l'indexeur et Deluge dans Réglages pour télécharger.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
            releases == null && (searchError != null || asked) ->
                PillButton(if (searching) "Recherche en cours…" else "Chercher ${settings.onIndexer}", { if (!searching) onSearch() })
            owned -> Unit
            // Même titre pendant la recherche et avec les résultats : seule la carte dessous change.
            searching || releases == null || releases.isNotEmpty() ->
                Text("Disponible au téléchargement", style = MaterialTheme.typography.titleLarge, color = if (libraryPending) Color.Transparent else Palette.Text)
            else -> Text("Rien trouvé ${settings.onIndexer} pour « ${item.displayTitle} ».", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
        }
    }
}

/** Rangée « Distribution et équipe » de la fiche Découverte ; chaque visage ouvre la page de l'acteur. */
@Composable
private fun DiscoverCastRow(cast: List<TmdbCastMember>?, onOpenActor: (String) -> Unit) {
    Column(Modifier.padding(top = 28.dp)) {
        Text(
            "Distribution et équipe",
            style = MaterialTheme.typography.titleLarge,
            color = Palette.Text,
            modifier = Modifier.padding(start = LocalScreenPadding.current),
        )
        if (cast == null) {
            CastRowSkeleton()
            return@Column
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(cast, key = { index, person -> "$index-${person.id}" }) { _, person ->
                DiscoverCastCard(person) { onOpenActor(person.name) }
            }
        }
    }
}
