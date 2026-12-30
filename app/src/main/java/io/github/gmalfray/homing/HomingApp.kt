package io.github.gmalfray.homing

import android.app.Application
import android.net.wifi.WifiManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.SettingsStore
import io.github.gmalfray.homing.data.androidKeystore
import io.github.gmalfray.homing.data.searchHistoryData
import io.github.gmalfray.homing.data.seriesTracksData
import io.github.gmalfray.homing.data.settingsData
import io.github.gmalfray.homing.data.trackingData
import io.github.gmalfray.homing.data.versionsData
import io.github.gmalfray.homing.data.watchlistData
import io.github.gmalfray.homing.data.SharedPrefsSync
import io.github.gmalfray.homing.data.prefsChanged
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.Translator
import io.github.gmalfray.homing.data.deluge.DelugeClient
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.RecentFeed
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.plex.PlexAuth
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.playback.IntroDb
import io.github.gmalfray.homing.data.playback.PlaybackReserve
import io.github.gmalfray.homing.data.playback.SeriesTracksStore
import io.github.gmalfray.homing.data.search.SearchHistoryStore
import io.github.gmalfray.homing.data.search.TitleSearch
import io.github.gmalfray.homing.data.tmdb.BrandCache
import io.github.gmalfray.homing.data.tmdb.BrandLink
import io.github.gmalfray.homing.data.tmdb.FrenchTrailer
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.YoutubeTrailers
import io.github.gmalfray.homing.data.tmdb.TitleLogo
import io.github.gmalfray.homing.data.tmdb.TmdbNetwork
import io.github.gmalfray.homing.data.tracking.SeriesTrackWorker
import io.github.gmalfray.homing.data.tracking.ShowTracker
import io.github.gmalfray.homing.data.tracking.TrackingApi
import io.github.gmalfray.homing.data.tracking.TrackingRepository
import io.github.gmalfray.homing.data.tracking.OtherVersions
import io.github.gmalfray.homing.data.tracking.TrackingStore
import io.github.gmalfray.homing.data.plex.PlexWatchlistClient
import io.github.gmalfray.homing.data.watchlist.WatchlistEntry
import io.github.gmalfray.homing.data.watchlist.WatchlistStore
import io.github.gmalfray.homing.data.tmdb.TmdbClient.Companion.logo
import io.github.gmalfray.homing.ui.FestiveDay
import io.github.gmalfray.homing.ui.festiveDay
import io.github.gmalfray.homing.data.remote.RemoteTarget
import io.github.gmalfray.homing.data.remote.TvControlsService
import io.github.gmalfray.homing.data.remote.TvRemote
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import io.github.gmalfray.homing.data.deluge.KnownDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import io.github.gmalfray.homing.data.playback.RemoteFile
import io.github.gmalfray.homing.data.playback.ScenePictures
import io.github.gmalfray.homing.data.playback.speechEnd
import io.github.gmalfray.homing.data.playback.subtitleTimes

class HomingApp : Application(), ImageLoaderFactory {
    /** Portée qui survit aux écrans, pour les envois qui doivent aboutir après leur fermeture. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Passe à true quand le premier écran a de quoi s'afficher : l'ident de démarrage s'efface alors. */
    val firstContentReady = kotlinx.coroutines.flow.MutableStateFlow(false)

    private companion object {
        /** Journalise chaque requête réseau (hôte, durée, cache) sous le tag HomingNet. Diagnostic. */
        const val NET_LOG = false

        /** Relevé de Deluge pendant qu'un téléchargement avance, et le reste du temps. */
        const val DOWNLOADS_BUSY_MS = 3_000L
        const val DOWNLOADS_IDLE_MS = 20_000L

        /** Cache disque des images : de quoi garder affiches et fonds de toute une bibliothèque. */
        const val IMAGE_DISK_CACHE_BYTES = 150L * 1024 * 1024

        private const val WATCHLIST_RAIL_SIZE = 20
        private const val WATCHLIST_MAX_AGE_MS = 60_000L
        private const val LIBRARY_LOOKUP_MS = 3_000L
    }

    val settings by lazy { SettingsStore(settingsData, androidKeystore()) }

    /** Adresse du serveur Plex et ses bibliothèques, telles que lues la dernière fois par l'app. */
    var knownLibraries: Pair<String, List<io.github.gmalfray.homing.data.plex.PlexDirectory>>? = null
    /** Heure de la dernière liste lue : chaque ouverture depuis le launcher reconstruit l'app, sans la redemander. */
    @Volatile var knownLibrariesAt = 0L

    /**
     * Appareil d'entrée de gamme (Android le déclare « low RAM », comme le Mi TV Stick : 1 Go, GPU Mali-450).
     * L'interface y allège ce qui coûte le plus au GPU : pas de bande-annonce en fond, fonds d'écran sans
     * fondu enchaîné et décodés en demi-définition.
     */
    val lowEnd: Boolean by lazy {
        getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
    }

    /** Fête du jour, null un jour ordinaire ou si les Réglages ont coupé les décors. */
    suspend fun festiveToday(): FestiveDay? = if (settings.current().festiveDecor) festiveDay(LocalDate.now()) else null

    /** Vrai tant que l'app est affichée, fenêtre réduite comprise : son icône ne change pas à ce moment (voir IconWorker). */
    var appShown = false

    /** Vrai quand les réglages viennent d'être rouverts par [AppOnlyActivity] : ils montrent « Écran d'accueil ». */
    var showHomeRole = false

    /** Vrai une fois l'assistant ouvert par le launcher : quitté en route, il ne se rouvre pas à chaque retour. */
    var setupOffered = false

    /** Appareil piloté à la télécommande (box, clé, téléviseur), et non téléphone ou tablette. */
    val isTv: Boolean by lazy { isTvDevice(this) }

    /** Vidéo ouverte sur ce téléphone : les boutons du casque sont pour elle, pas pour la télé. */
    var phonePlayer: androidx.media3.common.Player? = null

    /** Plantages enregistrés sur l'appareil, consultables dans les Réglages. */
    val crashLog by lazy { io.github.gmalfray.homing.data.CrashLog.create(filesDir, BuildConfig.VERSION_NAME, android.os.Build.MODEL) }

    /** Erreurs rattrapées (réseau, Plex, Deluge...), qui sinon disparaîtraient sans trace. Mêmes Réglages. */
    val errorLog by lazy { io.github.gmalfray.homing.data.CrashLog.createErrors(filesDir, BuildConfig.VERSION_NAME) }

    /** Mémoire et trace des bandes-annonces de l'accueil. */
    val previewGuard by lazy { io.github.gmalfray.homing.data.PreviewGuard.create(this) }

    /** Note dans la même trace les moments où l'accueil reste figé. */
    val stallWatch by lazy { io.github.gmalfray.homing.data.StallWatch.ofMainThread { previewGuard.note(it) } }
    private val http by lazy {
        // Cache disque : les réponses cacheables (images, fiches TMDb) sont resservies sans réseau.
        // Dispatcher un peu plus large par hôte : la grille des Nouveautés charge ses fiches par rafales.
        val dispatcher = okhttp3.Dispatcher().apply { maxRequestsPerHost = 10 }
        val builder = OkHttpClient.Builder()
            .cache(okhttp3.Cache(java.io.File(cacheDir, "http"), 64L * 1024 * 1024))
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // HTTP en clair limité au réseau local (jetons et mots de passe jamais en clair sur Internet).
            .addInterceptor(io.github.gmalfray.homing.data.CleartextGuard())
        // Cache renforcé pour les métadonnées TMDb : on impose 6 h de fraîcheur côté client, quel que soit
        // l'en-tête du serveur. Revenir sur une fiche est instantané et on économise des appels sur la clé
        // partagée. Plex et Deluge ne sont pas touchés (état « vu » et téléchargements restent frais).
        builder.addNetworkInterceptor { chain ->
            val resp = chain.proceed(chain.request())
            if (chain.request().url.host == "api.themoviedb.org" && resp.isSuccessful) {
                resp.newBuilder()
                    .header("Cache-Control", "public, max-age=21600")
                    .removeHeader("Pragma")
                    .build()
            } else {
                resp
            }
        }
        if (NET_LOG) builder.addInterceptor { chain ->
            val req = chain.request()
            val t0 = System.nanoTime()
            val resp = chain.proceed(req)
            val ms = (System.nanoTime() - t0) / 1_000_000
            android.util.Log.i("HomingNet", "${req.url.host} ${ms}ms ${req.url.encodedPath}?${req.url.encodedQuery.orEmpty().replace(Regex("(api_key|apikey|X-Plex-Token|token)=[^&]*"), "")} cache=${resp.cacheResponse != null} net=${resp.networkResponse != null} code=${resp.code}")
            resp
        }
        builder.build()
    }
    /**
     * Chargeur d'images unique de l'app (affiches, fonds, logos), réglé pour les petites box :
     * - il reprend le client réseau de l'app, donc le filtre HTTP en clair (une URL d'image Plex porte le
     *   jeton du serveur) et le pool de connexions déjà ouvertes vers Plex et TMDb ;
     * - il a sa propre file de requêtes, pour qu'une rafale d'affiches ne retarde pas les appels Plex ;
     * - sans le cache HTTP d'OkHttp, pour ne pas stocker deux fois chaque image : Coil garde la sienne ;
     * - cache disque à taille fixe et indépendant des en-têtes : les URL d'images changent quand l'image
     *   change (chemin daté chez Plex, chemin unique chez TMDb), une image déjà vue n'est jamais rechargée ;
     * - cache mémoire à 20 % de la mémoire de l'app, un peu sous la valeur par défaut (25 %).
     * Le décodage se fait à la taille de l'emplacement à l'écran (contraintes Compose), pas à celle du fichier.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            http.newBuilder()
                .cache(null)
                .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 6 })
                .build()
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.20).build() }
        .diskCache {
            DiskCache.Builder()
                // Même dossier que le réglage par défaut de Coil : le cache déjà rempli est repris.
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                .build()
        }
        .respectCacheHeaders(false)
        .build()

    val plexAuth by lazy { PlexAuth(http) }
    val plex by lazy { PlexClient(http) { settings.current() } }
    val indexer by lazy { TorznabClient(http) }
    val deluge by lazy { DelugeClient(http) { settings.current() } }
    val tmdb by lazy { TmdbClient(http, youtube = YoutubeTrailers(http)) { settings.current() } }
    val recentFeed by lazy { RecentFeed(indexer, tmdb, java.io.File(filesDir, "recent_feed.json")) { settings.current() } }
    val availability by lazy { io.github.gmalfray.homing.data.indexer.Availability(indexer, java.io.File(filesDir, "availability.json")) }
    val translator by lazy { Translator(http) }

    /** Fin probable des dialogues d'une vidéo à [url], d'après l'index de ses sous-titres. */
    suspend fun speechEnd(url: String, durationMs: Long): Long? = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        val file = RemoteFile(http, url)
        speechEnd(subtitleTimes(file::bytes), durationMs)
    }

    val introDb by lazy { IntroDb(http) }

    /** Miniatures d'une vidéo à [url], ou null si l'appareil ne peut pas les faire sans peiner. */
    fun scenePictures(url: String): ScenePictures? = if (lowEnd) null else ScenePictures(http, url)
    val weather by lazy { io.github.gmalfray.homing.data.weather.WeatherClient(http) }
    val freeboxTv by lazy { io.github.gmalfray.homing.data.freebox.FreeboxTvClient(http) }
    val tracking by lazy { TrackingStore(trackingData) }
    val watchlist by lazy { WatchlistStore(watchlistData, PlexWatchlistClient(http) { settings.current() }) }
    val apkInstaller by lazy { io.github.gmalfray.homing.data.update.SessionInstaller(this) }
    val updater by lazy {
        io.github.gmalfray.homing.data.update.Updater(http, java.io.File(cacheDir, "update"), BuildConfig.VERSION_NAME, apkInstaller)
    }
    val titleSearch by lazy { TitleSearch(plex, tmdb) }
    val searchHistory by lazy { SearchHistoryStore(searchHistoryData) }
    val seriesTracks by lazy { SeriesTracksStore(seriesTracksData) }
    val versions by lazy { io.github.gmalfray.homing.data.playback.VersionStore(versionsData) }

    /** Diffusion vers une télé, par Google Cast ou DLNA. Null sur une télé, qui reçoit mais n'envoie pas. */
    val cast by lazy { if (isTv) null else io.github.gmalfray.homing.data.cast.CastCenter(this, http) }

    /** Laisse les téléphones reliés voir et commander la lecture [target], jusqu'à l'annulation. */
    suspend fun serveRemotes(target: RemoteTarget) {
        val links = settings.current().remoteLinks
        if (links.isEmpty()) return
        runCatching { hearing { TvRemote().serve(links, target) } }.onFailure { if (it is CancellationException) throw it }.reported("Commandes du téléphone")
    }

    /** Sans ce verrou, le Wi-Fi de la télé jette les messages envoyés à tout le réseau. */
    suspend fun <T> hearing(block: suspend () -> T): T {
        val lock = getSystemService(WifiManager::class.java)?.createMulticastLock("homing:remote")
        runCatching { lock?.acquire() }.reported("Commandes du téléphone · Wi-Fi")
        try {
            return block()
        } finally {
            if (lock?.isHeld == true) lock.release()
        }
    }

    val trackingApi by lazy { TrackingApi(http) { session -> settings.update { it.copy(trackingSession = session) } } }
    val sharedLists by lazy { io.github.gmalfray.homing.data.tracking.SharedLists(settings, trackingApi) { plex.serverId() } }
    val trackingRepo by lazy { TrackingRepository(settings, tracking, trackingApi, sharedLists) }
    val sharedPrefs by lazy { SharedPrefsSync(settings, trackingApi) }
    val otherVersions by lazy { OtherVersions(indexer, deluge, File(filesDir, "sent_downloads.json")) }
    val tracker by lazy { ShowTracker(settings, indexer, deluge, tracking, trackingApi, trackingRepo, sharedLists, tmdb, otherVersions,
            owned = { item, s -> s.plexReady && titleSearch.ownedAmong(listOf(item), s)?.isNotEmpty() == true }) }

    /**
     * Titres de la watchlist pour la rangée « Ma liste » de l'accueil, avec leur fiche TMDb (image large, logo,
     * bande-annonce). Null si la watchlist est inconnue ou si TMDb ne répond pas.
     */
    suspend fun watchlistRail(list: List<WatchlistEntry>?): List<TmdbItem>? = coroutineScope {
        val wanted = list?.filter { (it.tmdbId ?: 0) > 0 }?.take(WATCHLIST_RAIL_SIZE) ?: return@coroutineScope null
        val items = wanted.map { entry -> async { runCatching { tmdb.detail(entry.kind, entry.tmdbId!!) }.reported("Ma liste · TMDb").getOrNull() } }
            .awaitAll().filterNotNull()
        items.takeIf { it.isNotEmpty() || wanted.isEmpty() }
    }

    /** Relit la watchlist si elle date, ou dans tous les cas si [fresh], puis rend sa rangée ; Plex en panne, celle de la dernière copie connue. */
    suspend fun loadWatchlistRail(fresh: Boolean = false): List<TmdbItem>? {
        watchlist.refresh(if (fresh) 0L else WATCHLIST_MAX_AGE_MS)
        return watchlistRail(watchlist.flow.first())
    }

    /**
     * Fiche à ouvrir pour un titre de la watchlist : celle de la bibliothèque s'il y est, sinon celle des
     * Nouveautés. Null si aucune n'existe. Un serveur trop lent ne retient pas l'ouverture.
     */
    suspend fun watchlistRoute(entry: WatchlistEntry): String? {
        val lookup = scope.async {
            runCatching {
                plex.byCatalogId(entry.type, entry.id)
                    // Bibliothèque restée sur un ancien agent Plex : pas d'identifiant de catalogue.
                    ?: plex.search(entry.title).firstOrNull { it.type == entry.type && it.tmdbId != null && it.tmdbId == entry.tmdbId }
            }.reported("Ma liste · bibliothèque").getOrNull()
        }
        val local = withTimeoutOrNull(LIBRARY_LOOKUP_MS) { lookup.await() }
        return when {
            local != null -> "details/${local.ratingKey}"
            (entry.tmdbId ?: 0) > 0 -> "discover/${entry.kind.path}/${entry.tmdbId}"
            else -> null
        }
    }

    /** Marques des médias : résolues une fois, relues sans réseau ni décodage de fiche. */
    private val brands by lazy { BrandCache(filesDir, scope) }

    /** Marque principale (nom + logo) d'un média TMDb, voir [TmdbItem.brand] ; null si aucune. */
    suspend fun brand(kind: MediaKind, tmdbId: Int?): TmdbNetwork? {
        if (tmdbId == null || tmdbId <= 0 || !settings.current().tmdbReady) return null
        return brands.resolve("${kind.path}:$tmdbId") { fresh -> tmdb.detail(kind, tmdbId, fresh).brand() }
    }

    /** URL du logo de la marque qui a créé un média TMDb ou l'a en exclusivité ; null si une série est partagée avec une autre chaîne. */
    suspend fun brandLogoUrl(kind: MediaKind, tmdbId: Int?): String? =
        logo(brand(kind, tmdbId)?.takeIf { it.link != BrandLink.SHARED }?.logoPath)

    /** Logo-titre résolu par média pour les vignettes des rails, caché par ratingKey (chaîne vide = résolu,
     *  aucun logo — ConcurrentHashMap n'accepte pas null). */
    private val railLogoCache = ConcurrentHashMap<String, String>()

    /**
     * Logo de titre d'un média pour les vignettes des rails, comme sur la fiche détail : voir [resolveTitleLogo].
     * Résolu une seule fois par média (cache mémoire) pour ne pas marteler le réseau au défilement.
     */
    suspend fun railTitleLogo(item: PlexItem): String? {
        railLogoCache[item.ratingKey]?.let { return it.ifEmpty { null } }
        val resolved = resolveTitleLogo(item)
        // Carte sortie de l'écran pendant la requête : ne pas retenir « pas de logo » pour le reste de la session.
        currentCoroutineContext().ensureActive()
        // Logo non vérifié (TMDb en panne) : il peut être québécois, on redemandera au passage suivant.
        if (resolved.checked) railLogoCache[item.ratingKey] = resolved.url.orEmpty()
        return resolved.url
    }

    /** Logo déjà connu d'une vignette Plex, sans attente. */
    fun knownRailLogo(item: PlexItem): String? = railLogoCache[item.ratingKey]?.ifEmpty { null }

    /** Logo déjà connu d'une vignette TMDb, sans attente. */
    fun knownRailLogo(item: TmdbItem): String? = railLogoCache[tmdbLogoKey(item)]

    /**
     * Logo-titre d'une vignette TMDb (Nouveautés, Tendances, Au cinéma). Seuls les logos trouvés sont retenus
     * ici : une panne passagère se rattrape au passage suivant, et le cache HTTP évite de redemander le reste.
     */
    suspend fun railTitleLogo(item: TmdbItem): String? =
        knownRailLogo(item) ?: tmdb.titleLogo(item.kind, item.id)?.also { railLogoCache[tmdbLogoKey(item)] = it }

    private fun tmdbLogoKey(item: TmdbItem) = "tmdb:${item.kind.path}:${item.id}"

    /**
     * Logo de titre d'un média Plex, sans passer par le cache des vignettes : celui de Plex (le sien, sinon celui
     * de sa série), à défaut celui de TMDb. Plex ne dit pas de quel pays vient son logo et sert parfois celui du
     * Québec : TMDb tranche, voir [TmdbClient.frenchLogo].
     */
    suspend fun resolveTitleLogo(item: PlexItem): TitleLogo {
        val s = settings.current()
        val owner = runCatching { wholeTitle(item) }.reported("Plex · fiche du titre").getOrNull()
        val plexLogo = PlexClient.rawImageUrl(s, item.clearLogoPath) ?: PlexClient.rawImageUrl(s, owner?.clearLogoPath)
        val tmdbId = owner?.takeIf { it.type == "movie" || it.type == "show" }?.tmdbId
        if (!s.tmdbReady || tmdbId == null) return TitleLogo(plexLogo)
        val kind = if (owner.type == "movie") MediaKind.MOVIE else MediaKind.TV
        return if (plexLogo == null) TitleLogo(tmdb.titleLogo(kind, tmdbId)) else tmdb.frenchLogo(kind, tmdbId, plexLogo)
    }

    /**
     * Bande-annonce en français d'un média Plex, comme le bouton de sa fiche. Pour une saison ou un épisode, c'est
     * celle de la série.
     */
    suspend fun trailer(item: PlexItem): FrenchTrailer? {
        val title = wholeTitle(item) ?: return null
        val kind = when (title.type) {
            "movie" -> MediaKind.MOVIE
            "show" -> MediaKind.TV
            else -> return null
        }
        return tmdb.trailer(kind, title.displayTitle, title.year, title.tmdbId)
    }

    /**
     * Le film ou la série de [item], avec son identifiant TMDb : il manque sur un épisode, une saison et certaines
     * listes, mais la fiche Plex du titre le porte.
     */
    private suspend fun wholeTitle(item: PlexItem): PlexItem? {
        val whole = item.type == "movie" || item.type == "show"
        val key = if (whole) item.ratingKey else item.grandparentRatingKey ?: item.parentRatingKey
        return if (whole && item.tmdbId != null || key == null) item else plex.metadata(key)
    }

    /**
     * Torrents de Deluge tels que lus la dernière fois. Gardés sur disque : si Deluge est en panne au démarrage de
     * l'app, on sait encore ce qui est en téléchargement.
     */
    private val knownDownloads by lazy { KnownDownloads(File(filesDir, "downloads.json")) }

    /**
     * État des torrents de Deluge, rafraîchi tant qu'un écran l'observe (fiche, vignettes). Partagé
     * pour n'interroger Deluge qu'une fois, quel que soit le nombre d'observateurs. Deluge en panne, rend la
     * dernière liste lue : vide, un épisode déjà en téléchargement serait proposé une seconde fois.
     */
    val downloads: Flow<List<Torrent>> = flow {
        settings.current().takeIf { it.delugeReady }?.let { emit(knownDownloads.of(it.delugeUrl)) }
        while (true) {
            val s = settings.current()
            val seen = deluge.changes.value
            if (s.delugeReady) {
                runCatching { deluge.torrents() }.reported("Deluge · état des téléchargements")
                    .onSuccess { knownDownloads.save(s.delugeUrl, it) }
            }
            val list = if (s.delugeReady) knownDownloads.of(s.delugeUrl) else emptyList()
            emit(list)
            // Vite tant qu'un téléchargement avance (barre de progression), lentement sinon. Un ajout ou une
            // pause faits depuis l'app relisent aussitôt.
            val wait = if (list.any { it.isMoving }) DOWNLOADS_BUSY_MS else DOWNLOADS_IDLE_MS
            withTimeoutOrNull(wait) { deluge.changes.first { it != seen } }
        }
    }.distinctUntilChanged().shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    override fun onCreate() {
        super.onCreate()
        io.github.gmalfray.homing.ui.Palette.television = isTv
        crashLog.install()
        io.github.gmalfray.homing.data.ErrorReport.log = errorLog
        // Jamais d'appareil sans écran d'accueil, même si l'autre a été retiré depuis.
        scope.launch { runCatching { HomeRole(this@HomingApp).restoreIfNeeded() }.reported("Écran d'accueil · contrôle") }
        // Listées avant qu'une lecture puisse ouvrir la sienne.
        PlaybackReserve.leftovers(this).takeIf { it.isNotEmpty() }?.let { old -> scope.launch(Dispatchers.IO) { old.forEach { it.deleteRecursively() } } }
        SeriesTrackWorker.schedule(this)
        io.github.gmalfray.homing.data.channels.HomeChannelsWorker.schedule(this)
        io.github.gmalfray.homing.data.update.UpdateWorker.schedule(this)
        io.github.gmalfray.homing.data.channels.HomeChannelsWorker.now(this)
        IconWorker.schedule(this)
        // Au démarrage, et quand les décors sont coupés ou remis dans les Réglages.
        scope.launch { settings.flow.map { it.festiveDecor }.distinctUntilChanged().collect { IconWorker.now(this@HomingApp) } }
        // Service de suivi changé dans les Réglages : le nouveau reçoit les séries suivies par cet appareil.
        scope.launch {
            settings.flow.map { it.trackingService }.distinctUntilChanged().drop(1).collect {
                trackingRepo.syncUp()
                syncDownloader()
                if (!settings.current().trackingUrlShared) trackingRepo.syncService()
            }
        }
        if (!isTv) scope.launch { settings.flow.map { it.watchesTv }.distinctUntilChanged().collect { TvControlsService.follow(this@HomingApp, it) } }
        // Un changement fait sur cette télé part vers les autres, sans attendre la fin d'une série de réglages. Couvre
        // aussi le démarrage, et le compte Plex tout juste relié.
        if (isTv) scope.launch {
            settings.flow.map { s -> io.github.gmalfray.homing.data.sharedPrefs(s).takeIf { sharedPrefs.ready(s) && prefsChanged(s) } }
                .distinctUntilChanged().collectLatest { changed ->
                    if (changed == null) return@collectLatest
                    delay(3_000)
                    // À part : l'accord modifie les réglages, et ne doit pas s'annuler lui-même en route.
                    scope.launch { sharedPrefs.sync() }
                }
        }
        scope.launch {
            resolvePlexAccount()
            trackingRepo.syncService()
            // Après avoir le compte : pousser au service les séries suivies avant sa configuration.
            trackingRepo.syncUp()
            // Déclare (ou retire) cet appareil comme pilote des téléchargements, pour que les autres
            // appareils du compte sachent lequel s'en charge.
            syncDownloader()
            // Les fiches savent ainsi d'avance quels titres sont déjà pris par un autre compte du serveur Plex.
            sharedLists.refresh()
            // Contrôle à l'ouverture : l'appareil pilote rattrape les nouveaux épisodes sans attendre
            // le créneau périodique (6 h). Sur les autres appareils, checkAll ne fait rien. Différé pour
            // laisser la première frame et les rails se charger d'abord (il interroge indexeur + Deluge).
            delay(2500)
            runCatching { tracker.checkAll() }.reported("Téléchargement auto · contrôle à l'ouverture")
        }
        scope.launch {
            // Après l'affichage de l'accueil, qui a besoin du réseau d'abord.
            delay(10_000)
            prepareUpdate()
        }
    }

    /** Télé revenue à l'écran : reprend les préférences changées entre-temps sur une autre. */
    fun refreshPrefs() {
        if (isTv) scope.launch { sharedPrefs.sync(maxAgeMs = 5 * 60_000L) }
    }

    /** Cherche une nouvelle version de Homing et la télécharge, sauf réglage contraire ou version d'essai. */
    suspend fun prepareUpdate() {
        if (!settings.current().autoUpdate || apkInstaller.testBuild) return
        updater.check()
        updater.download()
    }

    /**
     * Déclare cet appareil comme pilote des téléchargements du compte quand l'interrupteur est actif,
     * ou le retire sinon, pour que les autres appareils affichent « Piloté par … ». Sans effet si le
     * suivi n'est pas prêt (compte Plex inconnu).
     */
    suspend fun syncDownloader() {
        val s = settings.current()
        if (!s.trackingReady) return
        runCatching {
            if (s.downloaderDevice) trackingApi.registerDownloader(s, s.clientId, android.os.Build.MODEL)
            else trackingApi.clearDownloader(s, s.clientId)
        }.reported("Téléchargement auto · appareil pilote")
    }

    /**
     * Appareil tout juste relié à Plex : si un autre appareil du compte pilote déjà les téléchargements, il le
     * reste. Sans ça, le dernier installé prendrait sa place.
     */
    suspend fun keepCurrentDownloader() {
        val s = settings.current()
        if (!s.trackingReady) return
        runCatching {
            val pilot = trackingApi.downloader(s)?.deviceId.orEmpty()
            if (pilot.isNotBlank() && pilot != s.clientId) settings.update { it.copy(downloaderDevice = false) }
        }.reported("Assistant · appareil pilote")
    }

    /** Rattrape l'identité du compte Plex sur les installations déjà connectées (login antérieur au suivi). */
    private suspend fun resolvePlexAccount() {
        val s = settings.current()
        if (s.plexAccountToken.isBlank() || s.plexAccountId.isNotBlank()) return
        runCatching { plexAuth.account(s.plexAccountToken, s.clientId) }.reported("Compte Plex · identité").onSuccess { user ->
            settings.update {
                it.copy(
                    plexAccountId = user.id.toString(),
                    plexAccountName = user.displayName,
                    plexAccountAvatar = user.thumb,
                )
            }
        }
    }
}
