package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.SettingsStore
import io.github.gmalfray.homing.data.SharedPrefsSync
import io.github.gmalfray.homing.data.Translator
import io.github.gmalfray.homing.data.deluge.DelugeClient
import io.github.gmalfray.homing.data.deluge.KnownDownloads
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.RecentFeed
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.playback.IntroDb
import io.github.gmalfray.homing.data.playback.RemoteFile
import io.github.gmalfray.homing.data.playback.SeriesTracksStore
import io.github.gmalfray.homing.data.playback.speechEnd
import io.github.gmalfray.homing.data.playback.subtitleTimes
import io.github.gmalfray.homing.data.plex.PlexAuth
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexWatchlistClient
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.search.SearchHistoryStore
import io.github.gmalfray.homing.data.search.TitleSearch
import io.github.gmalfray.homing.data.tmdb.BrandCache
import io.github.gmalfray.homing.data.tmdb.BrandLink
import io.github.gmalfray.homing.data.tmdb.BlurryTrailers
import io.github.gmalfray.homing.data.tmdb.Trailer
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TitleLogo
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbClient.Companion.logo
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tmdb.TmdbNetwork
import io.github.gmalfray.homing.data.tmdb.YoutubeTrailers
import io.github.gmalfray.homing.data.tracking.OtherVersions
import io.github.gmalfray.homing.data.tracking.ShowTracker
import io.github.gmalfray.homing.data.tracking.TrackingApi
import io.github.gmalfray.homing.data.tracking.TrackingRepository
import io.github.gmalfray.homing.data.tracking.TrackingStore
import io.github.gmalfray.homing.data.watchlist.WatchlistEntry
import io.github.gmalfray.homing.data.watchlist.WatchlistStore
import io.github.gmalfray.homing.ui.FestiveDay
import io.github.gmalfray.homing.ui.festiveDay
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import io.github.gmalfray.homing.data.SecretCipher
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/** Fichiers de réglages, un par sujet. Chaque plateforme les ouvre à sa façon. */
class Stores(
    val settings: DataStore<Preferences>,
    val tracking: DataStore<Preferences>,
    val watchlist: DataStore<Preferences>,
    val searchHistory: DataStore<Preferences>,
    val seriesTracks: DataStore<Preferences>,
    val versions: DataStore<Preferences>,
)

/**
 * Tout ce qui ne dépend pas de l'appareil : clients Plex, Deluge, TMDb et indexeur, listes, téléchargements. Un seul
 * exemplaire par app. Les écrans y accèdent par [HomingParts].
 */
class HomingCore(
    private val files: File,
    private val cache: File,
    private val stores: Stores,
    private val cipher: SecretCipher,
    /** Nom de l'appareil, montré aux autres appareils du compte. */
    private val device: String,
    downloaderByDefault: Boolean = true,
) {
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

        private const val WATCHLIST_RAIL_SIZE = 20
        private const val WATCHLIST_MAX_AGE_MS = 60_000L
        private const val LIBRARY_LOOKUP_MS = 3_000L
    }

    val settings by lazy { SettingsStore(stores.settings, cipher, downloaderByDefault) }

    /** Adresse du serveur Plex et ses bibliothèques, telles que lues la dernière fois par l'app. */
    var knownLibraries: Pair<String, List<io.github.gmalfray.homing.data.plex.PlexDirectory>>? = null
    /** Heure de la dernière liste lue : chaque ouverture depuis le launcher reconstruit l'app, sans la redemander. */
    @Volatile var knownLibrariesAt = 0L

    /** Fête du jour, null un jour ordinaire ou si les Réglages ont coupé les décors. */
    suspend fun festiveToday(): FestiveDay? = if (settings.current().festiveDecor) festiveDay(LocalDate.now()) else null

    /** Plantages enregistrés sur l'appareil, consultables dans les Réglages. */
    val crashLog by lazy { io.github.gmalfray.homing.data.CrashLog.create(files, BuildConfig.VERSION_NAME, device) }

    /** Erreurs rattrapées (réseau, Plex, Deluge...), qui sinon disparaîtraient sans trace. Mêmes Réglages. */
    val errorLog by lazy { io.github.gmalfray.homing.data.CrashLog.createErrors(files, BuildConfig.VERSION_NAME) }

    /** Client réseau de toute l'app. */
    val http by lazy {
        // Cache disque : les réponses cacheables (images, fiches TMDb) sont resservies sans réseau.
        // Dispatcher un peu plus large par hôte : la grille des Nouveautés charge ses fiches par rafales.
        val dispatcher = okhttp3.Dispatcher().apply { maxRequestsPerHost = 10 }
        val builder = OkHttpClient.Builder()
            .cache(okhttp3.Cache(java.io.File(cache, "http"), 64L * 1024 * 1024))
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
            println("HomingNet " + "${req.url.host} ${ms}ms ${req.url.encodedPath}?${req.url.encodedQuery.orEmpty().replace(Regex("(api_key|apikey|X-Plex-Token|token)=[^&]*"), "")} cache=${resp.cacheResponse != null} net=${resp.networkResponse != null} code=${resp.code}")
            resp
        }
        builder.build()
    }
    val plexAuth by lazy { PlexAuth(http) }
    val plex by lazy { PlexClient(http) { settings.current() } }
    val indexer by lazy { TorznabClient(http) }
    val deluge by lazy { DelugeClient(http) { settings.current() } }
    val tmdb by lazy { TmdbClient(http, youtube = YoutubeTrailers(http), blurry = BlurryTrailers(File(files, "blurry_trailers.txt"))) { settings.current() } }
    val recentFeed by lazy { RecentFeed(indexer, tmdb, java.io.File(files, "recent_feed.json")) { settings.current() } }
    val availability by lazy { io.github.gmalfray.homing.data.indexer.Availability(indexer, java.io.File(files, "availability.json")) }
    val translator by lazy { Translator(http) }

    /** Fin probable des dialogues d'une vidéo à [url], d'après l'index de ses sous-titres. */
    suspend fun speechEnd(url: String, durationMs: Long): Long? = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        val file = RemoteFile(http, url)
        speechEnd(subtitleTimes(file::bytes), durationMs)
    }

    val introDb by lazy { IntroDb(http) }

    val weather by lazy { io.github.gmalfray.homing.data.weather.WeatherClient(http) }
    val freeboxTv by lazy { io.github.gmalfray.homing.data.freebox.FreeboxTvClient(http) }
    val tracking by lazy { TrackingStore(stores.tracking) }
    val watchlist by lazy { WatchlistStore(stores.watchlist, PlexWatchlistClient(http) { settings.current() }) }
    val titleSearch by lazy { TitleSearch(plex, tmdb) }
    val searchHistory by lazy { SearchHistoryStore(stores.searchHistory) }
    val seriesTracks by lazy { SeriesTracksStore(stores.seriesTracks) }
    val versions by lazy { io.github.gmalfray.homing.data.playback.VersionStore(stores.versions) }

    val trackingApi by lazy { TrackingApi(http) { session -> settings.update { it.copy(trackingSession = session) } } }
    val sharedLists by lazy { io.github.gmalfray.homing.data.tracking.SharedLists(settings, trackingApi) { plex.serverId() } }
    val trackingRepo by lazy { TrackingRepository(settings, tracking, trackingApi, sharedLists) }
    val sharedPrefs by lazy { SharedPrefsSync(settings, trackingApi) }
    val otherVersions by lazy { OtherVersions(indexer, deluge, File(files, "sent_downloads.json")) }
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
    private val brands by lazy { BrandCache(files, scope) }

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
     * Bande-annonce d'un média Plex, comme le bouton de sa fiche. Pour une saison ou un épisode, c'est
     * celle de la série.
     */
    suspend fun trailer(item: PlexItem): Trailer? {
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
    private val knownDownloads by lazy { KnownDownloads(File(files, "downloads.json")) }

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

    /**
     * Au lancement de l'app : suit le service de suivi choisi, retrouve le compte Plex et rattrape les téléchargements
     * automatiques.
     */
    fun follow() {
        // Service de suivi changé dans les Réglages : le nouveau reçoit les séries suivies par cet appareil.
        scope.launch {
            settings.flow.map { it.trackingService }.distinctUntilChanged().drop(1).collect {
                trackingRepo.syncUp()
                syncDownloader()
                if (!settings.current().trackingUrlShared) trackingRepo.syncService()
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
            if (s.downloaderDevice) trackingApi.registerDownloader(s, s.clientId, device)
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

/**
 * Raccourcis vers [HomingCore] : `app.plex` au lieu de `app.core.plex`. Chaque version (Android, ordinateur) a sa classe
 * `HomingApp`, avec en plus ce qui lui est propre.
 */
interface HomingParts {
    val core: HomingCore

    val scope get() = core.scope
    val firstContentReady get() = core.firstContentReady
    var knownLibraries
        get() = core.knownLibraries
        set(value) { core.knownLibraries = value }
    var knownLibrariesAt
        get() = core.knownLibrariesAt
        set(value) { core.knownLibrariesAt = value }
    val settings get() = core.settings
    val crashLog get() = core.crashLog
    val errorLog get() = core.errorLog
    val plexAuth get() = core.plexAuth
    val plex get() = core.plex
    val indexer get() = core.indexer
    val deluge get() = core.deluge
    val tmdb get() = core.tmdb
    val recentFeed get() = core.recentFeed
    val availability get() = core.availability
    val translator get() = core.translator
    val introDb get() = core.introDb
    val weather get() = core.weather
    val freeboxTv get() = core.freeboxTv
    val tracking get() = core.tracking
    val watchlist get() = core.watchlist
    val titleSearch get() = core.titleSearch
    val searchHistory get() = core.searchHistory
    val seriesTracks get() = core.seriesTracks
    val versions get() = core.versions
    val trackingApi get() = core.trackingApi
    val sharedLists get() = core.sharedLists
    val trackingRepo get() = core.trackingRepo
    val sharedPrefs get() = core.sharedPrefs
    val otherVersions get() = core.otherVersions
    val tracker get() = core.tracker
    val downloads get() = core.downloads

    suspend fun festiveToday() = core.festiveToday()
    suspend fun speechEnd(url: String, durationMs: Long) = core.speechEnd(url, durationMs)
    suspend fun watchlistRail(list: List<WatchlistEntry>?) = core.watchlistRail(list)
    suspend fun loadWatchlistRail(fresh: Boolean = false) = core.loadWatchlistRail(fresh)
    suspend fun watchlistRoute(entry: WatchlistEntry) = core.watchlistRoute(entry)
    suspend fun brand(kind: MediaKind, tmdbId: Int?) = core.brand(kind, tmdbId)
    suspend fun brandLogoUrl(kind: MediaKind, tmdbId: Int?) = core.brandLogoUrl(kind, tmdbId)
    suspend fun railTitleLogo(item: PlexItem) = core.railTitleLogo(item)
    suspend fun railTitleLogo(item: TmdbItem) = core.railTitleLogo(item)
    fun knownRailLogo(item: PlexItem) = core.knownRailLogo(item)
    fun knownRailLogo(item: TmdbItem) = core.knownRailLogo(item)
    suspend fun resolveTitleLogo(item: PlexItem) = core.resolveTitleLogo(item)
    suspend fun trailer(item: PlexItem) = core.trailer(item)
    suspend fun syncDownloader() = core.syncDownloader()
    suspend fun keepCurrentDownloader() = core.keepCurrentDownloader()
}
