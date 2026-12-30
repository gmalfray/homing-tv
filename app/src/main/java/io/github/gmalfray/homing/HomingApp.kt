package io.github.gmalfray.homing

import android.app.Application
import android.net.wifi.WifiManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.github.gmalfray.homing.data.androidKeystore
import io.github.gmalfray.homing.data.searchHistoryData
import io.github.gmalfray.homing.data.seriesTracksData
import io.github.gmalfray.homing.data.settingsData
import io.github.gmalfray.homing.data.trackingData
import io.github.gmalfray.homing.data.versionsData
import io.github.gmalfray.homing.data.watchlistData
import io.github.gmalfray.homing.data.prefsChanged
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.playback.PlaybackReserve
import io.github.gmalfray.homing.data.tracking.SeriesTrackWorker
import io.github.gmalfray.homing.data.remote.RemoteTarget
import io.github.gmalfray.homing.data.remote.TvControlsService
import io.github.gmalfray.homing.data.remote.TvRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import io.github.gmalfray.homing.data.playback.ScenePictures

class HomingApp : Application(), ImageLoaderFactory, HomingParts {
    /** Partie sans Android, commune avec la version ordinateur. */
    override val core by lazy {
        HomingCore(
            filesDir,
            cacheDir,
            Stores(settingsData, trackingData, watchlistData, searchHistoryData, seriesTracksData, versionsData),
            androidKeystore(),
            android.os.Build.MODEL,
        )
    }

    private companion object {
        /** Cache disque des images : de quoi garder affiches et fonds de toute une bibliothèque. */
        const val IMAGE_DISK_CACHE_BYTES = 150L * 1024 * 1024
    }

    /**
     * Appareil d'entrée de gamme (Android le déclare « low RAM », comme le Mi TV Stick : 1 Go, GPU Mali-450).
     * L'interface y allège ce qui coûte le plus au GPU : pas de bande-annonce en fond, fonds d'écran sans
     * fondu enchaîné et décodés en demi-définition.
     */
    val lowEnd: Boolean by lazy {
        getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
    }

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

    /** Mémoire et trace des bandes-annonces de l'accueil. */
    val previewGuard by lazy { io.github.gmalfray.homing.data.PreviewGuard.create(this) }

    /** Note dans la même trace les moments où l'accueil reste figé. */
    val stallWatch by lazy { io.github.gmalfray.homing.data.StallWatch.ofMainThread { previewGuard.note(it) } }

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
            core.http.newBuilder()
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

    /** Miniatures d'une vidéo à [url], ou null si l'appareil ne peut pas les faire sans peiner. */
    fun scenePictures(url: String): ScenePictures? = if (lowEnd) null else ScenePictures(core.http, url)

    val apkInstaller by lazy { io.github.gmalfray.homing.data.update.SessionInstaller(this) }
    val updater by lazy {
        io.github.gmalfray.homing.data.update.Updater(core.http, java.io.File(cacheDir, "update"), BuildConfig.VERSION_NAME, apkInstaller)
    }

    /** Diffusion vers une télé, par Google Cast ou DLNA. Null sur une télé, qui reçoit mais n'envoie pas. */
    val cast by lazy { if (isTv) null else io.github.gmalfray.homing.data.cast.CastCenter(this, core.http) }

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
        core.follow()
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
}
