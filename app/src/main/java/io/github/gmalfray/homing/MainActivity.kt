package io.github.gmalfray.homing

import androidx.compose.runtime.mutableIntStateOf
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.remote.TvControlsService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.ui.ActorScreen
import io.github.gmalfray.homing.ui.Clock
import io.github.gmalfray.homing.ui.LocalTrailerPlayer
import io.github.gmalfray.homing.ui.TrailerPlayerScreen
import io.github.gmalfray.homing.ui.DetailsScreen
import io.github.gmalfray.homing.ui.DiscoverDetailsScreen
import io.github.gmalfray.homing.ui.DiscoverScreen
import io.github.gmalfray.homing.ui.DownloadsScreen
import io.github.gmalfray.homing.ui.HomeScreen
import io.github.gmalfray.homing.ui.HomingTheme
import io.github.gmalfray.homing.ui.LibraryScreen
import io.github.gmalfray.homing.ui.LocalApp
import io.github.gmalfray.homing.ui.BackButton
import io.github.gmalfray.homing.ui.TvScaffold
import io.github.gmalfray.homing.ui.Palette
import io.github.gmalfray.homing.ui.PlayerScreen
import io.github.gmalfray.homing.ui.SearchScreen
import io.github.gmalfray.homing.ui.SettingsScreen
import io.github.gmalfray.homing.ui.PlexLinkScreen
import io.github.gmalfray.homing.ui.SetupScreen
import io.github.gmalfray.homing.ui.TrackingScreen
import io.github.gmalfray.homing.ui.UpcomingScreen
import io.github.gmalfray.homing.ui.WithFestiveDay

class MainActivity : ComponentActivity() {
    /**
     * Contenu demandé de l'extérieur (launcher, vignette de l'accueil Android TV). Il devient la destination de
     * départ : un seul Retour ressort d'où l'on vient, sans passer par l'accueil de l'app.
     */
    private var opened by mutableStateOf(Opened(null, false, 0))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reportFullyDrawnWhenReady()
        // Le logo du système est au même endroit que le nôtre : retiré sans fondu, l'animation prend sa suite.
        val splashGone = MutableStateFlow(Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener {
                it.remove()
                splashGone.value = true
            }
        }
        // Le logo du fond de fenêtre ne sert qu'au démarrage : Homing déjà ouvert, il clignoterait à chaque fiche.
        if ((application as HomingApp).firstContentReady.value) window.setBackgroundDrawableResource(R.color.night)
        open(intent)
        setContent {
            HomingTheme {
                CompositionLocalProvider(LocalApp provides (application as HomingApp)) { WithFestiveDay {
                    Box(Modifier.fillMaxSize().background(Palette.Night)) {
                        // Une nouvelle demande repart d'une navigation neuve. Passer par le deep-link de la
                        // navigation relancerait la tâche et fermerait le launcher, qui la partage.
                        key(opened.count) { AppNav(opened.route, opened.fromLauncher, onLeave = ::finish) }
                        io.github.gmalfray.homing.ui.BrandIntro((application as HomingApp).firstContentReady, afterSplash = true, splashGone = splashGone)
                    }
                } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    override fun onResume() {
        super.onResume()
        OnScreen(this).homing = true
    }

    override fun onStart() {
        super.onStart()
        val app = application as HomingApp
        app.appShown = true
        app.refreshPrefs()
        // Android refuse ce service à une app en arrière-plan : ouverte, elle le relance s'il manquait.
        if (!app.isTv) app.scope.launch { if (app.settings.current().watchesTv) TvControlsService.follow(app, true) }
    }

    override fun onStop() {
        val app = application as HomingApp
        app.appShown = false
        // L'icône attendait peut-être ce moment.
        app.scope.launch { IconWorker.onLeave(app) }
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        OnScreen(this).homing = false
    }

    /** Retient la route demandée et consomme l'adresse, pour que la navigation ne la traite pas aussi. */
    private fun open(intent: Intent?) {
        val route = requestedRoute(intent?.data) ?: return
        intent?.data = null
        opened = Opened(route, intent?.getBooleanExtra(EXTRA_FROM_LAUNCHER, false) == true, opened.count + 1)
    }

    private data class Opened(val route: String?, val fromLauncher: Boolean, val count: Int)

    companion object {
        /** Vrai quand la demande vient du launcher de Homing : son « Accueil » est alors le launcher. */
        const val EXTRA_FROM_LAUNCHER = "from_launcher"
    }
}

/** Route correspondant à une adresse `homing://open/…`, ou null si ce n'en est pas une. */
internal fun requestedRoute(data: android.net.Uri?): String? {
    if (data == null || data.scheme != "homing" || data.host != "open") return null
    val path = data.pathSegments.filter { it.isNotBlank() }
    return when (path.firstOrNull()) {
        "details", "library" -> path.getOrNull(1)?.let { "${path[0]}/$it" }
        "player" -> if (path.size >= 3) Routes.player(path[1], path[2] == "true") else null
        Routes.DISCOVER -> if (path.size >= 3) "discover/${path[1]}/${path[2]}" else Routes.DISCOVER
        Routes.HOME, Routes.HOME_CONFIG, HOME_CONFIG_LAUNCHER, Routes.SEARCH, Routes.SEASON, Routes.UPCOMING, Routes.TRACKING, Routes.WATCHLIST,
        Routes.DOWNLOADS, Routes.SETTINGS -> path[0]
        else -> null
    }
}

private const val HOME_CONFIG_LAUNCHER = "home_config_launcher"

/** Les bibliothèques d'un serveur changent rarement : leur liste est relue au plus toutes les 10 minutes. */
private const val LIBRARIES_FRESH_MS = 10 * 60_000L

object Routes {
    /** Assistant de premier lancement, et le même rouvert depuis les Réglages. */
    const val SETUP = "setup"
    const val SETUP_AGAIN = "setup_again"
    const val PLEX_LINK = "plex_link"
    const val HOME = "home"
    const val SEARCH = "search"
    /** Films du moment de l'année, ouverts depuis la recherche. */
    const val SEASON = "season"
    /** Onglet « Bibliothèque » du téléphone : toutes les bibliothèques Plex et « Ma liste ». */
    const val LIBRARIES = "libraries"
    const val DISCOVER = "discover"
    const val UPCOMING = "upcoming"
    const val TRACKING = "tracking"
    const val WATCHLIST = "watchlist"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val HOME_CONFIG = "home_config"
    const val PLEX_SERVER = "plex_server"
    fun library(key: String) = "library/$key"
    fun details(ratingKey: String) = "details/$ratingKey"
    fun player(ratingKey: String, resume: Boolean, shuffle: Boolean = false) = "player/$ratingKey/$resume" + if (shuffle) "?shuffle=true" else ""
    fun discoverDetails(kind: String, id: Int) = "discover/$kind/$id"
    fun actor(name: String) = "actor/${android.net.Uri.encode(name)}"
    fun trailer(key: String) = "trailer/$key"
}

/** Passe d'un onglet à l'autre sans empiler les écrans : Retour ramène toujours à l'accueil. */
private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(Routes.HOME) { inclusive = route == Routes.HOME }
    launchSingleTop = true
}

@Composable
private fun AppNav(startRoute: String?, fromLauncher: Boolean, onLeave: () -> Unit) {
    val app = LocalApp.current
    val settingsOrNull by app.settings.flow.collectAsStateWithLifecycle(initialValue = app.settings.latest)
    // Tant que les réglages se chargent, on montre tout de suite l'animation (sinon écran noir).
    val settings: AppSettings = settingsOrNull ?: run {
        io.github.gmalfray.homing.ui.CenterMessage("", loading = true)
        return
    }
    // La destination de départ est figée au premier chargement des réglages. Ouvert depuis le launcher sur
    // un contenu : ce contenu EST la destination de départ, donc Retour ressort directement vers le launcher.
    val start = remember {
        when {
            !settings.setupDone -> Routes.SETUP
            startRoute != null && settings.plexReady -> startRoute
            settings.plexReady -> Routes.HOME
            else -> Routes.PLEX_LINK
        }
    }
    val nav = rememberNavController()

    /** Quitte l'écran : le précédent, sinon le launcher s'il l'a ouvert, sinon l'accueil. */
    fun leave() {
        if (nav.previousBackStackEntry != null) nav.popBackStack()
        else if (startRoute != null && startRoute != Routes.HOME) onLeave()
        else nav.navigate(Routes.HOME) { popUpTo(0) }
    }

    /** Entrée du menu caché. Écran ouvert par le launcher : son accueil est le launcher, et un seul Retour y ramène. */
    fun openTab(route: String) {
        when {
            runCatching { nav.getBackStackEntry(Routes.HOME) }.isSuccess -> nav.switchTab(route)
            // Le réglage a pu passer Homing en app seule entre-temps : son accueil est alors celui de l'app.
            route == Routes.HOME && fromLauncher && HomeRole(app).offered -> onLeave()
            else -> nav.navigate(route) { popUpTo(0) { inclusive = true } }
        }
    }

    // Null tant que Plex n'a pas répondu. La dernière liste connue est gardée pour tout le processus : le menu
    // et l'accueil ne se reconstruisent pas quand on revient du launcher.
    var knownLibraries by remember { mutableStateOf(app.knownLibraries?.takeIf { it.first == settings.plexServerUrl }?.second) }
    val libraries = knownLibraries.orEmpty()
    // Plex n'a pas donné la liste : elle est redemandée toute seule, et rien n'annonce des bibliothèques disparues.
    var librariesFailed by remember { mutableStateOf(false) }
    var librariesTry by remember { mutableIntStateOf(0) }
    io.github.gmalfray.homing.ui.AutoRetry(librariesFailed) { librariesTry++ }
    LaunchedEffect(settings.plexServerUrl, settings.plexServerToken, librariesTry) {
        if (!settings.plexReady) {
            knownLibraries = null
            return@LaunchedEffect
        }
        if (app.knownLibraries?.first != settings.plexServerUrl && !librariesFailed) knownLibraries = null
        // Liste lue il y a peu, sur ce serveur : 1 + une demande par bibliothèque évitées à chaque ouverture.
        val fresh = librariesTry == 0 && app.knownLibraries?.first == settings.plexServerUrl &&
            System.currentTimeMillis() - app.knownLibrariesAt < LIBRARIES_FRESH_MS
        if (fresh) return@LaunchedEffect
        val all = runCatching { app.plex.libraries() }.getOrElse {
            // Serveur injoignable : on garde la liste connue, sinon l'accueil affichera l'erreur.
            if (knownLibraries == null) knownLibraries = emptyList()
            librariesFailed = true
            return@LaunchedEffect
        }
        librariesFailed = false
        // On n'affiche pas une bibliothèque vide dans le menu. En cas d'échec réseau, on la garde (total inconnu).
        val shown = coroutineScope {
            all.map { lib ->
                async {
                    val count = runCatching { app.plex.libraryPage(lib, 0, 1).second }.getOrNull()
                    lib to (count == null || count > 0)
                }
            }.awaitAll().filter { it.second }.map { it.first }
        }
        knownLibraries = shown
        app.knownLibraries = settings.plexServerUrl to shown
        app.knownLibrariesAt = System.currentTimeMillis()
    }

    // Téléphone et tablette : interface tactile, quelle que soit l'orientation. Seule une vraie télé a le menu caché.
    val isPhone = !app.isTv
    val openCast: (String) -> Unit = { nav.navigate(Routes.player(it, resume = true)) }
    val scaffold: io.github.gmalfray.homing.ui.NavScaffoldFn = { current, autoFocus, body ->
        if (isPhone) {
            io.github.gmalfray.homing.ui.PhoneScaffold(
                current = current,
                onNavigate = { nav.switchTab(it) },
                onOpenCast = openCast,
                content = body,
            )
        } else {
            TvScaffold(current = current, libraries = libraries, onNavigate = ::openTab, autoFocusContent = autoFocus, content = body)
        }
    }
    // Téléphone : dernier volet ouvert dans « Bibliothèque », retrouvé en revenant sur l'onglet.
    var openLibrary by rememberSaveable { mutableStateOf<String?>(null) }
    val openItem: (String) -> Unit = { nav.navigate(Routes.details(it)) }
    val context = androidx.compose.ui.platform.LocalContext.current

    // La touche Recherche/voix de la télécommande ouvre Homing (quand Android TV ne l'a pas déjà captée).
    val keyHandler = Modifier.onPreviewKeyEvent { event ->
        val isSearchKey = event.key == Key.Search ||
            event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_VOICE_ASSIST ||
            event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_SEARCH
        if (event.type == KeyEventType.KeyUp && isSearchKey && settings.plexReady &&
            nav.currentBackStackEntry?.destination?.route !in setOf(Routes.SEARCH, Routes.SETUP, Routes.SETUP_AGAIN)
        ) {
            nav.switchTab(Routes.SEARCH)
            true
        } else {
            false
        }
    }

    val currentRoute = nav.currentBackStackEntryAsState().value?.destination?.route
    val showClock = !isPhone && currentRoute != null &&
        !currentRoute.startsWith("player/") && !currentRoute.startsWith("trailer/") &&
        currentRoute !in setOf(Routes.SETUP, Routes.SETUP_AGAIN, Routes.PLEX_LINK) && currentRoute != Routes.HOME && currentRoute != Routes.SEARCH // Ces deux-là ont la leur.
    // Fleche de retour sur les ecrans empiles sans rail (fiche Plex, fiche TMDb, acteur). Les onglets de
    // premier niveau gardent le menu caché ou la barre comme navigation ; le lecteur et la bande-annonce ont leur
    // propre retour.
    val showBack = currentRoute in setOf("details/{id}", "discover/{kind}/{id}", "actor/{name}")
    // Cible vers laquelle la fleche de retour renvoie quand on appuie sur Bas/Droite : la fiche a l'ecran
    // y inscrit le focus de son contenu, pour qu'on ne reste jamais coince sur la fleche.
    val detailFocusTarget = remember { mutableStateOf<FocusRequester?>(null) }
    val backArrow = remember { io.github.gmalfray.homing.ui.BackArrowLink() }
    val clockCovers = remember { mutableStateListOf<Any>() }
    CompositionLocalProvider(
        LocalTrailerPlayer provides { key -> nav.navigate(Routes.trailer(key)) },
        io.github.gmalfray.homing.ui.LocalIsPhone provides isPhone,
        io.github.gmalfray.homing.ui.LocalScreenPadding provides if (isPhone) 16.dp else 48.dp,
        io.github.gmalfray.homing.ui.LocalDetailFocusTarget provides detailFocusTarget,
        io.github.gmalfray.homing.ui.LocalBackArrowLink provides backArrow,
        io.github.gmalfray.homing.ui.LocalClockCovers provides clockCovers,
    ) {
    Box(keyHandler) {
    Column {
    NavHost(nav, startDestination = start, modifier = Modifier.weight(1f)) {
        composable(Routes.SETUP) {
            SetupScreen(
                settings,
                onDone = {
                    // Ouvert par le launcher, il y retourne : c'est lui l'accueil.
                    if (fromLauncher && HomeRole(app).offered) onLeave() else nav.navigate(Routes.HOME) { popUpTo(0) }
                },
                onLeave = onLeave,
                canPostpone = fromLauncher,
            )
        }
        composable(Routes.SETUP_AGAIN) {
            SetupScreen(settings, onDone = { nav.popBackStack() }, onLeave = { nav.popBackStack() }, again = true)
        }
        composable(Routes.PLEX_LINK) {
            PlexLinkScreen(settings, onDone = { nav.navigate(Routes.HOME) { popUpTo(0) } })
        }
        composable(Routes.HOME) {
            // Sur télé, l'accueil de l'app est celui du launcher.
            if (isPhone) {
                HomeScreen(
                    settings, libraries, knownLibraries != null, scaffold, openItem,
                    onConfigure = { nav.navigate(Routes.HOME_CONFIG) },
                    onOpenDiscover = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) },
                )
            } else {
                io.github.gmalfray.homing.ui.LauncherScreen(navigate = { nav.navigate(it) { launchSingleTop = true } })
            }
        }
        composable(Routes.HOME_CONFIG) {
            io.github.gmalfray.homing.ui.HomeConfigScreen(settings, libraries, scaffold, forLauncher = !isPhone)
        }
        composable(HOME_CONFIG_LAUNCHER) {
            io.github.gmalfray.homing.ui.HomeConfigScreen(settings, libraries, scaffold, forLauncher = true)
        }
        composable(Routes.LIBRARIES) {
            io.github.gmalfray.homing.ui.LibrariesScreen(
                settings = settings,
                libraries = knownLibraries,
                failed = librariesFailed,
                selectedKey = openLibrary,
                scaffold = scaffold,
                onSelect = { openLibrary = it },
                onRetry = { librariesTry++ },
                onOpen = openItem,
                onOpenRoute = { nav.navigate(it) },
            )
        }
        composable("library/{key}") { entry ->
            val key = entry.arguments?.getString("key").orEmpty()
            val library = libraries.firstOrNull { it.key == key }
            when {
                library != null -> LibraryScreen(settings, library, scaffold, openItem)
                // Ouverte depuis le launcher : la liste des bibliothèques arrive juste après.
                knownLibraries == null -> io.github.gmalfray.homing.ui.LibrarySkeleton()
                librariesFailed -> io.github.gmalfray.homing.ui.FailureMessage("Plex ne répond pas pour le moment.", autoRetry = false) { librariesTry++ }
                else -> io.github.gmalfray.homing.ui.CenterMessage("Cette bibliothèque n'est plus disponible.")
            }
        }
        composable("details/{id}") { entry ->
            DetailsScreen(
                settings = settings,
                ratingKey = entry.arguments?.getString("id").orEmpty(),
                onPlay = { id, resume -> nav.navigate(Routes.player(id, resume)) },
                onShuffle = { nav.navigate(Routes.player(it, resume = false, shuffle = true)) },
                onOpen = openItem,
                onOpenActor = { nav.navigate(Routes.actor(it)) },
                onOpenDiscover = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) },
            )
        }
        composable("player/{id}/{resume}?shuffle={shuffle}") { entry ->
            PlayerScreen(
                settings = settings,
                ratingKey = entry.arguments?.getString("id").orEmpty(),
                resume = entry.arguments?.getString("resume") == "true",
                shuffle = entry.arguments?.getString("shuffle") == "true",
                onExit = {
                    // La progression vient de changer : rafraîchir « Continuer à regarder ».
                    io.github.gmalfray.homing.data.channels.HomeChannelsWorker.now(context)
                    leave()
                },
            )
        }
        composable(Routes.SEARCH) {
            // Sur télé, la recherche est celle du launcher.
            if (!isPhone) scaffold(Routes.SEARCH, false) {
                io.github.gmalfray.homing.ui.LauncherSearch(
                    settings = settings,
                    backdropUrl = null,
                    onOpen = openItem,
                    onOpenDiscover = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) },
                    onOpenSeason = { nav.navigate(Routes.SEASON) },
                )
            } else SearchScreen(
                settings = settings,
                scaffold = scaffold,
                onOpen = openItem,
                onOpenDiscover = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) },
                onOpenSeason = { nav.navigate(Routes.SEASON) },
            )
        }
        composable(Routes.DISCOVER) {
            DiscoverScreen(settings, scaffold, onOpen = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) })
        }
        composable(Routes.SEASON) {
            io.github.gmalfray.homing.ui.SeasonScreen(settings, scaffold, onOpen = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) })
        }
        composable(Routes.UPCOMING) {
            UpcomingScreen(settings, scaffold, onOpen = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) })
        }
        composable("discover/{kind}/{id}") { entry ->
            val kind = MediaKind.entries.firstOrNull { it.path == entry.arguments?.getString("kind") } ?: MediaKind.MOVIE
            val id = entry.arguments?.getString("id")?.toIntOrNull() ?: 0
            DiscoverDetailsScreen(
                settings,
                kind,
                id,
                onOpenLibrary = openItem,
                onOpenActor = { nav.navigate(Routes.actor(it)) },
                onOpen = { k, i -> nav.navigate(Routes.discoverDetails(k.path, i)) },
            )
        }
        composable("actor/{name}") { entry ->
            ActorScreen(
                settings = settings,
                name = entry.arguments?.getString("name").orEmpty(),
                onOpenTitle = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) },
            )
        }
        composable(Routes.TRACKING) {
            TrackingScreen(settings, scaffold, onOpenLibrary = openItem, onOpenDiscover = { kind, id -> nav.navigate(Routes.discoverDetails(kind.path, id)) })
        }
        composable(Routes.WATCHLIST) {
            io.github.gmalfray.homing.ui.WatchlistScreen(
                settings = settings,
                scaffold = scaffold,
                onOpen = { nav.navigate(it) },
            )
        }
        composable(Routes.DOWNLOADS) {
            DownloadsScreen(settings, libraries, scaffold)
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(settings, scaffold, onRelinkPlex = { nav.navigate(Routes.PLEX_LINK) }, onPlexServer = { nav.navigate(Routes.PLEX_SERVER) },
                onSetup = { nav.navigate(Routes.SETUP_AGAIN) })
        }
        composable(Routes.PLEX_SERVER) {
            io.github.gmalfray.homing.ui.PlexServerScreen(settings, scaffold)
        }
        composable("trailer/{key}") { entry ->
            TrailerPlayerScreen(
                videoKey = entry.arguments?.getString("key").orEmpty(),
                onBack = { nav.popBackStack() },
            )
        }
    }
    // Les écrans du menu ont déjà leurs commandes de diffusion : ici, celles des fiches.
    if (isPhone && showBack) io.github.gmalfray.homing.ui.CastBar(Modifier.navigationBarsPadding(), onOpen = openCast)
    }
    // Une page défilée passe sous l'horloge : elle s'efface, et revient en haut de page.
    if (showClock && clockCovers.isEmpty()) {
        Clock(Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 40.dp))
    }
    if (showBack) {
        val arrowFocus = remember { FocusRequester() }
        DisposableEffect(Unit) {
            backArrow.arrow = arrowFocus
            onDispose { backArrow.arrow = null; backArrow.focused = false }
        }
        if (isPhone) io.github.gmalfray.homing.ui.PhoneBackBar(shown = clockCovers.isNotEmpty())
        BackButton(
            onClick = { leave() },
            modifier = Modifier
                .align(Alignment.TopStart)
                // Sur telephone, l'image passe sous la barre d'etat : la fleche, elle, reste dessous.
                .then(if (isPhone) Modifier.statusBarsPadding() else Modifier)
                .padding(top = if (isPhone) 12.dp else 20.dp, start = if (isPhone) 12.dp else 24.dp)
                // Télé, fiche défilée : la flèche couvrirait le début des lignes. Elle s'efface, mais reste
                // atteignable et réapparaît quand elle prend le focus. Au doigt, elle reste toujours visible,
                // sur un fond qui masque la page.
                .graphicsLayer { alpha = if (isPhone || backArrow.focused || clockCovers.isEmpty()) 1f else 0f }
                .onFocusChanged { backArrow.focused = it.hasFocus }
                .focusRequester(arrowFocus)
                // Sortie explicite : depuis la fleche, Bas ou Droite re-entrent dans le contenu de la fiche
                // (sinon le D-pad ne tombe que sur l'affiche et on reste coince sur la fleche). Sur une serie,
                // Droite va aux onglets de saison, sur la meme ligne qu'elle.
                // Pendant le chargement, elle ne prend pas le focus (la touche Retour marche toujours).
                .focusProperties {
                    canFocus = isPhone || detailFocusTarget.value != null
                    detailFocusTarget.value?.let { down = it; right = backArrow.right ?: it }
                },
        )
    }
    }
    }
}
