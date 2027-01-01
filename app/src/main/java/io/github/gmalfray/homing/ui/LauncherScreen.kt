package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.data.PreviewGuard
import io.github.gmalfray.homing.data.reported
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.SystemClock
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gmalfray.homing.MainActivity
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.launcher.LaunchApp
import io.github.gmalfray.homing.data.launcher.LauncherApps
import io.github.gmalfray.homing.data.launcher.SystemNotices
import io.github.gmalfray.homing.data.media.HomingNotificationListener
import io.github.gmalfray.homing.data.media.RemoteKeysService
import io.github.gmalfray.homing.data.media.NowPlayingController
import io.github.gmalfray.homing.data.media.musicPlaying
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.weather.WeatherNow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Appuis sur la touche Accueil reçus par le launcher. [inFront] : il était déjà à l'écran au dernier. */
data class HomePress(val count: Int = 0, val inFront: Boolean = false)

/**
 * Accueil launcher plein écran, calqué sur Google TV : onglets en haut, héros en carrousel (nouveautés
 * Homing + nouveautés des plateformes via TMDb), rangée « Applications favorites », puis le contenu
 * Homing en cartes paysage. Le menu est caché (voir [HiddenMenu]).
 *
 * C'est aussi l'accueil de l'app sur télé : elle fournit alors [navigate], qui ouvre une route sur place. Sans
 * lui, l'app Homing reste le point d'entrée des médias (deep-links).
 */
@Composable
fun LauncherScreen(homePress: HomePress = HomePress(), navigate: ((String) -> Unit)? = null) {
    // Dans l'app, l'accueil n'a rien de ce qui est propre à l'appareil : applications, Replay et direct, lecteur
    // du système, réglages d'Android.
    val standalone = navigate == null
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settingsState by app.settings.flow.collectAsStateWithLifecycle(initialValue = app.settings.latest)
    val settings = settingsState ?: run { CenterMessage("", loading = true); return }

    fun openRoute(route: String) {
        if (navigate != null) return navigate(route)
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).apply { action = Intent.ACTION_VIEW; data = Uri.parse("homing://open/$route"); putExtra(MainActivity.EXTRA_FROM_LAUNCHER, true) })
        }
    }

    // Premier lancement : l'assistant s'ouvre tout seul, une fois, après l'ident. L'écran reste vide d'ici là, pour ne
    // pas montrer un accueil aussitôt recouvert. Quitté en route, l'accueil propose de reprendre l'assistant.
    var openingSetup by remember { mutableStateOf(standalone && !settings.setupDone && !app.setupOffered) }
    if (openingSetup) {
        LaunchedEffect(introConsumed) {
            app.firstContentReady.value = true
            if (!introConsumed) return@LaunchedEffect
            app.setupOffered = true
            openRoute(Routes.HOME)
        }
        // En pause, le launcher est encore à l'écran : on attend qu'il soit entièrement recouvert, ou qu'on y revienne.
        LifecycleStartEffect(Unit) { onStopOrDispose { if (app.setupOffered) openingSetup = false } }
        LifecycleResumeEffect(Unit) {
            if (app.setupOffered) openingSetup = false
            onPauseOrDispose { }
        }
        return
    }

    fun start(intent: Intent?) { intent?.let { runCatching { context.startActivity(it) } } }
    fun launchPkg(pkg: String) { start(LauncherApps.launchIntent(context, pkg)) }
    fun stopAction(target: LaunchApp): (() -> Unit)? = if (!LauncherApps.canStopOthers) null else ({
        LauncherApps.stop(context, target.packageName)
        Toast.makeText(context, "Arrêt de ${target.label} demandé", Toast.LENGTH_SHORT).show()
    })

    // Titre de « Ma liste » : sa fiche dans la bibliothèque s'il y est, sinon celle des Nouveautés.
    var openingListed by remember { mutableStateOf<Job?>(null) }
    fun openListed(item: TmdbItem) {
        if (openingListed?.isActive == true) return
        openingListed = scope.launch {
            val entry = app.watchlist.flow.first()?.firstOrNull { it.tmdbId == item.id && it.kind == item.kind }
            openRoute(entry?.let { app.watchlistRoute(it) } ?: "discover/${item.kind.path}/${item.id}")
        }
    }

    // Applications favorites : elles conditionnent aussi les nouveautés plateforme du carrousel (héros).
    var allApps by remember { mutableStateOf(if (standalone) LauncherApps.installed(context) else emptyList()) }
    if (standalone) OnPackagesChanged { allApps = withContext(Dispatchers.IO) { LauncherApps.installed(context) } }
    val defaultPins = remember(allApps) { if (standalone) LauncherApps.defaultPins(context) else emptyList() }
    val pinnedPkgs = settings.pinnedApps ?: defaultPins
    val pinnedApps = remember(pinnedPkgs, allApps) { pinnedPkgs.mapNotNull { pkg -> allApps.firstOrNull { it.packageName == pkg } } }

    // Replay : l'app Oqee de la Freebox gère le rattrapage. On n'affiche l'onglet que si elle est installée.
    val oqeePkg = remember(allApps) { TV_APP_PACKAGES.firstOrNull { pkg -> allApps.any { it.packageName == pkg } } }
    fun openReplay() {
        val pkg = oqeePkg ?: return
        // Deep-link vers l'onglet Replay de l'accueil Oqee. https://oq.ee/replay/ sans identifiant ouvre
        // la fiche ReplayDetailsActivity vide (écran noir) : il faut viser l'accueil, où /home/replay
        // sélectionne l'onglet Replay. CLEAR_TASK pour y revenir même si l'app tourne déjà ; repli sur
        // l'ouverture simple si le deep-link ne résout pas.
        val deep = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://oq.ee/home/replay"))
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (deep.resolveActivity(context.packageManager) != null) start(deep) else launchPkg(pkg)
    }

    val playStoreIntent = remember(allApps) { if (standalone) LauncherApps.playStoreIntent(context) else null }

    // Contenu des rangées dans un ViewModel (voir LauncherViewModel) : réaffiché d'un bloc à l'ouverture.
    val model: LauncherViewModel = viewModel { LauncherViewModel(app) }
    val state by model.state.collectAsStateWithLifecycle()
    val libraries = state.feed.libraries
    val slots = remember(state, settings.launcherRows) {
        revealSlots(state, settings.launcherRows).filter { standalone || it.id != RAIL_LIVE }
    }
    val followed = rememberFollowed()
    val badgeOf = rememberLibraryBadges(
        settings,
        released = state.feed.nouveautes,
        // « Ma liste » en dernier : elle peut être longue, et les recherches sont espacées.
        others = remember(slots) {
            slots.mapNotNull { it.row as? LaunchRow.Tmdb }.filter { it.id != RAIL_NOUVEAUTES }.sortedBy { it.id == RAIL_WATCHLIST }.flatMap { it.items }
        },
    )
    var weather by remember { mutableStateOf<WeatherNow?>(null) }

    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    LaunchedEffect(refresh, settings.plexReady, settings.plexServerUrl, settings.tmdbReady, settings.indexerReady, settings.themes) {
        model.refresh(settings)
    }

    // L'ident de démarrage s'efface dès que la rangée du haut est en place (ou qu'il n'y a rien à attendre).
    val firstRowReady = slots.firstOrNull()?.row != null
    val nothingToWait = !settings.setupDone || !settings.plexReady || state.late || (state.pending.isEmpty() && !state.firstLoad)
    LaunchedEffect(firstRowReady, nothingToWait) {
        if (firstRowReady || nothingToWait) app.firstContentReady.value = true
    }

    // Météo du launcher : géocodée depuis la ville réglée (Open-Meteo), rafraîchie si la ville change.
    // Sans réponse (box démarrée avant le réseau), on redemande, de moins en moins souvent.
    WhileVisibleEffect(settings.weatherCity) {
        var wait = WEATHER_RETRY_MS
        while (true) {
            val current = runCatching { app.weather.current(settings.weatherCity) }.reported("Launcher · Météo current").getOrNull()
            weather = current
            if (settings.weatherCity.isBlank()) return@WhileVisibleEffect
            delay(if (current != null) WEATHER_REFRESH_MS else wait)
            if (current == null) wait = (wait * 2).coerceAtMost(WEATHER_REFRESH_MS)
        }
    }

    fun savePins(list: List<String>) { scope.launch { app.settings.update { it.copy(pinnedApps = list) } } }
    fun toggleHidden(pkg: String) {
        scope.launch { app.settings.update { it.copy(hiddenApps = if (pkg in it.hiddenApps) it.hiddenApps - pkg else it.hiddenApps + pkg) } }
    }
    var showPicker by remember { mutableStateOf(false) }
    // Tiroir « Applications » : la grille de toutes les apps installées, pour en lancer n'importe laquelle.
    var showDrawer by remember { mutableStateOf(false) }
    // Panneau de réglages (engrenage) : organiser l'accueil et accès aux réglages système de la box.
    var showSettings by remember { mutableStateOf(false) }
    // « Organiser l'accueil » en overlay : on reste dans le launcher, sans ouvrir l'app.
    var showConfig by remember { mutableStateOf(false) }
    var showThemes by remember { mutableStateOf(false) }
    // Recherche (loupe) en overlay : champ, dictée et résultats, sans quitter le launcher. Une fiche s'ouvre
    // par-dessus, dans Homing : Retour ramène à la recherche telle quelle, sur le même titre.
    var showSearch by remember { mutableStateOf(false) }
    // Dans l'app, l'accueil disparaît derrière la fiche, et son calque avec lui : la recherche y est donc un écran.
    fun openSearch() { if (standalone) showSearch = true else openRoute(Routes.SEARCH) }
    // Menu caché : double appui sur Gauche, ou bouton en haut à gauche.
    var showMenu by remember { mutableStateOf(false) }
    // Titre de « Continuer à regarder » à retirer, via l'appui long.
    var removing by remember { mutableStateOf<PlexItem?>(null) }
    var movingPkg by remember { mutableStateOf<String?>(null) }
    // Appli du tiroir dont le menu est ouvert, par-dessus le tiroir.
    var drawerMenuFor by remember { mutableStateOf<LaunchApp?>(null) }
    // Appli favorite dont le menu (ouvrir/déplacer/arrêter/désinstaller) est ouvert, via l'appui long.
    var appMenuFor by remember { mutableStateOf<LaunchApp?>(null) }
    fun moveBy(pkg: String, delta: Int) {
        val list = pinnedPkgs.toMutableList()
        val idx = list.indexOf(pkg)
        val to = idx + delta
        if (idx < 0 || to < 0 || to >= list.size) return
        list.removeAt(idx)
        list.add(to, pkg)
        savePins(list)
    }

    // Lecteur « en cours de lecture » (sessions média du système).
    val nowPlaying = remember { NowPlayingController(context) }
    // Notifications du système (cloche de la barre du haut), par le même accès que le lecteur.
    val notices by SystemNotices.flow.collectAsStateWithLifecycle()
    // L'accès peut être donné ou retiré pendant que l'accueil est affiché (par adb sur la Freebox) : on le relit
    // quand Android connecte ou déconnecte le service.
    DisposableEffect(refresh, notices != null) {
        if (standalone) nowPlaying.start()
        onDispose { nowPlaying.stop() }
    }

    val noticeCount = if (standalone) notices.orEmpty().size else 0
    var showNotices by remember { mutableStateOf(false) }

    val update by app.updater.state.collectAsStateWithLifecycle()
    var showUpdate by remember { mutableStateOf(false) }

    val settingsIntent = remember { if (standalone) LauncherApps.settingsIntent(context) else null }
    val profileIntent = remember { if (standalone) LauncherApps.profileIntent(context) else null }

    val heroLabel = settings.indexerName.let { if (it.isBlank()) "Nouveauté" else "Aujourd'hui sur $it" }

    // Hero = en-tête fixe compact qui suit le focus des rangées (façon Dispatch) : son bandeau d'info reste
    // visible pendant qu'on parcourt les rangées. Débounce : on n'applique la carte focalisée (donc on ne
    // charge fond + logo) qu'une fois le focus posé (~140 ms), pour ne pas charger les visuels de chaque
    // vignette survolée en défilement rapide. Clé de la fluidité sur la Freebox.
    var pendingHero by remember { mutableStateOf<HeroCard?>(null) }
    var focusedHero by remember { mutableStateOf<HeroCard?>(null) }
    // Clé = média ET rangée : un même film présent dans deux rangées (Tendances, Au cinéma) doit quand même
    // mettre à jour l'étiquette du héros quand on passe de l'une à l'autre.
    LaunchedEffect(pendingHero?.dedupKey, pendingHero?.source, pendingHero?.rail) {
        if (pendingHero == null) { focusedHero = null; return@LaunchedEffect }
        delay(140)
        focusedHero = pendingHero
    }
    // Focus de départ : la première rangée de l'ordre choisi (voir InitialRowFocus). Si une source trop lente
    // livre sa rangée après coup, le focus reste sur la rangée déjà choisie au lieu de remonter.
    // Dans l'app, revenir d'une fiche recrée l'accueil : le focus retourne alors à la carte quittée.
    val returnFocus = if (standalone) null else rememberReturnFocus()
    var userMoved by remember { mutableStateOf(returnFocus?.last != null) }
    LaunchedEffect(Unit) {
        if (returnFocus?.last != null && !returnFocus.awaitRestored()) userMoved = false
    }
    // Plex ne répond pas : on le redemande tout seul, sinon l'accueil resterait sur son ancien contenu.
    AutoRetry(state.error != null) {
        if (runCatching { app.plex.libraries() }.isSuccess) {
            if (state.feed.isBlank) userMoved = false
            model.refresh(settings, force = true)
        }
    }

    var keptRow by remember { mutableStateOf<String?>(null) }
    val startSlot = slots.firstOrNull { it.id == keptRow && it.row != null } ?: slots.firstOrNull()?.takeIf { it.row != null }
    LaunchedEffect(state.late, startSlot?.id) { if (state.late && keptRow == null) keptRow = startSlot?.id }

    // Carte par défaut (avant tout focus) : celle qui va recevoir le focus, pour que le bandeau ne change pas
    // de film juste après l'affichage.
    val defaultHero = remember(startSlot, settings, heroLabel) { startSlot?.row?.firstHero(settings, heroLabel)?.copy(rail = startSlot.id) }
    val displayHero = focusedHero ?: defaultHero
    // Bandeau : le texte et le logo-titre arrivent ensemble. On laisse au logo (caché HTTP) un court instant
    // plutôt que d'afficher le titre en texte puis de le remplacer.
    var heroShown by remember { mutableStateOf<HeroShown?>(null) }
    LaunchedEffect(displayHero?.dedupKey, displayHero?.source, displayHero?.rail) {
        val card = displayHero ?: run { heroShown = null; return@LaunchedEffect }
        val kind = card.tmdbKind
        val id = card.tmdbId
        val plex = card.plex
        if (plex == null && (kind == null || id == null)) { heroShown = HeroShown(card, null); return@LaunchedEffect }
        val logo = async {
            runCatching {
                // Média Plex : même recherche (et même cache) que sa vignette, pour montrer le même logo aux deux endroits.
                if (plex != null) app.railTitleLogo(plex) else if (kind != null && id != null) app.tmdb.titleLogo(kind, id) else null
            }.reported("Launcher · logo-titre du bandeau").getOrNull()
        }
        if (withTimeoutOrNull(HERO_LOGO_WAIT_MS) { logo.join() } == null) heroShown = HeroShown(card, null)
        heroShown = HeroShown(card, logo.await())
    }
    // Apercu facon Netflix : apres quelques secondes passees sur une meme vignette (hero stable), on joue
    // sa bande-annonce a la place du fond, derriere les memes voiles. Pour une chaine, c'est son direct ; si Free ne
    // le diffuse pas sur le reseau local, la bande-annonce du film ou de la serie en cours. Le son au depart suit le reglage (coupe par
    // defaut) ; la touche muet le bascule, et ce choix est conserve d'un apercu a l'autre.
    var preview by remember { mutableStateOf<HeroPreview?>(null) }
    var trailerMuted by remember(settings.previewSound) { mutableStateOf(!settings.previewSound) }
    val muteFocus = remember { FocusRequester() }
    var soundFocused by remember { mutableStateOf(false) }
    // Bande-annonce automatique coupée pour cette rangée dans « Organiser l'accueil » : on garde l'image fixe.
    val autoTrailer = autoTrailer(displayHero?.rail, settings.launcherRows)
    // Bande-annonce arrivée au bout de ses passages : l'image fixe reste tant que la télécommande n'a pas servi,
    // même si le bandeau change tout seul (rangées actualisées, accueil recréé).
    var trailerRest by rememberSaveable { mutableStateOf(false) }
    // Lecteur YouTube déjà chargé (voir plus bas).
    var warmPlayer by remember { mutableStateOf(false) }
    // Bande-annonce arrêtée faute de mémoire : changé pour la relancer dès que la place est revenue.
    var trailerRetry by remember { mutableIntStateOf(0) }
    // Retour après une longue absence, souvent l'allumage de la box : elle est déjà très occupée, et créer le lecteur
    // de bande-annonce à ce moment-là figerait l'accueil. [calmUntil] est l'heure à partir de laquelle il peut l'être.
    val longAway = remember { booleanArrayOf(false) }
    val calmUntil = remember { longArrayOf(0L) }
    LifecycleStartEffect(Unit) {
        if (longAway[0]) {
            longAway[0] = false
            calmUntil[0] = SystemClock.elapsedRealtime() + CALM_MS
            trailerRetry++
        }
        onStopOrDispose { }
    }
    suspend fun awaitCalm() { delay(calmUntil[0] - SystemClock.elapsedRealtime()) }
    // Enchaînement : tour de rangée en cours (null dès que la télécommande sert), et pause avant la carte suivante
    // (null : on ne bouge pas).
    var tour by remember { mutableStateOf<RailTour?>(null) }
    var nextCardIn by remember { mutableStateOf<Long?>(null) }
    fun stopTour() { tour = null; nextCardIn = null }
    // Depuis quand la carte affichée l'est.
    val cardShownAt = remember { longArrayOf(0L) }
    fun pauseBeforeNext() = RailTour.pauseAfter(SystemClock.elapsedRealtime() - cardShownAt[0])
    // Android signale encore du son plusieurs secondes après celui de l'aperçu lui-même : ce n'est pas de la musique.
    val previewSoundEnd = remember { longArrayOf(0L) }
    // Sans l'accès aux notifications, rien ne distingue les deux : la musique passe avant.
    fun otherMusic() = musicPlaying(context) &&
        (!nowPlaying.accessGranted || nowPlaying.info?.isPlaying == true || previewSoundEnd[0] == 0L || SystemClock.elapsedRealtime() - previewSoundEnd[0] > PREVIEW_SOUND_TAIL_MS)
    LaunchedEffect(displayHero?.dedupKey, displayHero?.live?.streamUrl, autoTrailer, trailerRetry) {
        preview = null
        cardShownAt[0] = SystemClock.elapsedRealtime()
        if (trailerRest) return@LaunchedEffect
        val k = displayHero?.tmdbKind
        val cid = displayHero?.tmdbId
        val live = displayHero?.live
        val plex = displayHero?.plex?.takeIf { settings.tmdbReady }
        // Appareil d'entrée de gamme : la WebView YouTube en fond coûte trop au GPU, on garde l'image fixe.
        if (autoTrailer && (live != null || plex != null || (k != null && cid != null)) && !app.lowEnd) {
            // On va chercher la clef TMDb pendant le delai d'apercu, pas apres : quand il est
            // ecoule la clef est deja prete, seule la mise en tampon de la video reste a faire.
            val ahead = async {
                if (live?.streamUrl != null) return@async HeroPreview.Live(live.streamUrl)
                runCatching {
                    when {
                        live != null -> live.kind?.let { app.tmdb.broadcastTrailer(it, live.title, live.year) }
                        plex != null -> app.trailer(plex)
                        k != null && cid != null -> app.tmdb.trailer(k, cid)
                        else -> null
                    }
                }.reported("Launcher · TMDb trailer").getOrNull()?.let { HeroPreview.Trailer(it.key) }
            }
            delay(settings.previewDelayMs.toLong())
            awaitCalm()
            val ready = ahead.await()
            if (ready is HeroPreview.Trailer && !otherMusic()) {
                suspend fun note(event: String) = withContext(Dispatchers.IO) {
                    app.previewGuard.note("$event ${ready.key} (${displayHero?.title})")
                }
                // Mémoire trop juste : l'image fixe reste, et la bande-annonce part toute seule quand la place est là.
                if (!app.previewGuard.hasRoom(warmPlayer)) {
                    note("bande-annonce en attente")
                    while (!app.previewGuard.hasRoom(warmPlayer)) delay(PreviewGuard.RETRY_MS)
                }
                note("bande-annonce")
            }
            // La musique en cours passe avant l'aperçu, qui peut la mettre en pause.
            if (!otherMusic()) preview = ready
            if (ready != null) return@LaunchedEffect
        } else if (tour != null) {
            delay(settings.previewDelayMs.toLong())
        }
        // Titre sans bande-annonce : son image reste quelques secondes, ou pour de bon si la télécommande y a mené.
        if (tour != null) nextCardIn = pauseBeforeNext()
    }

    // Le hero n'est plus focusable : au chargement, on pose le focus sur le contenu (première rangée).
    val contentFocus = remember { FocusRequester() }
    // Retour aux rangées depuis le bouton son : sur la carte quittée. Demander le focus à la liste le poserait
    // sur la première carte, donc sur un autre film, dont la bande-annonce démarrerait aussitôt.
    val lastCard = remember { LastCard() }
    val railMemory = rememberSaveable { HashMap<String, String>() }
    fun focusRows() {
        val back = lastCard.requester?.let { card -> runCatching { card.requestFocus() }.getOrDefault(false) } ?: false
        if (!back) runCatching { contentFocus.requestFocus() }
    }
    val listState = rememberLazyListState()
    var focusedRow by remember { mutableIntStateOf(0) }
    // Son identifiant : une rangée arrivée au-dessus entre-temps décale les numéros.
    var focusedSlot by remember { mutableStateOf<String?>(null) }
    // focusTick : incrémenté à chaque focus pour re-épingler la rangée en haut en navigation horizontale.
    var focusTick by remember { mutableIntStateOf(0) }
    // Pas de défilement forcé tant qu'aucun focus réel n'a eu lieu (premier affichage, reprise).
    LaunchedEffect(focusedRow, focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        runCatching { listState.animateScrollToItem(focusedRow) }
    }
    val firstRowFocus = remember { FocusRequester() }
    // Aucune rangée au bout du compte : le focus va au bouton du message (connecter Plex, réessayer).
    val noRows = slots.isEmpty() && state.pending.isEmpty() && !state.firstLoad
    val emptyContent = !settings.setupDone || !settings.plexReady || noRows
    LaunchedEffect(emptyContent) {
        if (emptyContent) { delay(150); if (!userMoved) runCatching { contentFocus.requestFocus() } }
    }

    // Barre du haut atteignable de partout : un double appui « haut » rapide y saute directement, sinon il
    // faut remonter toutes les rangées une à une pour revenir aux applis et aux onglets.
    val topBarFocus = remember { FocusRequester() }
    var lastUpAt by remember { mutableLongStateOf(0L) }
    var lastLeftAt by remember { mutableLongStateOf(0L) }
    // Carte sélectionnée avant le premier des deux appuis sur Gauche : on y revient à la fermeture du menu.
    var cardBeforeLeft by remember { mutableStateOf<FocusRequester?>(null) }
    // Même chose pour les deux appuis sur Haut : le premier est déjà monté d'une rangée.
    var cardBeforeUp by remember { mutableStateOf<FocusRequester?>(null) }
    var rowsFocused by remember { mutableStateOf(false) }
    val deckFocus = remember { FocusRequester() }
    // Titre qui vient d'être retiré : sa carte emporte le focus en disparaissant. On le rend à sa voisine.
    var removedKey by remember { mutableStateOf<String?>(null) }
    val removalShown = removedKey != null && state.feed.onDeck.none { it.ratingKey == removedKey }
    LaunchedEffect(removalShown) {
        if (!removalShown) return@LaunchedEffect
        repeat(REMOVAL_FRAMES) {
            withFrameNanos { }
            if (!rowsFocused && !runCatching { deckFocus.requestFocus() }.getOrDefault(false)) focusRows()
        }
        removedKey = null
    }
    val panelOpen = showMenu || showSearch || showSettings || showConfig || showDrawer || showPicker || showNotices ||
        appMenuFor != null || removing != null

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(nextCardIn) {
        delay(nextCardIn ?: return@LaunchedEffect)
        val rail = lastCard.rail
        // Pas de changement de carte dans le dos de quelqu'un : barre du haut, panneau, autre app ou musique.
        val free = rowsFocused && !panelOpen && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !otherMusic()
        val now = SystemClock.elapsedRealtime()
        val current = tour ?: RailTour(now)
        val move = if (free && rail != null) current.move(now, rail.cards()) else RailTour.Move.STOP
        if (move == RailTour.Move.NEXT) tour = current else { tour = null; trailerRest = true }
        if (move != RailTour.Move.STOP && rail != null) {
            // La sélection a quitté la première carte : une actualisation ne doit plus l'y ramener.
            userMoved = true
            if (!rail.selectNext()) { tour = null; trailerRest = true }
        }
        nextCardIn = null
    }
    // Accueil quitté (fiche, autre app, veille) : au retour, on repart de la carte affichée.
    LifecycleResumeEffect(Unit) { onPauseOrDispose { stopTour() } }

    // Touche Accueil : elle ferme la fenêtre ouverte. Sans fenêtre, elle ramène à la première rangée.
    LaunchedEffect(homePress) {
        if (homePress.count == 0) return@LaunchedEffect
        stopTour()
        val closing = panelOpen || movingPkg != null
        showMenu = false
        showSearch = false
        showSettings = false
        showConfig = false
        showDrawer = false
        showPicker = false
        drawerMenuFor = null
        appMenuFor = null
        removing = null
        movingPkg = null
        if (closing || !homePress.inFront || emptyContent) return@LaunchedEffect
        runCatching { listState.scrollToItem(slots.indexOf(startSlot).coerceAtLeast(0)) }
        withFrameNanos { }
        runCatching { firstRowFocus.requestFocus() }
    }

    // Musique lancée pendant qu'un panneau masquait l'aperçu : il ne reprend pas à la fermeture.
    LaunchedEffect(panelOpen) { if (!panelOpen && otherMusic()) preview = null }
    val previewHeard = preview != null && !trailerMuted && !panelOpen
    DisposableEffect(previewHeard) {
        onDispose { if (previewHeard) previewSoundEnd[0] = SystemClock.elapsedRealtime() }
    }
    // Retour d'une autre app : le son en cours peut être le sien.
    LifecycleResumeEffect(Unit) { onPauseOrDispose { previewSoundEnd[0] = 0L } }

    // Muet n'est pris a la TV que pendant un apercu visible ; volume +/- lui reste toujours.
    LifecycleResumeEffect(preview != null && !panelOpen, settings.previewSound) {
        val toggle = {
            // Le bouton son disparaît quand le son s'allume : s'il avait le focus, on le rend aux rangées.
            if (trailerMuted && soundFocused) focusRows()
            trailerMuted = !trailerMuted
        }
        if (preview != null && !panelOpen) RemoteKeysService.muteKey.action = toggle
        onPauseOrDispose { if (RemoteKeysService.muteKey.action === toggle) RemoteKeysService.muteKey.action = null }
    }

    // Lecteur YouTube préparé pendant que la sélection se pose, pour que la première bande-annonce arrive plus vite.
    // Pas pendant un défilement : sa création fige l'image un instant. Au repos, sa mémoire est rendue.
    val trailersOn = !app.lowEnd && settings.tmdbReady && firstRowReady && !trailerRest && slots.any { autoTrailer(it.id, settings.launcherRows) }
    LaunchedEffect(trailersOn, pendingHero?.dedupKey, trailerRetry) {
        if (trailersOn && !warmPlayer) { delay(PLAYER_WARM_UP_MS); awaitCalm() }
        warmPlayer = trailersOn && (warmPlayer || app.previewGuard.hasRoom(playerReady = false))
    }
    // Mémoire vraiment basse : on arrête la bande-annonce et on rend son lecteur. Elle reprendra quand la place sera là.
    val dropTrailerIfShort by rememberUpdatedState {
        val playing = preview is HeroPreview.Trailer
        if (warmPlayer || playing) {
            val short = app.previewGuard.isShort()
            if (short) {
                app.previewGuard.ranShort()
                if (soundFocused) focusRows()
                preview = null
                warmPlayer = false
                trailerRetry++
            }
            short
        } else false
    }
    fun noteMemory(event: String) { scope.launch(Dispatchers.IO) { app.previewGuard.note(event) } }
    LaunchedEffect(preview) {
        while (preview is HeroPreview.Trailer) {
            delay(PreviewGuard.CHECK_MS)
            if (dropTrailerIfShort()) noteMemory("bande-annonce arrêtée, mémoire basse")
        }
    }
    // L'alerte d'Android ne fait que déclencher un contrôle immédiat : seule, elle ne prouve pas un manque.
    val onMemoryAlert by rememberUpdatedState {
        val playing = preview is HeroPreview.Trailer
        if (dropTrailerIfShort()) noteMemory("${if (playing) "bande-annonce arrêtée" else "lecteur libéré"}, mémoire basse après une alerte d'Android")
        else if (playing) noteMemory("alerte d'Android, la bande-annonce continue")
    }
    DisposableEffect(Unit) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) onMemoryAlert()
            }
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Remplacé par onTrimMemory") override fun onLowMemory() = onMemoryAlert()
        }
        app.registerComponentCallbacks(callbacks)
        onDispose { app.unregisterComponentCallbacks(callbacks) }
    }

    val festive = rememberFestiveShow()
    Box(Modifier.fillMaxSize().background(TvPalette.Background)) {
        // Un panneau s'ouvre par-dessus sans mettre le launcher en pause : on coupe la bande-annonce, dont le son
        // couvrirait la dictée de la recherche ou continuerait derrière les réglages. Elle reprend au même endroit à la fermeture.
        LauncherBackdrop(displayHero?.backdropUrl, preview, trailerMuted, held = panelOpen, if (settings.previewChain) 1 else settings.previewPlays, warmPlayer, onBlurry = { app.tmdb.insteadOf(it)?.key }, onLongAway = {
            // Au retour seulement, la bande-annonce repart de l'image fixe, une fois la box réveillée.
            preview = null
            warmPlayer = false
            longAway[0] = true
        }, onFinished = {
            // Le bouton son disparaît avec la vidéo : s'il avait le focus, on le rend aux rangées.
            if (soundFocused) focusRows()
            preview = null
            if (settings.previewChain) nextCardIn = pauseBeforeNext() else trailerRest = true
        })
        // Jour de fête : derrière la barre et les cartes, qui restent lisibles.
        festive?.let {
            FestiveSky(it)
            Garland(it.day)
        }
        Column(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) { userMoved = true; trailerRest = false; stopTour() }
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastUpAt in 1..DOUBLE_PRESS_MS) {
                        lastUpAt = 0L
                        // Le bandeau, les rangées et le retour par Bas restent sur la carte de départ.
                        cardBeforeUp?.let { card -> runCatching { card.requestFocus() } }
                        // Apercu en cours : le double-haut amene sur le bouton son (depuis n'importe quelle
                        // rangee, sans changer de hero donc sans couper la video). Sinon, barre du haut.
                        if (preview != null && trailerMuted) {
                            runCatching { muteFocus.requestFocus() }
                        } else {
                            // Ne pas remonter la liste : une autre rangée passerait sous le bandeau de cette carte.
                            runCatching { topBarFocus.requestFocus() }
                        }
                        return@onPreviewKeyEvent true
                    }
                    lastUpAt = now
                    cardBeforeUp = lastCard.requester.takeIf { rowsFocused }
                }
                // Double Gauche : le menu. Gauche maintenue fait seulement défiler la rangée, et sert à placer
                // une appli pendant son déplacement.
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft && e.nativeKeyEvent.repeatCount == 0 && movingPkg == null) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastLeftAt in 1..DOUBLE_PRESS_MS) {
                        lastLeftAt = 0L
                        cardBeforeLeft?.let { card -> runCatching { card.requestFocus() } }
                        showMenu = true
                        return@onPreviewKeyEvent true
                    }
                    lastLeftAt = now
                    cardBeforeLeft = lastCard.requester.takeIf { rowsFocused }
                }
                false
            },
        ) {
            // Barre du haut : onglets à gauche, horloge + réglages + profil à droite.
            LauncherTopBar(
                showApps = standalone,
                homeFocus = topBarFocus.takeUnless { standalone },
                showReplay = oqeePkg != null,
                weather = weather,
                onApps = { showDrawer = true },
                onReplay = { openReplay() },
                onPlayStore = playStoreIntent?.let { { start(it) } },
                notifications = noticeCount,
                onNotifications = { showNotices = true },
                onUpdate = if (update.release != null && !app.apkInstaller.testBuild) ({ showUpdate = true }) else null,
                onSearch = { openSearch() },
                onSettings = { showSettings = true },
                onProfile = profileIntent?.let { { start(it) } },
                onMenu = { showMenu = true },
            )

            // Deuxième ligne (launcher seulement), juste sous les onglets : applis favorites à gauche, lecteur média à droite.
            if (standalone) Row(
                Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TopBarApps(
                    apps = pinnedApps,
                    movingPkg = movingPkg,
                    firstFocus = topBarFocus,
                    onLaunch = { if (movingPkg == null) start(LauncherApps.launchIntent(context, it.packageName)) },
                    onStartMove = { if (movingPkg == null) appMenuFor = it },
                    onMoveLeft = { moveBy(it.packageName, -1) },
                    onMoveRight = { moveBy(it.packageName, 1) },
                    onEndMove = { movingPkg = null },
                    onAdd = { showPicker = true },
                    onOpenHoming = { openRoute("home") },
                )
                Spacer(Modifier.weight(1f))
                val mini = nowPlaying.info
                if (nowPlaying.accessGranted && mini != null) {
                    MiniPlayer(
                        info = mini,
                        onPlayPause = { nowPlaying.playPause() },
                        onPrev = { nowPlaying.previous() },
                        onNext = { nowPlaying.next() },
                        onFocus = { pendingHero = null; focusedHero = null },
                    )
                }
            }

            when {
                !settings.setupDone -> CenterMessage("Homing n'est pas encore configuré.", Modifier.focusRequester(contentFocus)) {
                    TvPill("Configurer Homing", {
                        // Au retour, le bouton a disparu : comme à l'ouverture, le focus ira à la première rangée.
                        userMoved = false
                        openRoute(Routes.HOME)
                    })
                }
                !settings.plexReady -> CenterMessage("Ouvre Homing pour connecter ton serveur Plex.", Modifier.focusRequester(contentFocus)) {
                    TvPill("Ouvrir Homing", { openRoute("home") })
                }
                noRows -> CenterMessage(state.error ?: "Aucune rangée à afficher pour le moment.", Modifier.focusRequester(contentFocus)) {
                    TvPill("Réessayer", {
                        // Le bouton disparaît : comme à l'ouverture, le focus ira à la première rangée.
                        userMoved = false
                        model.refresh(settings, force = true)
                    })
                }
                else -> {
                    // Accès au lecteur pas encore donné : carton d'activation fixe, entre les applis favorites et
                    // les rangées. Le bandeau se resserre d'autant, pour que les rangées ne descendent pas.
                    val showEnable = standalone && !nowPlaying.accessGranted && nowPlaying.canRequestAccess
                    if (showEnable) EnablePlayerCard(onEnable = { nowPlaying.openAccessSettings() })
                    // En-tête fixe : le hero reste visible pendant qu'on parcourt les rangées en dessous.
                    Box {
                        HeroPanel(heroShown, compact = showEnable)
                        festive?.let { FestiveGreeting(it, Modifier.align(Alignment.CenterEnd).padding(end = 48.dp)) }
                        if (state.error != null) {
                            StatusNote("Plex ne répond pas. Nouvel essai automatique.", Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 48.dp))
                        }
                    }
                    val startIndex = slots.indexOf(startSlot)
                    InitialRowFocus(
                        firstRowKey = startSlot?.let { "${it.id}|${it.row?.headKey}" },
                        userMoved = userMoved,
                        listState = listState,
                        firstRow = firstRowFocus,
                        topIndex = startIndex.coerceAtLeast(0),
                    )
                    CompositionLocalProvider(LocalLastCard provides lastCard, LocalRailMemory provides railMemory, LocalReturnFocus provides returnFocus) {
                        // Descendre de la barre du haut ramène à la carte du bandeau, pas à la rangée la plus proche.
                        val rows = Modifier.focusRequester(contentFocus)
                            .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down) lastCard.requester?.let { card -> runCatching { card.requestFocus() } } } }
                            .onFocusChanged { rowsFocused = it.hasFocus }
                        LazyColumn(state = listState, modifier = rows, contentPadding = PaddingValues(bottom = 40.dp)) {
                            itemsIndexed(slots, key = { _, slot -> slot.id }) { i, slot ->
                                val enter: (HeroCard) -> Unit = { pendingHero = it.copy(rail = slot.id); focusedRow = i; focusedSlot = slot.id; focusTick++ }
                                val isStart = slot.id == startSlot?.id
                                val pinHead = isStart && !userMoved
                                // Une rangée qui disparaît ou s'ajoute fait glisser les autres au lieu de les faire sauter.
                                // Pas au premier chargement : la rangée prête prend d'emblée la place d'un emplacement vide retiré.
                                val motion = if (app.lowEnd || state.firstLoad) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                                val rowFocus = (if (isStart) Modifier.focusRequester(firstRowFocus) else Modifier)
                                    .then(if (slot.row is LaunchRow.Deck) Modifier.focusRequester(deckFocus) else Modifier)
                                // Le bandeau est à son nom : la rangée ne le répète pas juste en dessous.
                                val heading = slot.row?.headingUnderBanner?.takeIf { heroShown?.card?.rail == slot.id }
                                CompositionLocalProvider(LocalRailHeading provides heading) {
                                    Box(motion.then(rowFocus)) {
                                        when (val row = slot.row) {
                                            null -> WaitingRail()
                                            is LaunchRow.Deck -> LandscapeRow(
                                                "Continuer à regarder", row.items, settings,
                                                onOpen = { openRoute("player/${it.ratingKey}/true") },
                                                onFocus = { enter(row.hero(it, settings)) },
                                                onLongClick = { removing = it },
                                                pinHead = pinHead,
                                                progressOf = { it.progress },
                                            )
                                            is LaunchRow.Top -> LandscapeRow(
                                                "Les plus vus", row.items, settings,
                                                onOpen = { openRoute("details/${it.grandparentRatingKey ?: it.ratingKey}") },
                                                onFocus = { enter(row.hero(it, settings)) },
                                                pinHead = pinHead,
                                            )
                                            is LaunchRow.Library -> LandscapeRow(
                                                row.title,
                                                row.items,
                                                settings,
                                                onOpen = { openRoute("details/${it.grandparentRatingKey ?: it.parentRatingKey ?: it.ratingKey}") },
                                                onFocus = { enter(row.hero(it, settings)) },
                                                pinHead = pinHead,
                                            )
                                            is LaunchRow.Tmdb -> TmdbLandscapeRow(
                                                row.title,
                                                row.items,
                                                onOpen = { if (row.id == RAIL_WATCHLIST) openListed(it) else openRoute("discover/${it.kind.path}/${it.id}") },
                                                onFocus = { enter(row.hero(it, heroLabel)) },
                                                pinHead = pinHead,
                                                badgeOf = badgeOf,
                                            )
                                            is LaunchRow.Upcoming -> UpcomingRow(
                                                row.title,
                                                row.items,
                                                onOpen = { openRoute(it.openRoute) },
                                                onFocus = { enter(it.toHeroCard(row.title)) },
                                                pinHead = pinHead,
                                                // L'autre rangée ne montre que des titres suivis : inutile de le redire.
                                                isFollowed = { slot.id == RAIL_RELEASES && followed(it.kind, it.tmdbId) },
                                            )
                                            is LaunchRow.Live -> LiveTvRow(
                                                row.items,
                                                onOpen = { live ->
                                                    when {
                                                        // Ouverture directe sur la chaîne via le deep-link Oqee.
                                                        oqeePkg != null && live.oqeeChannelId > 0 -> start(
                                                            // CLEAR_TASK relance Oqee sur la chaîne cliquée même si l'app tourne déjà
                                                            // (sinon elle reste sur la chaîne du premier lancement).
                                                            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://oq.ee/channel/${live.oqeeChannelId}/play"))
                                                                .setPackage(oqeePkg)
                                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                                                        )
                                                        // Repli : à défaut d'id, on ouvre simplement l'app de direct.
                                                        oqeePkg != null -> launchPkg(oqeePkg)
                                                    }
                                                },
                                                onFocus = { enter(it.toHeroCard()) },
                                                pinHead = pinHead,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Indice de defilement : une fleche en bas tant que la rangee focalisee n'est pas la derniere.
        // On se fie a focusedSlot (la rangee en focus), pas a la visibilite : sur TV une rangee
        // du bas peut pointer a l'ecran alors qu'on n'y est pas encore (la fleche disparaitrait trop tot).
        val moreBelow = slots.size > 1 && slots.last().id != focusedSlot
        if (firstRowReady && settings.plexReady && moreBelow) {
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = Palette.Text.copy(alpha = 0.55f),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(38.dp),
            )
        }

        // Bouton « son coupé » de l'aperçu : collé au bord droit, juste au-dessus des vignettes. Il ne sert
        // qu'à remettre le son ; une fois le son remis il disparaît (la touche muet le recoupe).
        // Depuis la 1re rangée, Haut l'atteint ; de là, Haut remonte à la barre du haut et Bas redescend.
        if (preview != null && trailerMuted) {
            HeroSoundButton(
                muted = true,
                onToggle = {
                    trailerMuted = false
                    // Le bouton va disparaître : rendre le focus aux rangées plutôt que de le perdre.
                    focusRows()
                },
                focusRequester = muteFocus,
                upTarget = topBarFocus,
                onDown = ::focusRows,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = if (standalone) 300.dp else 246.dp, end = 20.dp)
                    .onFocusChanged { soundFocused = it.hasFocus },
            )
        }

        if (showDrawer) {
            AppDrawerDialog(
                all = allApps,
                pinned = pinnedPkgs.toSet(),
                hidden = settings.hiddenApps,
                onLaunch = { pkg -> start(LauncherApps.launchIntent(context, pkg)); showDrawer = false },
                onMenu = { drawerMenuFor = it },
                onClose = { showDrawer = false },
            )
            drawerMenuFor?.let { app ->
                val pkg = app.packageName
                val close = { drawerMenuFor = null }
                AppActionsDialog(
                    app = app,
                    onOpen = { launchPkg(pkg); close(); showDrawer = false },
                    pinned = pkg in pinnedPkgs,
                    onTogglePin = { savePins(if (pkg in pinnedPkgs) pinnedPkgs - pkg else pinnedPkgs + pkg); close() },
                    hidden = pkg in settings.hiddenApps,
                    onToggleHidden = { toggleHidden(pkg); close() },
                    onStop = stopAction(app)?.let { stop -> { stop(); close() } },
                    onForceStop = { start(LauncherApps.appInfoIntent(pkg)); close() },
                    onUninstall = if (app.removable) ({ start(LauncherApps.uninstallIntent(pkg)); close() }) else null,
                    onClose = close,
                )
            }
        }
        if (showPicker) {
            AppPickerDialog(
                all = allApps.filter { it.packageName !in settings.hiddenApps || it.packageName in pinnedPkgs },
                pinned = pinnedPkgs.toSet(),
                onToggle = { pkg -> savePins(if (pkg in pinnedPkgs) pinnedPkgs - pkg else pinnedPkgs + pkg) },
                onClose = { showPicker = false },
            )
        }
        if (showSettings) {
            QuickSettingsDialog(
                onOrganize = { showSettings = false; showConfig = true },
                themes = settings.themes,
                onThemes = { showSettings = false; showThemes = true },
                onHomingSettings = { showSettings = false; openRoute("${Routes.SETTINGS}") },
                onSystemSettings = settingsIntent?.let { intent -> { showSettings = false; start(intent) } },
                onNotifications = if (standalone) ({ showSettings = false; showNotices = true }) else null,
                onClose = { showSettings = false },
            )
        }
        if (showNotices) {
            NotificationsDialog(
                notices = notices,
                accessGranted = nowPlaying.accessGranted,
                onRequestAccess = if (nowPlaying.canRequestAccess) ({ showNotices = false; nowPlaying.openAccessSettings() }) else null,
                onOpen = { notice ->
                    if (SystemNotices.open(context, notice)) {
                        showNotices = false
                        if (notice.removedOnOpen) HomingNotificationListener.dismiss(listOf(notice.key))
                    } else {
                        Toast.makeText(context, "Cette notification n'ouvre rien", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { gone -> HomingNotificationListener.dismiss(gone.map { it.key }) },
                onClose = { showNotices = false },
            )
        }
        if (showUpdate) UpdateDialog(onClose = { showUpdate = false })
        if (showMenu) {
            HiddenMenu(
                current = Routes.HOME,
                // Une bibliothèque sans aucun ajout est vide : l'app ne l'affiche pas non plus.
                libraries = libraries.filter { state.feed.recents[it.key]?.isEmpty() != true },
                onNavigate = { route ->
                    showMenu = false
                    if (route == Routes.SEARCH) openSearch() else openRoute(route)
                },
                onClose = { showMenu = false },
            )
        }
        removing?.let { item ->
            ConfirmPanel(
                title = "Retirer de « Continuer à regarder » ?",
                message = "« ${item.displayTitle} » ne s'affichera plus dans cette rangée. La progression de lecture est conservée.",
                confirmLabel = "Retirer",
                onConfirm = {
                    removing = null
                    model.removeFromDeck(item)
                    // Dernière carte : la rangée part aussi. Comme à l'ouverture, le focus va à la première rangée
                    // prête, même si les suivantes chargent encore.
                    if (state.feed.onDeck.size > 1) removedKey = item.ratingKey else userMoved = false
                },
                onClose = { removing = null },
            )
        }
        appMenuFor?.let { app ->
            AppActionsDialog(
                app = app,
                onOpen = { start(LauncherApps.launchIntent(context, app.packageName)); appMenuFor = null },
                onMove = { movingPkg = app.packageName; appMenuFor = null },
                onStop = stopAction(app)?.let { stop -> { stop(); appMenuFor = null } },
                onForceStop = { start(LauncherApps.appInfoIntent(app.packageName)); appMenuFor = null },
                onUninstall = if (app.removable) ({ start(LauncherApps.uninstallIntent(app.packageName)); appMenuFor = null }) else null,
                onClose = { appMenuFor = null },
            )
        }
        if (showThemes) ThemesPanel(settings.themes, onClose = { showThemes = false })
        if (showConfig) {
            LauncherOverlay(onDismiss = { showConfig = false }) {
                HomeConfigScreen(
                    settings = settings,
                    libraries = libraries,
                    scaffold = { _, _, content -> content() },
                    forLauncher = true,
                )
            }
        }
        if (showSearch) {
            LauncherOverlay(onDismiss = { showSearch = false }) {
                LauncherSearch(
                    settings = settings,
                    backdropUrl = displayHero?.backdropUrl,
                    onOpen = { ratingKey -> openRoute("details/$ratingKey") },
                    onOpenDiscover = { kind, id -> openRoute("discover/${kind.path}/$id") },
                    onOpenSeason = { openRoute(Routes.SEASON) },
                )
            }
        }
    }
}

/** Appelle [onChange] quand une app est installée ou désinstallée (une mise à jour ne compte pas). */
@Composable
private fun OnPackagesChanged(onChange: suspend () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnChange by rememberUpdatedState(onChange)
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) scope.launch { currentOnChange() }
            }
        }
        val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
}

/** Images pendant lesquelles on surveille le focus après le retrait d'une carte. */
private const val REMOVAL_FRAMES = 20

/** Météo : premier nouvel essai après un échec, et relecture une fois obtenue. */
private const val WEATHER_RETRY_MS = 15_000L
private const val WEATHER_REFRESH_MS = 30 * 60_000L

/** Temps pendant lequel Android peut encore signaler le son d'un aperçu arrêté. */
private const val PREVIEW_SOUND_TAIL_MS = 15_000L

/** Temps sans changer de carte avant de préparer le lecteur des bandes-annonces. */
private const val PLAYER_WARM_UP_MS = 400L

/** Répit laissé à la box au retour d'une longue absence, avant de préparer une bande-annonce. */
private const val CALM_MS = 5_000L

/** Temps laissé au logo-titre du bandeau avant d'afficher le titre en texte. */
private const val HERO_LOGO_WAIT_MS = 250L

/** Applications de TV en direct de la Freebox, essayées dans cet ordre pour ouvrir le direct. */
private val TV_APP_PACKAGES = listOf(
    "net.oqee.androidtv",
    // Version Play Store d'Oqee, installée sur les clés et box Android TV hors Freebox (Mi TV Stick…).
    "net.oqee.androidtv.store",
    "net.oqee.android",
    "net.oqee.androidtv.lite",
    "fr.freebox.tv",
)
