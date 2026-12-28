package io.github.gmalfray.homing.data.cast

import android.content.Context
import android.util.Log
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.ErrorReport
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.seriesKey
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import java.io.IOException
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject

data class CastState(
    val devices: List<CastDevice> = emptyList(),
    /** Identifiant de l'appareil choisi, pas encore relié. */
    val connecting: String? = null,
    /** Appareil relié. */
    val device: String? = null,
    /** Vidéo diffusée. Gardée après une déconnexion, pour que le téléphone puisse prendre la suite. */
    val item: PlexItem? = null,
    val next: PlexItem? = null,
    val choice: TrackChoice = TrackChoice(),
    val playing: Boolean = false,
    val waiting: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Sous-titres voulus, mais que Plex a refusé d'incruster ou que l'appareil n'a pas lus. */
    val textRefused: Boolean = false,
    val failure: String? = null,
    /** Ce que Plex et l'appareil ont répondu à chaque essai, pour comprendre un échec sur une simple capture. */
    val trace: List<String> = emptyList(),
)

/**
 * Diffusion vers une télé (téléphone seulement), par Google Cast ou par DLNA, le standard commun aux télés d'autres
 * marques. Un appareil Cast va chercher la vidéo lui-même sur le serveur Plex ; une télé DLNA la demande au téléphone, qui
 * la fait suivre (voir [MediaRelay]). Homing commande, tient la progression à jour et enchaîne les épisodes. Vit aussi
 * longtemps que l'app, pas que l'écran du lecteur : on peut parcourir Homing ou éteindre l'écran pendant la diffusion.
 */
class CastCenter(private val app: HomingApp, private val http: OkHttpClient) {
    private val _state = MutableStateFlow(CastState())
    val state: StateFlow<CastState> = _state

    private val router by lazy { MediaRouter.getInstance(app) }
    private var context: CastContext? = null
    private var selector: MediaRouteSelector = MediaRouteSelector.EMPTY
    private var session: CastSession? = null
    private val client: RemoteMediaClient? get() = session?.remoteMediaClient

    // Télé DLNA choisie, à la place d'une session Google Cast.
    private val network = LocalNetwork(app)
    private val search = DlnaSearch(http)
    private val memory = app.getSharedPreferences("cast", Context.MODE_PRIVATE)
    private var tvs: List<DlnaTv> = emptyList()
    private var searching: Job? = null
    private var linking: Job? = null
    private var tv: DlnaTv? = null
    private var relay: MediaRelay? = null
    private var player: DlnaPlayer? = null

    /** Derniers sous-titres lus, avec le titre et la piste : avancer dans un flux les redemande. */
    private var texts: Pair<String, String?>? = null

    // Essai en cours. Le numéro change à chaque chargement : une nouvelle tardive du précédent est ignorée.
    private var steps: List<CastStep> = emptyList()
    private var stepIndex = 0

    /** Des sous-titres sont voulus pour cette vidéo. */
    private var wantsText = false

    /** L'appareil a déjà reçu l'ordre d'afficher les sous-titres du flux. */
    private var textShown = false
    private var load = 0
    private var loaded = false
    private var conversion: String? = null
    private var opening: Job? = null
    private var following: Job? = null
    private var restoring: Job? = null
    private var welcoming: Job? = null

    /** Position de la dernière coupure sur une télé DLNA. */
    private var brokenAt: Long? = null

    /** Position où (re)charger la vidéo. */
    private var startMs = 0L

    /** Saut demandé, pas encore fait par l'appareil : la position qu'il annonce est encore l'ancienne. */
    private var seeking = false

    /** Vrai tant que Plex attend de savoir où la vidéo s'est arrêtée. */
    private var stopDue = false

    init {
        val executor = Executors.newSingleThreadExecutor()
        runCatching {
            CastContext.getSharedInstance(app, executor)
                .addOnSuccessListener(::ready)
                .addOnFailureListener { ErrorReport.note("Cast · démarrage", it) }
                .addOnCompleteListener { executor.shutdown() }
        }.reported("Cast · démarrage")
    }

    private fun ready(cast: CastContext) {
        context = cast
        selector = cast.mergedSelector ?: MediaRouteSelector.EMPTY
        cast.sessionManager.addSessionManagerListener(sessions, CastSession::class.java)
        cast.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::connected)
    }

    // --- Appareils ---

    private val routes = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = listDevices()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = listDevices()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = listDevices()
    }

    private fun castRoutes() = router.routes.filter { it.isEnabled && !it.isDefaultOrBluetooth && it.matchesSelector(selector) }

    private fun listDevices() {
        // Une app dérivée des services Google (ReVanced) annonce les mêmes appareils : les vrais services passent devant.
        val found = castRoutes().sortedByDescending { it.provider.packageName == GOOGLE_SERVICES }.map { route ->
            val device = com.google.android.gms.cast.CastDevice.getFromBundle(route.extras)
            FoundRoute(
                route.id, route.name, device?.modelName, device?.deviceId,
                device?.hasCapability(com.google.android.gms.cast.CastDevice.CAPABILITY_VIDEO_OUT), device?.inetAddress?.hostAddress,
            )
        }
        _state.update { it.copy(devices = videoDevices(found, tvs)) }
    }

    /** Cherche les appareils du réseau, tant que la liste est à l'écran : la recherche use la batterie. */
    fun startSearch() {
        if (context != null) router.addCallback(selector, routes, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        tvs = emptyList()
        listDevices()
        searching?.cancel()
        searching = app.scope.launch {
            // Les télés déjà vues d'abord : une demande directe répond aussitôt, la recherche prend une à deux secondes.
            launch { search.revisit(memory.getStringSet(KEY_TVS, null).orEmpty().mapNotNull { it.toHttpUrlOrNull() }, ::found) }
            while (true) {
                runCatching { search.look(network::bind, ::found) }.reported("Cast · recherche DLNA").onFailure { if (it is CancellationException) throw it }
                delay(SEARCH_PAUSE_MS)
            }
        }
    }

    /** Une télé trouvée reste dans la liste : elle ne répond pas à chaque question. */
    private fun found(tv: DlnaTv) {
        if (tvs.any { it.id == tv.id }) return
        Log.i(TAG, "télé DLNA trouvée : ${tv.model}")
        tvs = tvs + tv
        listDevices()
        val location = search.locationOf(tv)?.toString() ?: return
        val seen = memory.getStringSet(KEY_TVS, null).orEmpty()
        // La même télé a pu changer d'adresse : les plus anciennes finissent par partir.
        if (location !in seen) memory.edit().putStringSet(KEY_TVS, (seen.toList().takeLast(TVS_KEPT - 1) + location).toSet()).apply()
    }

    fun stopSearch() {
        searching?.cancel()
        router.removeCallback(routes)
    }

    fun connect(device: CastDevice) {
        tvs.firstOrNull { it.id == device.id }?.let { return link(it) }
        val route = castRoutes().firstOrNull { it.id == device.id } ?: return
        _state.update { it.copy(connecting = device.id, failure = null) }
        // Choisir la route ouvre la session : Google Cast l'écoute.
        route.select()
    }

    private fun link(next: DlnaTv) {
        _state.update { it.copy(connecting = next.id, failure = null) }
        linking?.cancel()
        linking = app.scope.launch {
            val ready = runCatching {
                http.soap(next.transport, TRANSPORT, "GetTransportInfo", listOf("InstanceID" to "0"))
                withContext(Dispatchers.IO) { MediaRelay(http, network.addressToward(next.host), InetAddress.getByName(next.host)) }
            }.reported("Cast · liaison DLNA").getOrNull()
            if (ready == null) {
                _state.update { it.copy(connecting = null, failure = "Connexion impossible à ${next.name}.") }
                return@launch
            }
            tv = next
            relay = ready
            steps = emptyList()
            forget()
            _state.update { it.copy(connecting = null, device = next.name, failure = null) }
        }
    }

    /** Arrête la diffusion et rend l'appareil. */
    fun disconnect() {
        if (tv != null) {
            val last = player
            app.scope.launch { runCatching { last?.stop() }.reported("Cast · arrêt DLNA") }
            disconnected()
            return
        }
        context?.sessionManager?.endCurrentSession(true)
    }

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStarted(session: CastSession, id: String) = connected(session)
        override fun onSessionStartFailed(session: CastSession, error: Int) = connectionFailed(session)
        override fun onSessionResuming(session: CastSession, id: String) {}
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = connected(session)
        override fun onSessionResumeFailed(session: CastSession, error: Int) = connectionFailed(session)
        override fun onSessionSuspended(session: CastSession, reason: Int) = _state.update { it.copy(waiting = true) }
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionEnded(session: CastSession, error: Int) = disconnected()
    }

    private fun connectionFailed(session: CastSession) {
        val name = session.castDevice?.friendlyName ?: _state.value.run { devices.firstOrNull { it.id == connecting }?.name }
        disconnected()
        _state.update { it.copy(failure = "Connexion impossible à ${name ?: "l'appareil"}.") }
    }

    private fun connected(next: CastSession) {
        if (session !== next) {
            client?.unregisterCallback(remote)
            session = next
            next.remoteMediaClient?.registerCallback(remote)
        }
        if (_state.value.device == null) {
            // Nouvelle liaison : ce qui passait sur l'ancienne n'y est pas.
            steps = emptyList()
            forget()
            welcome()
        }
        _state.update { it.copy(connecting = null, device = next.castDevice?.friendlyName ?: "Google Cast", failure = null) }
        remote.onStatusUpdated()
    }

    /** Écran Homing sur la télé, si aucune vidéo ne part ou n'est déjà en cours. Refusé, l'écran de Google reste. */
    private fun welcome() {
        welcoming?.cancel()
        welcoming = app.scope.launch {
            delay(WELCOME_DELAY_MS)
            val remote = client ?: return@launch
            val state = remote.mediaStatus?.playerState ?: MediaStatus.PLAYER_STATE_IDLE
            if (_state.value.item != null || state !in EMPTY) return@launch
            val image = withContext(Dispatchers.Default) { runCatching { welcomeImage(app, app.festiveToday()) } }.reported("Cast · écran d'attente").getOrNull() ?: return@launch
            if (image.length > WELCOME_MAX || _state.value.item != null) return@launch
            val media = MediaInfo.Builder(image).setStreamType(MediaInfo.STREAM_TYPE_NONE).setContentType("image/jpeg")
                .setMetadata(MediaMetadata(MediaMetadata.MEDIA_TYPE_PHOTO)).build()
            remote.load(MediaLoadRequestData.Builder().setMediaInfo(media).build())
                .setResultCallback { Log.i(TAG, "écran d'attente (${image.length}) : ${it.status.statusCode} ${it.mediaError.describe()}") }
        }
    }

    private fun disconnected() {
        welcoming?.cancel()
        opening?.cancel()
        restoring?.cancel()
        leaveCurrent()
        CastService.stop(app)
        client?.unregisterCallback(remote)
        session = null
        tv = null
        player = null
        relay?.close()
        relay = null
        load++
        loaded = false
        _state.update { it.copy(connecting = null, device = null, playing = false, waiting = false) }
    }

    /** Oublie la vidéo diffusée, quand le téléphone l'a reprise ou n'en veut plus. */
    fun forget() {
        CastService.stop(app)
        _state.update { it.copy(item = null, next = null, failure = null, textRefused = false) }
    }

    // --- Lecture ---

    /** Diffuse [target] à partir de [atMs], sur l'appareil déjà relié. */
    fun play(target: PlexItem, choice: TrackChoice, atMs: Long) {
        welcoming?.cancel()
        opening?.cancel()
        restoring?.cancel()
        leaveCurrent()
        load++
        loaded = false
        startMs = atMs
        brokenAt = null
        _state.update {
            it.copy(item = target, next = null, choice = choice, playing = false, waiting = true, positionMs = atMs, durationMs = target.duration ?: 0, textRefused = false, failure = null, trace = emptyList())
        }
        opening = app.scope.launch {
            // Une liste d'épisodes ne donne pas les pistes du fichier, sans lesquelles la langue ne se choisit pas.
            val full = if (target.media.firstOrNull()?.parts?.firstOrNull()?.streams.isNullOrEmpty()) {
                runCatching { app.plex.metadata(target.ratingKey) }.getOrElse {
                    if (it is CancellationException) throw it
                    ErrorReport.note("Cast · Plex metadata", it)
                    fail("Plex ne répond pas pour le moment.")
                    return@launch
                }
            } else target
            val settings = app.settings.current()
            val plan = tv?.let { dlnaPlan(full, settings, choice, it) } ?: castPlan(full, settings, choice)
            steps = plan.steps
            wantsText = plan.wantsText
            _state.update { it.copy(item = full, durationMs = full.duration ?: it.durationMs) }
            if (steps.isEmpty()) {
                fail(if (tv != null) "Cette télé ne lit pas le format de ce titre." else "Les appareils Cast ne lisent pas le format vidéo de ce titre.")
                return@launch
            }
            open(full, 0)
        }
        follow()
    }

    fun retry() {
        val s = _state.value
        s.item?.let { play(it, s.choice, s.positionMs) }
    }

    /** Autre langue ou autres sous-titres : la vidéo repart au même endroit, avec les nouvelles pistes. */
    fun choose(choice: TrackChoice) {
        val s = _state.value
        val item = s.item ?: return
        app.scope.launch {
            item.seriesKey(app.settings.current())?.let { key -> runCatching { app.seriesTracks.set(key, choice) }.reported("Cast · choix de la série") }
        }
        play(item, choice, s.positionMs)
    }

    private suspend fun open(item: PlexItem, from: Int) {
        val settings = app.settings.current()
        val choice = _state.value.choice
        val mine = ++load
        loaded = false
        stopConversion()
        val token = runCatching { app.plex.temporaryToken() }.reported("Cast · jeton provisoire").getOrDefault(settings.plexServerToken)
        for (index in from until steps.size) {
            val step = steps[index]
            val id = UUID.randomUUID().toString()
            if (step.way != CastWay.FILE) {
                runCatching { app.plex.selectTracks(item, choice, step.withText) }.reported("Cast · langue de la conversion")
                val decision = runCatching { app.plex.castDecision(item, step, id) }.reported("Cast · avis de Plex").getOrNull()
                trace("${step.describe()} : ${decision?.describe() ?: "pas d'avis de Plex"}")
                // Jamais de conversion de l'image : sans la promesse de Plex de la recopier, on passe à la suite.
                if (decision == null || decision.refused || decision.convertsVideo != false) {
                    ErrorReport.note("Cast · ${step.way}", IllegalStateException(decision?.transcodeDecisionText ?: decision?.generalDecisionText ?: "Plex ne promet pas de recopier l'image"))
                    continue
                }
            }
            if (mine != load) return
            if (tv != null) {
                openOnTv(mine, item, index, id, token)
                return
            }
            val remote = client ?: return
            stepIndex = index
            conversion = id.takeIf { step.way != CastWay.FILE }
            textShown = false
            _state.update { it.copy(textRefused = wantsText && !step.withText) }
            remote.load(request(item, step, PlexClient.castUrl(settings, item, step, id, token), token, id)).setResultCallback { result ->
                if (mine != load) return@setResultCallback
                if (result.status.isSuccess) loaded = true
                else stepFailed(mine, "chargement refusé (${result.status.statusCode}) ${result.mediaError.describe()}")
            }
            return
        }
        fail("Plex n'arrive pas à préparer ce titre pour cet appareil.")
    }

    private suspend fun openOnTv(mine: Int, item: PlexItem, index: Int, id: String, token: String) {
        val tv = tv ?: return
        val relay = relay ?: return
        val step = steps[index]
        val settings = app.settings.current().copy(plexServerToken = token)
        stepIndex = index
        val live = step.way != CastWay.FILE
        conversion = id.takeIf { live }
        // Plex ne coupe qu'à la seconde : la position annoncée doit partir du même instant.
        val from = if (live) startMs / 1000 * 1000 else startMs
        val container = if (live) step.flow else item.media.first().container
        val mime = tv.mimeOf(container)
        relay.clear()
        val textAddress = if (step.withText) tvText(item)?.let { tvSubtitles(it, if (live) from else 0) }?.let(relay::publishText) else null
        if (mine != load) return
        val address = relay.publish(PlexClient.castUrl(settings, item, step, id, token, offsetMs = from), mime, "video.${if (container == "mpegts") "ts" else container ?: "mkv"}", live, textAddress)
        val next = DlnaPlayer(http, tv, DlnaVideo(address, mime, item.displayTitle, from, item.duration ?: 0, !live, textAddress))
        val previous = player
        player = next
        _state.update { it.copy(textRefused = wantsText && textAddress == null) }
        try {
            if (previous != null) try { previous.stop() } catch (_: IOException) { }
            next.start()
            if (mine == load) loaded = true
        } catch (e: IOException) {
            stepFailed(mine, "chargement refusé, ${e.message}")
        }
    }

    /** Sous-titres du titre en cours, lus une fois. Trop longs à venir, la vidéo part sans eux. */
    private suspend fun tvText(item: PlexItem): String? {
        val settings = app.settings.current()
        val choice = _state.value.choice
        val stream = item.wantedTracks(settings, choice).text ?: return null
        val key = "${item.ratingKey}/${stream.id}"
        texts?.takeIf { it.first == key }?.let { return it.second }
        val text = runCatching {
            app.plex.selectTracks(item, choice)
            withTimeoutOrNull(TEXT_WAIT_MS) { app.plex.castSubtitles(item, stream) }
        }.onFailure { if (it is CancellationException) throw it }.reported("Cast · sous-titres").getOrNull()
        trace("sous-titres ${stream.codec} : ${text?.length ?: "pas à temps"}")
        texts = key to text
        return text
    }

    private fun MediaError?.describe() = this?.let { "${it.detailedErrorCode} ${it.reason.orEmpty()}" }.orEmpty()

    private suspend fun request(item: PlexItem, step: CastStep, url: String, token: String, id: String): MediaLoadRequestData {
        val settings = app.settings.current().copy(plexServerToken = token)
        val about = MediaMetadata(if (item.type == "episode") MediaMetadata.MEDIA_TYPE_TV_SHOW else MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, item.displayTitle)
            item.subtitle.takeIf { it.isNotBlank() }?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            PlexClient.imageUrl(settings, item.posterPath, 480, 720)?.let { addImage(WebImage(android.net.Uri.parse(it))) }
        }
        val type = when {
            step.way == CastWay.FILE -> "video/mp4"
            step.dash -> "application/dash+xml"
            else -> "application/x-mpegURL"
        }
        val media = MediaInfo.Builder(url).setStreamType(MediaInfo.STREAM_TYPE_BUFFERED).setContentType(type).setMetadata(about)
            .apply { item.duration?.let { setStreamDuration(it) } }
            // De quoi retrouver la vidéo si Android ferme Homing pendant la diffusion.
            .setCustomData(JSONObject().put(KEY_SERVER, settings.plexServerName).put(KEY_ITEM, item.ratingKey).put(KEY_STEP, stepIndex).put(KEY_CONVERSION, id))
            .build()
        return MediaLoadRequestData.Builder().setMediaInfo(media).setAutoplay(true).setCurrentTime(startMs).build()
    }

    /** L'appareil n'a pas pu lire : la façon suivante prend le relais, au même endroit. */
    private fun stepFailed(which: Int, why: String) {
        if (which != load) return
        load++
        loaded = false
        trace("${steps.getOrNull(stepIndex)?.describe()} : $why")
        ErrorReport.note("Cast · ${steps.getOrNull(stepIndex)?.way}", IllegalStateException(why))
        val item = _state.value.item ?: return
        if (stepIndex + 1 >= steps.size) {
            fail("Cet appareil n'arrive pas à lire ce titre.")
            return
        }
        startMs = _state.value.positionMs
        _state.update { it.copy(waiting = true, playing = false) }
        opening = app.scope.launch { open(item, stepIndex + 1) }
    }

    private fun CastStep.describe() = way.name + (flow?.let { " $it" } ?: if (dash) " DASH" else "") + (if (stereo) " stéréo" else "") + if (withText) " sous-titres" else ""

    private fun trace(line: String) {
        Log.i(TAG, line)
        _state.update { it.copy(trace = it.trace + line) }
    }

    private fun fail(message: String) {
        load++
        loaded = false
        stopConversion()
        _state.update { it.copy(playing = false, waiting = false, failure = message) }
    }

    fun togglePlay() {
        if (!loaded) return
        val player = player ?: return client?.togglePlayback().let { }
        val playing = _state.value.playing
        // Montré tout de suite : la télé met une seconde à le confirmer.
        _state.update { it.copy(playing = !playing) }
        app.scope.launch { runCatching { if (playing) player.pause() else player.resume() }.reported("Cast · commande DLNA") }
    }

    fun seekTo(positionMs: Long) {
        val to = positionMs.coerceIn(0, _state.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        startMs = to
        _state.update { it.copy(positionMs = to) }
        if (!loaded) return
        player?.let { return seekOnTv(it, to) }
        seeking = true
        client?.seek(MediaSeekOptions.Builder().setPosition(to).build())?.setResultCallback { seeking = false } ?: run { seeking = false }
    }

    private fun seekOnTv(player: DlnaPlayer, to: Long) {
        val item = _state.value.item ?: return
        if (steps.getOrNull(stepIndex)?.way != CastWay.FILE) {
            // Un flux préparé au fil de l'eau ne s'avance pas : il repart de l'endroit voulu.
            _state.update { it.copy(waiting = true, playing = false) }
            opening?.cancel()
            opening = app.scope.launch { open(item, stepIndex) }
            return
        }
        seeking = true
        app.scope.launch {
            runCatching { player.seek(to) }.reported("Cast · commande DLNA")
            seeking = false
        }
    }

    fun playNext() {
        val s = _state.value
        s.next?.let { play(it, s.choice, 0) }
    }

    private val remote = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val status = client?.mediaStatus ?: return
            if (_state.value.item == null || steps.isEmpty()) restore(status)
            if (!loaded) return
            showText(status)
            when (status.playerState) {
                MediaStatus.PLAYER_STATE_IDLE -> when (status.idleReason) {
                    MediaStatus.IDLE_REASON_ERROR -> stepFailed(load, "lecture interrompue")
                    MediaStatus.IDLE_REASON_FINISHED -> finished()
                    // Arrêtée depuis la télé ou un autre téléphone.
                    MediaStatus.IDLE_REASON_CANCELED -> { leaveCurrent(); loaded = false; forget() }
                }
                else -> _state.update {
                    it.copy(
                        playing = status.playerState != MediaStatus.PLAYER_STATE_PAUSED,
                        waiting = status.playerState == MediaStatus.PLAYER_STATE_BUFFERING || status.playerState == MediaStatus.PLAYER_STATE_LOADING,
                    )
                }
            }
        }
    }

    /** L'appareil découvre les sous-titres dans le flux, mais ne les affiche que si on le lui demande. */
    private fun showText(status: MediaStatus) {
        if (textShown || steps.getOrNull(stepIndex)?.withText != true) return
        val track = status.mediaInfo?.mediaTracks?.firstOrNull { it.type == MediaTrack.TYPE_TEXT } ?: return
        textShown = true
        val active = status.activeTrackIds ?: LongArray(0)
        if (track.id !in active) client?.setActiveMediaTracks(active + track.id)
    }

    private fun finished() {
        loaded = false
        _state.update { it.copy(positionMs = it.durationMs) }
        val next = _state.value.next
        if (next != null) playNext() else { leaveCurrent(); forget(); welcome() }
    }

    /** Homing rouvert pendant une diffusion qu'il avait lancée : il en reprend les commandes. */
    private fun restore(status: MediaStatus) {
        if (restoring?.isActive == true || opening?.isActive == true) return
        if (status.playerState == MediaStatus.PLAYER_STATE_IDLE || status.playerState == MediaStatus.PLAYER_STATE_UNKNOWN) return
        val data = status.mediaInfo?.customData ?: return
        val key = data.optString(KEY_ITEM).ifBlank { return }
        restoring = app.scope.launch {
            val settings = app.settings.current()
            if (data.optString(KEY_SERVER) != settings.plexServerName) return@launch
            val item = runCatching { app.plex.metadata(key) }.reported("Cast · Plex metadata").getOrNull() ?: return@launch
            val choice = item.seriesKey(settings)?.let { runCatching { app.seriesTracks.get(it) }.getOrNull() } ?: TrackChoice()
            val plan = castPlan(item, settings, choice)
            // Un essai lancé par une autre version de Homing peut ne plus exister : la télé garde alors la main.
            if (plan.steps.isEmpty()) return@launch
            steps = plan.steps
            wantsText = plan.wantsText
            textShown = true
            stepIndex = data.optInt(KEY_STEP).coerceIn(steps.indices)
            conversion = data.optString(KEY_CONVERSION).takeIf { it.isNotBlank() && steps[stepIndex].way != CastWay.FILE }
            load++
            loaded = true
            _state.update {
                it.copy(item = item, choice = choice, durationMs = item.duration ?: 0, textRefused = wantsText && !steps[stepIndex].withText)
            }
            follow()
            remote.onStatusUpdated()
        }
    }

    // --- Progression ---

    /** Suit la position, la dit à Plex toutes les dix secondes et cherche l'épisode suivant. */
    private fun follow() {
        following?.cancel()
        stopDue = true
        seeking = false
        CastService.start(app)
        following = app.scope.launch {
            _state.value.item?.let { item ->
                launch {
                    val next = runCatching { app.plex.nextEpisode(item) }.reported("Cast · épisode suivant").getOrNull()
                    _state.update { it.copy(next = next) }
                }
            }
            var ticks = 0
            if (tv != null) {
                while (true) {
                    delay(TV_TICK_MS)
                    if (!loaded || seeking) continue
                    val mine = load
                    val report = player?.check() ?: continue
                    // Une autre vidéo ou un saut est parti pendant la question : la réponse ne vaut plus.
                    if (!loaded || seeking || mine != load) continue
                    if (!follow(report)) return@launch
                    if (++ticks % TV_REPORT_TICKS == 0) launch { report(if (_state.value.playing) "playing" else "paused") }
                }
            }
            while (true) {
                delay(TICK_MS)
                if (!loaded || seeking) continue
                val remote = client ?: continue
                if (remote.mediaStatus?.playerState !in PLACED) continue
                val length = remote.streamDuration.takeIf { it > 0 }
                _state.update { it.copy(positionMs = remote.approximateStreamPosition, durationMs = length ?: it.durationMs) }
                startMs = _state.value.positionMs
                if (++ticks % REPORT_TICKS == 0) launch { report(if (_state.value.playing) "playing" else "paused") }
            }
        }
    }

    /** Applique ce que la télé vient de dire. Renvoie faux quand il n'y a plus rien à suivre. */
    private fun follow(report: DlnaReport): Boolean {
        report.positionMs?.let { at ->
            startMs = at
            _state.update { it.copy(positionMs = at) }
        }
        when (report.moment) {
            DlnaMoment.WAITING -> _state.update { it.copy(waiting = true) }
            DlnaMoment.PLAYING -> _state.update { it.copy(playing = true, waiting = false) }
            DlnaMoment.PAUSED -> _state.update { it.copy(playing = false, waiting = false) }
            DlnaMoment.FAILED -> stepFailed(load, "lecture jamais partie")
            DlnaMoment.BROKEN -> broken()
            DlnaMoment.LOST -> fail("La télé ne répond plus.")
            // Finie, ou arrêtée avec la télécommande de la télé.
            DlnaMoment.FINISHED -> { finished(); return false }
            DlnaMoment.STOPPED -> { loaded = false; leaveCurrent(); forget(); return false }
        }
        return true
    }

    /** Envoi coupé en route (réseau, serveur) : la vidéo repart au même endroit, sauf si elle s'y arrête encore. */
    private fun broken() {
        val item = _state.value.item ?: return
        val at = _state.value.positionMs
        trace("coupure à ${at / 1000} s")
        if (brokenAt?.let { at - it < BROKEN_AGAIN_MS } == true) return stepFailed(load, "coupée deux fois au même endroit")
        brokenAt = at
        load++
        loaded = false
        startMs = at
        _state.update { it.copy(waiting = true, playing = false) }
        opening = app.scope.launch { open(item, stepIndex) }
    }

    private suspend fun report(state: String) {
        val s = _state.value
        val item = s.item ?: return
        runCatching { app.plex.reportTimeline(item, state, s.positionMs, s.durationMs) }.reported("Cast · Plex reportTimeline")
        conversion?.let { id -> runCatching { app.plex.keepConversion(id) } }
    }

    /** Dit à Plex où la vidéo en cours s'est arrêtée, et libère le serveur. */
    private fun leaveCurrent() {
        following?.cancel()
        stopConversion()
        val s = _state.value
        val item = s.item ?: return
        // Jamais partie : Plex garde la position qu'il connaît.
        if (!stopDue || s.positionMs <= 0 || s.durationMs <= 0) return
        stopDue = false
        // Quitté pendant son générique de fin, l'épisode est vu : Plex ne doit pas le proposer à la reprise.
        val position = if (item.finalCreditsStart(s.durationMs)?.let { s.positionMs >= it } == true) s.durationMs else s.positionMs
        app.scope.launch { runCatching { app.plex.reportTimeline(item, "stopped", position, s.durationMs) }.reported("Cast · Plex reportTimeline") }
    }

    private fun stopConversion() {
        val id = conversion ?: return
        conversion = null
        app.scope.launch { runCatching { app.plex.stopConversion(id) }.reported("Cast · fin de conversion") }
    }

    private companion object {
        const val TAG = "HomingCast"
        const val GOOGLE_SERVICES = "com.google.android.gms"
        const val KEY_SERVER = "homingServer"
        const val KEY_ITEM = "homingItem"
        const val KEY_STEP = "homingStep"
        const val KEY_CONVERSION = "homingConversion"
        const val TICK_MS = 500L
        const val REPORT_TICKS = 20

        /** Une télé DLNA se questionne par le réseau : une fois par seconde suffit. */
        const val TV_TICK_MS = 1_000L
        const val TV_REPORT_TICKS = 10
        const val SEARCH_PAUSE_MS = 1_000L
        const val BROKEN_AGAIN_MS = 30_000L
        const val KEY_TVS = "tvs"
        const val TVS_KEPT = 8

        /** Plex parcourt tout le fichier pour en sortir les sous-titres : on ne fait pas attendre le film davantage. */
        const val TEXT_WAIT_MS = 30_000L

        /** Laisse à une vidéo déjà choisie le temps de partir. */
        const val WELCOME_DELAY_MS = 1_500L
        val EMPTY = setOf(MediaStatus.PLAYER_STATE_IDLE, MediaStatus.PLAYER_STATE_UNKNOWN)

        /** États où la position annoncée par l'appareil est la vraie. */
        val PLACED = setOf(MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.PLAYER_STATE_PAUSED)
    }
}
