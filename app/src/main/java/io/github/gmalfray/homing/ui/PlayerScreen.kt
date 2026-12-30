package io.github.gmalfray.homing.ui

import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.gmalfray.homing.data.reported
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.INTRO_FILE_MS
import io.github.gmalfray.homing.data.playback.INTRO_OFFER_MS
import io.github.gmalfray.homing.data.playback.MediaTrack
import io.github.gmalfray.homing.data.playback.PlaybackReserve
import io.github.gmalfray.homing.data.playback.SEEK_STEP_MS
import io.github.gmalfray.homing.data.playback.SUGGESTION_MS
import io.github.gmalfray.homing.data.playback.SoundTweaks
import io.github.gmalfray.homing.data.playback.SubtitleLook
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.UP_NEXT_MS
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.holdSpeed
import io.github.gmalfray.homing.data.playback.knowsCredits
import io.github.gmalfray.homing.data.playback.skippableAt
import io.github.gmalfray.homing.data.playback.upNextStart
import io.github.gmalfray.homing.data.playback.withMarkers
import io.github.gmalfray.homing.data.playback.pickAudio
import io.github.gmalfray.homing.data.playback.pickText
import io.github.gmalfray.homing.data.playback.seriesKey
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker
import io.github.gmalfray.homing.data.remote.RemoteCommand
import io.github.gmalfray.homing.data.remote.RemoteStatus
import io.github.gmalfray.homing.data.remote.RemoteTarget
import io.github.gmalfray.homing.HomingApp
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import io.github.gmalfray.homing.data.playback.asksStillThere
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.withFrameNanos
import android.os.SystemClock

/** Temps que la position visée reste affichée après la fin d'une avance. */
private const val SCRUB_LINGER_MS = 1_200L

/** Une touche maintenue se répète sans arrêt : au-delà de ce silence, elle a été relâchée sans qu'on le sache. */
private const val HOLD_LOST_MS = 1_000L

/** Télé : temps laissé après le dernier appui pour voir la miniature, et appuyer encore, avant que la vidéo y aille. */
private const val SETTLE_MS = 1_000L

/** Le même temps d'affichage, une fois que la vidéo est allée à l'endroit déjà montré en miniature. */
private const val SETTLED_LINGER_MS = 300L

/** Attente au plus de l'image visée avant d'y aller, puis de la vidéo à l'arrivée. */
private const val SCENE_WAIT_MS = 2_000L

/** Décor gardé derrière la vidéo pendant qu'elle reprend tout l'écran. */
private const val BACKDROP_LINGER_MS = 250L

/** Temps minimal pour regarder une miniature arrivée tard. */
private const val SCENE_SEEN_MS = 700L

/** Écart admis autour de l'instant visé, en part de la durée : de quoi trouver une image clé. */
private const val SCRUB_TOLERANCE = 0.005

/** Dernier instant qu'une avance maintenue peut viser, compté depuis la fin. */
private const val SCRUB_END_MS = 10_000L

private const val SUBTITLE_STEP_MS = 250L
private const val SUBTITLE_MAX_MS = 10_000L

/** En deçà, une mise en tampon passe inaperçue. */
private const val SPINNER_DELAY_MS = 500L

@Composable
fun PlayerScreen(settings: AppSettings, ratingKey: String, resume: Boolean, shuffle: Boolean = false, onExit: () -> Unit) {
    val app = LocalApp.current
    var item by remember { mutableStateOf<PlexItem?>(null) }
    var choice by remember { mutableStateOf(TrackChoice()) }
    var failure by remember { mutableStateOf<PlayerFailure?>(null) }
    // Position où reprendre après une coupure ; null à la première lecture.
    var startAt by remember { mutableStateOf<Long?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    // Diffusion sur une télé : le téléphone n'est plus que la télécommande.
    val cast = app.cast
    val onAir = cast?.state?.collectAsStateWithLifecycle()?.value
    val live = remember { LivePlayback() }
    var casting by remember { mutableStateOf(cast?.state?.value?.device != null) }
    var startPaused by remember { mutableStateOf(false) }
    LaunchedEffect(ratingKey, attempt) {
        if (item != null) return@LaunchedEffect
        runCatching { app.plex.metadata(ratingKey) }.reported("Lecteur · Plex metadata").onSuccess { loaded ->
            // Lu avant de démarrer : la bonne langue s'entend dès la première seconde.
            loaded.seriesKey(settings)?.let { key -> choice = runCatching { app.seriesTracks.get(key) }.reported("Lecteur · choix de la série").getOrDefault(TrackChoice()) }
            item = loaded.withVersion(runCatching { app.versions.chosen(settings, ratingKey).first() }.reported("Lecteur · version choisie").getOrNull())
        }
            .onFailure { failure = PlayerFailure(it.readable(), null, null, retryAlone = true) }
    }
    fun retry() {
        failure?.item?.let { item = it }
        startAt = failure?.positionMs
        failure = null
        attempt++
    }
    LaunchedEffect(onAir?.device, item) {
        val source = item ?: return@LaunchedEffect
        if (cast == null || onAir == null) return@LaunchedEffect
        if (onAir.device != null) {
            // Déjà à la télé (ouvert depuis la barre de diffusion) : on n'y touche pas.
            if (casting && cast.state.value.item?.ratingKey == source.ratingKey) return@LaunchedEffect
            val (playing, position) = live.now?.invoke() ?: (source to (startAt ?: if (resume) source.viewOffset ?: 0L else 0L))
            live.now = null
            failure = null
            cast.play(playing, choice, position)
            casting = true
        } else if (casting) {
            // Diffusion arrêtée : le téléphone prend la suite, en pause pour ne surprendre personne.
            val last = cast.state.value
            last.item?.let { item = it; choice = last.choice }
            startAt = last.positionMs
            startPaused = true
            casting = false
            cast.forget()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val loaded = item
        val failed = failure
        when {
            casting && cast != null && loaded != null -> CastRemote(settings, cast, loaded, onExit)
            failed != null -> PlayerFailureMessage(failed, onRetry = ::retry, onExit = onExit)
            loaded == null -> CenterMessage("Préparation de la lecture", loading = true)
            else -> Playback(settings, loaded, choice, { choice = it }, resume, shuffle, startAt, startPaused, live, onExit) { failure = it }
        }
    }
}

/** Ce que joue le téléphone et où il en est, pour qu'une télé puisse prendre la suite. */
private class LivePlayback(var now: (() -> Pair<PlexItem, Long>)? = null)

/** Lecture arrêtée par un échec : ce qu'on en dit, et de quoi la reprendre là où elle en était. */
private class PlayerFailure(val message: String, val item: PlexItem?, val positionMs: Long?, val retryAlone: Boolean)

/** Dit ce qui bloque la lecture. Plex coupé, elle repart toute seule dès qu'il répond, pendant quelques minutes. */
@Composable
private fun PlayerFailureMessage(failure: PlayerFailure, onRetry: () -> Unit, onExit: () -> Unit) {
    val app = LocalApp.current
    val focus = remember { FocusRequester() }
    val currentOnRetry by rememberUpdatedState(onRetry)
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    WhileVisibleEffect(failure) {
        if (!failure.retryAlone) return@WhileVisibleEffect
        repeat(RETRY_CHECKS) {
            delay(RETRY_CHECK_MS)
            if (runCatching { app.plex.libraries() }.isSuccess) { currentOnRetry(); return@WhileVisibleEffect }
        }
    }
    val resume = failure.positionMs?.takeIf { it > 0 }?.let { " La lecture reprendra à ${clock(it)}." }.orEmpty()
    CenterMessage(failure.message + resume) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PillButton("Réessayer", onRetry, Modifier.focusRequester(focus), icon = Icons.Default.Replay)
            PillButton("Retour", onExit)
        }
    }
}

private const val RETRY_CHECK_MS = 5_000L
private const val RETRY_CHECKS = 60

/** Position d'arrêt que Plex n'a pas encore reçue. */
private var pendingStop: Job? = null

/** Dit à Plex où la lecture s'est arrêtée. S'il est coupé, on insiste quelques minutes : la reprise en dépend. */
private fun reportStop(app: HomingApp, item: PlexItem, positionMs: Long, durationMs: Long) {
    pendingStop?.cancel()
    pendingStop = app.scope.launch {
        repeat(STOP_TRIES) {
            if (runCatching { app.plex.reportTimeline(item, "stopped", positionMs, durationMs) }.reported("Lecteur · Plex reportTimeline").isSuccess) return@launch
            delay(STOP_RETRY_MS)
        }
    }
}

/** Ce que le lecteur joue vraiment, pour les infos de lecture. */
@OptIn(UnstableApi::class)
private fun ExoPlayer.playing(sound: SoundTweaks) = PlayingFormat(
    width = videoFormat?.width ?: 0,
    height = videoFormat?.height ?: 0,
    videoMime = videoFormat?.sampleMimeType,
    audioMime = audioFormat?.sampleMimeType,
    audioChannels = audioFormat?.channelCount ?: 0,
    audioLanguage = audioFormat?.language,
    decodedChannels = if (sound.active) sound.decodedChannels else 0,
    aheadMs = totalBufferedDuration,
    lostFrames = videoDecoderCounters?.droppedBufferCount ?: 0,
)

private const val FACTS_MS = 1_000L
private const val SOUND_SWITCH_MS = 150L
private const val RESERVE_CHECK_MS = 500L
/** Contrôles cachés : écart de position au-delà duquel l'écran du lecteur est mis à jour. */
private const val HIDDEN_POSITION_MS = 5_000L
private const val LOADED_CHECK_MS = 500L
private const val STOP_TRIES = 20
private const val STOP_RETRY_MS = 15_000L

/** Vrai si le contenu du fichier n'a été reconnu par aucun lecteur : format inconnu, ou fichier vide ou abîmé. */
private fun PlaybackException.isUnknownContent() = errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
    errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED

/** Vrai si la lecture s'est arrêtée faute de connexion : la version convertie par Plex n'y changerait rien. */
private fun PlaybackException.isConnectionLoss() = errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
    errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT || errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
    errorCode == PlaybackException.ERROR_CODE_TIMEOUT

@OptIn(UnstableApi::class)
@Composable
private fun Playback(
    settings: AppSettings,
    item0: PlexItem,
    choice0: TrackChoice,
    onChoice: (TrackChoice) -> Unit,
    resume: Boolean,
    shuffle: Boolean,
    startAt: Long?,
    startPaused: Boolean,
    live: LivePlayback,
    onExit: () -> Unit,
    onFailure: (PlayerFailure) -> Unit,
) {
    val app = LocalApp.current
    val context = LocalContext.current
    val isPhone = LocalIsPhone.current
    val scope = rememberCoroutineScope()
    val activity = remember { context.findActivity() }
    val sound = remember { SoundTweaks(settings.clearVoices, settings.nightSound) }
    val renderers = remember { PlayerRenderers(context, sound) }
    val reserve = remember { if (isPhone && settings.reserveMinutes > 0) PlaybackReserve(context.applicationContext, settings.reserveMinutes) else null }
    val player = remember {
        val builder = ExoPlayer.Builder(context, renderers)
        reserve?.let { builder.setMediaSourceFactory(DefaultMediaSourceFactory(it.sources)) }
        builder.build().apply {
            // Les autres apps se taisent pendant la vidéo ; sur téléphone, débrancher le casque la met en pause.
            setAudioAttributes(VIDEO_SOUND, true)
            setHandleAudioBecomingNoisy(isPhone)
            // Pendant une avance, l'image clé la plus proche suffit : elle vient bien plus vite que l'instant exact.
            scrubbingModeParameters = scrubbingModeParameters.buildUpon().setFractionalSeekTolerance(SCRUB_TOLERANCE, SCRUB_TOLERANCE).build()
        }
    }

    var current by remember { mutableStateOf(item0) }
    // Épisodes au hasard déjà passés, pour ne pas y revenir tout de suite.
    val played = remember { linkedSetOf<String>() }
    var nextEp by remember { mutableStateOf<PlexItem?>(null) }

    var isPlaying by remember { mutableStateOf(true) }
    // Bouton montré : un court chargement, après un saut, n'est pas une pause.
    var showPause by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var loaded by remember { mutableFloatStateOf(0f) }

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Position visée pendant une avance : la vidéo n'y va qu'à la fin du geste ou de l'appui.
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    // Où était la vidéo au début de l'avance, pour y revenir avec Retour.
    var scrubOrigin by remember { mutableLongStateOf(0L) }
    // Télé, sans miniatures : la vidéo, réduite au-dessus de la barre, montre elle-même la scène visée.
    var videoPreview by remember { mutableStateOf(false) }
    // Télé : une touche d'avance est enfoncée.
    var seekHeld by remember { mutableStateOf(false) }
    var videoPlace by remember { mutableStateOf<Rect?>(null) }
    // La vidéo est bien réduite à l'écran : avant, la scène visée se verrait en grand.
    var videoReduced by remember { mutableStateOf(false) }
    // Miniature affichée, et depuis quand.
    var previewAt by remember { mutableLongStateOf(-1L) }
    var previewSince by remember { mutableLongStateOf(0L) }
    var holdStart by remember { mutableLongStateOf(0L) }
    var holdLast by remember { mutableLongStateOf(0L) }
    // Décalage des sous-titres de cette vidéo, positif quand ils viennent plus tard.
    var subtitleDelayMs by remember { mutableLongStateOf(0L) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    // Retour visuel du double-tap : -1 recul, +1 avance ; le cumul affiche « 20 s » après deux tapes.
    var seekSide by remember { mutableIntStateOf(0) }
    var seekAmount by remember { mutableIntStateOf(0) }

    // Dernier geste, et épisodes partis seuls depuis : au bout d'un moment, « Toujours là ? » remplace l'enchaînement.
    var lastGestureAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var chained by remember { mutableIntStateOf(0) }
    var stillThere by remember { mutableStateOf(false) }
    var autoplayCancelled by remember { mutableStateOf(false) }
    var advancing by remember { mutableStateOf(false) }
    var upNextVisible by remember { mutableStateOf(false) }
    // Vrai quand la télécommande est sur les boutons de la carte.
    var cardFocused by remember { mutableStateOf(false) }
    // Secondes avant l'enchaînement, ou null tant que la carte ne fait que le proposer.
    var countdown by remember { mutableStateOf<Int?>(null) }
    // Fin des dialogues, d'où le générique est estimé quand rien ne le donne.
    var speechEnd by remember { mutableStateOf<Long?>(null) }
    var transcoding by remember { mutableStateOf(false) }
    var convertedWithText by remember { mutableStateOf(false) }
    // Ni l'appareil ni Plex ne reconnaissent ce fichier : il est sans doute vide ou abîmé.
    var fileSuspect by remember { mutableStateOf(false) }
    // Pistes audio et sous-titres exposées par le flux, et ouverture de la feuille de choix.
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var showTracks by remember { mutableStateOf(false) }
    // Infos de lecture affichées par-dessus la vidéo, jusqu'à ce qu'on les cache.
    var showFacts by remember { mutableStateOf(false) }
    // Langue et sous-titres choisis à la main : retenus pour la série, ou le temps de la lecture pour un film.
    var choice by remember { mutableStateOf(choice0) }
    var tracksChosen by remember { mutableStateOf(false) }
    // Générique : auto-skip quand l'épisode arrive par enchaînement, sinon bouton « Passer le générique ».
    var autoSkipIntro by remember { mutableStateOf(false) }
    var introSkipped by remember { mutableStateOf(false) }

    // Série d'un épisode dont personne n'a relevé le générique, quand la clé permet de l'envoyer. Et le relevé en cours.
    var unmarkedShow by remember { mutableStateOf<PlexItem?>(null) }
    var marking by remember { mutableStateOf<IntroMarking?>(null) }

    val surfaceFocus = remember { FocusRequester() }
    val playNowFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    val controlsFocus = remember { FocusRequester() }
    // Vrai quand la télécommande est sur les boutons des contrôles, et non sur la vidéo.
    var controlsFocused by remember { mutableStateOf(false) }
    // La vidéo attend des données : au-delà d'un instant, un cercle le montre.
    var buffering by remember { mutableStateOf(true) }
    var showSpinner by remember { mutableStateOf(false) }
    LaunchedEffect(buffering) {
        if (buffering) delay(SPINNER_DELAY_MS)
        showSpinner = buffering
    }

    fun touch() { lastInteraction = System.currentTimeMillis(); controlsVisible = true }

    fun start(target: PlexItem, url: String, startMs: Long) {
        tracksChosen = false
        val about = MediaMetadata.Builder().setTitle(playerTitle(target)).setArtist(playerSubtitle(target)).build()
        player.setMediaItem(MediaItem.Builder().setUri(url).setMediaMetadata(about).build(), startMs)
        resetTracks(player, settings, choice)
        player.prepare()
    }

    /** Version convertie par Plex, dans la langue voulue si Plex accepte de la noter ; sinon dans celle qu'il choisit. */
    fun convert(target: PlexItem, startMs: Long, withText: Boolean = true) {
        transcoding = true
        convertedWithText = withText
        scope.launch {
            runCatching { app.plex.selectTracks(target, choice, withText) }.reported("Lecteur · langue de la conversion")
            // L'épisode a pu changer pendant l'échange avec Plex.
            if (current.ratingKey == target.ratingKey) start(target, PlexClient.transcodeUrl(settings, target), startMs)
        }
    }

    fun load(target: PlexItem, startMs: Long) {
        transcoding = false
        fileSuspect = false
        player.playWhenReady = true
        fun open() {
            val direct = PlexClient.directPlayUrl(settings, target)
            if (direct == null) convert(target, startMs) else start(target, direct, startMs)
        }
        val mode = if (isPhone || !settings.matchFrameRate) null else activity?.displayModeFor(target.frameRate)
        if (mode == null) open() else scope.launch {
            // La télé change de fréquence avant la première image, pas pendant.
            activity?.switchDisplayMode(mode)
            if (current.ratingKey == target.ratingKey) open()
        }
    }

    fun keepChoice(picked: TrackChoice) {
        choice = picked
        // Gardé aussi au-dessus : après une coupure, la lecture reprend dans la même langue.
        onChoice(picked)
        val key = current.seriesKey(settings) ?: return
        app.scope.launch { runCatching { app.seriesTracks.set(key, picked) }.reported("Lecteur · choix de la série") }
    }

    fun togglePlay() {
        if (showPause) player.pause() else player.play()
        touch()
    }

    fun seekBy(deltaMs: Long) {
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val target = (player.currentPosition + deltaMs).coerceAtLeast(0L).let { if (dur > 0) it.coerceAtMost(dur) else it }
        player.seekTo(target)
        positionMs = target
    }

    fun durationNow() = player.duration.takeIf { it != C.TIME_UNSET } ?: durationMs

    // Miniatures du serveur, sinon tirées du fichier.
    fun serverPicture(atMs: Long) = if (settings.seekPictures) PlexClient.videoThumbUrl(settings, current, atMs) else null
    val scenes = remember(current.ratingKey) {
        if (!settings.seekPictures || serverPicture(0) != null) null
        else PlexClient.directPlayUrl(settings, current)?.let { app.scenePictures(it) }
    }
    DisposableEffect(scenes) { onDispose { scenes?.close() } }

    /** Sans miniatures, la vidéo elle-même montre la scène visée. Pas pendant une conversion, que chaque saut relancerait. */
    fun scrubsInPicture() = !transcoding && !app.lowEnd && scenes?.works != true && serverPicture(0) == null

    // Télé : les appuis se cumulent sur la miniature, et la vidéo n'y va qu'après le dernier.
    val settles = !isPhone && !app.lowEnd && settings.seekPictures

    /** [moving] : la barre se déplace en continu, par opposition à un saut de 10 s. */
    fun scrubTo(target: Long, moving: Boolean) {
        if (scrubMs == null) scrubOrigin = player.currentPosition
        scrubbing = true
        // Une avance maintenue s'arrête un peu avant la fin : sinon l'épisode suivant partirait sans laisser le temps d'annuler.
        val end = if (moving) durationNow() - SCRUB_END_MS else durationNow()
        val to = target.coerceIn(0L, end.coerceAtLeast(0L))
        scrubMs = to
        // Commencée avec la vidéo, l'avance finit avec elle, même si une miniature arrive entre-temps.
        if ((moving || settles) && (videoPreview || scrubsInPicture())) {
            if (!player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(true)
            if (settles) videoPreview = true else player.seekTo(to)
        }
        touch()
    }

    fun endScrub() {
        if (!scrubbing) return
        scrubbing = false
        // Coupé avant le dernier saut, qui doit tomber à l'instant affiché.
        // La vidéo réduite reprend toute sa place une fois arrivée (voir plus bas).
        if (player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(false)
        scrubMs?.let { player.seekTo(it); positionMs = it }
        touch()
    }

    /** Retour pendant une avance : la vidéo reste, ou revient, où elle était. */
    fun cancelScrub() {
        // Avec les miniatures, la vidéo n'a pas bougé tant que l'avance n'est pas finie.
        val moved = !scrubbing || player.isScrubbingModeEnabled
        scrubbing = false
        seekHeld = false
        if (player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(false)
        if (moved) player.seekTo(scrubOrigin)
        positionMs = player.currentPosition
        // Réduite, la vidéo revient d'abord à son point de départ, puis reprend toute sa place.
        scrubMs = if (videoPreview) scrubOrigin else null
        touch()
    }

    /** Gauche, Droite, ou les touches de retour et d'avance rapides. Un appui saute de 10 s ; maintenu, il accélère. */
    fun onSeekKey(event: KeyEvent, side: Int): Boolean {
        if (event.type == KeyEventType.KeyUp) { if (settles) seekHeld = false else endScrub(); return true }
        seekHeld = true
        val now = event.nativeKeyEvent.eventTime
        val from = scrubMs ?: player.currentPosition
        if (event.nativeKeyEvent.repeatCount == 0) {
            holdStart = now
            scrubTo(from + side * SEEK_STEP_MS, moving = false)
        } else {
            scrubTo(from + side * (now - holdLast).coerceIn(0L, 200L) * holdSpeed(now - holdStart, durationNow()), moving = true)
        }
        holdLast = now
        return true
    }

    /** Boutons de saut de 10 s. */
    fun step(side: Int) {
        if (settles) scrubTo((scrubMs ?: player.currentPosition) + side * SEEK_STEP_MS, moving = false)
        else { seekBy(side * SEEK_STEP_MS); touch() }
    }

    fun gesture() { lastGestureAt = SystemClock.elapsedRealtime(); chained = 0 }

    /** Dit à Plex où s'arrête l'épisode qu'on quitte. Quitté pendant son générique de fin, il est vu : Plex ne doit pas le proposer à la reprise. */
    fun reportLeaving() {
        val finishing = current
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: finishing.duration ?: 0L
        val pos = player.currentPosition.let { p -> if ((finishing.finalCreditsStart(dur) ?: speechEnd)?.let { p >= it } == true) dur else p }
        app.scope.launch { runCatching { app.plex.reportTimeline(finishing, "stopped", pos, dur) }.reported("Lecteur · Plex reportTimeline") }
    }

    fun advance(target: PlexItem) {
        if (advancing) return
        advancing = true
        // Déjà dit à Plex quand la question s'est affichée.
        if (stillThere) stillThere = false else reportLeaving()
        val previous = current
        scope.launch {
            val full = (runCatching { app.plex.metadata(target.ratingKey) }.reported("Lecteur · Plex metadata").getOrNull() ?: target).likeVersionOf(previous)
            durationMs = 0L
            positionMs = 0L
            autoSkipIntro = true
            scrubbing = false
            scrubMs = null
            player.setScrubbingModeEnabled(false)
            videoPreview = false
            subtitleDelayMs = 0L
            current = full
            load(full, 0L)
        }
    }

    /** Fin d'un épisode que personne n'a interrompu : le suivant part, ou Homing demande d'abord s'il y a quelqu'un. */
    fun follow(target: PlexItem) {
        if (advancing || stillThere) return
        if (asksStillThere(chained, SystemClock.elapsedRealtime() - lastGestureAt, settings.stillThereHours)) {
            reportLeaving()
            stillThere = true
            upNextVisible = false
            showTracks = false
            player.pause()
        } else {
            chained++
            advance(target)
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val position = player.currentPosition.takeIf { it > 0 } ?: 0L
                io.github.gmalfray.homing.data.ErrorReport.note("Lecteur · ${e.errorCodeName}", e)
                if (e.isConnectionLoss()) {
                    onFailure(PlayerFailure("La connexion à Plex a été coupée.", current, position, retryAlone = true))
                    return
                }
                // Plex n'en tire rien non plus : le fichier est en cause, pas l'appareil. Une autre conversion échouerait aussi.
                if (transcoding && fileSuspect) {
                    onFailure(PlayerFailure("Le fichier est vide ou abîmé sur le serveur.", current, position, retryAlone = false))
                    return
                }
                // Incruster des sous-titres oblige Plex à convertir l'image, ce qu'un serveur chargé refuse. Sans eux,
                // il peut souvent la recopier : mieux vaut le film sans sous-titres que pas de film.
                if (transcoding && convertedWithText) {
                    convert(current, position, withText = false)
                    return
                }
                if (transcoding) {
                    onFailure(PlayerFailure("Plex n'arrive pas à lire ce titre sur cet appareil.", current, position, retryAlone = false))
                    return
                }
                fileSuspect = e.isUnknownContent() && !current.analyzed
                convert(current, position)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) return
                // Reprise demandée d'ailleurs que des boutons : télécommande, téléphone, casque.
                if (playWhenReady && stillThere) nextEp?.let { gesture(); advance(it) }
            }

            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }

            override fun onEvents(p: Player, events: Player.Events) { if (!scrubbing) showPause = !Util.shouldShowPlayButton(p) }

            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
                // Une seule fois par fichier : ensuite, la main reste à la feuille de choix.
                if (!tracksChosen && !t.isEmpty) {
                    tracksChosen = true
                    applyLanguages(player, t, settings, choice)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: current.duration ?: 0L
                }
                if (state == Player.STATE_ENDED) {
                    val n = nextEp
                    if (stillThere) return
                    if (n != null && !autoplayCancelled) follow(n) else onExit()
                }
            }
        }
        player.addListener(listener)
        pendingStop?.cancel()
        load(current, startAt ?: if (resume) current.viewOffset ?: 0L else 0L)
        if (startPaused) player.pause()
        live.now = { current to player.currentPosition }
        onDispose {
            live.now = null
            val position = player.currentPosition
            val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: current.duration ?: 0L
            val finishing = current
            player.removeListener(listener)
            player.release()
            reserve?.close()
            if (!isPhone) activity?.restoreDisplayMode()
            if (!stillThere) reportStop(app, finishing, position, duration)
        }
    }

    // Session média : boutons du casque et de la petite fenêtre, « pause » à la voix. Fermée quand Homing n'est plus à
    // l'écran, sinon ces boutons relanceraient une vidéo que personne ne voit.
    LifecycleStartEffect(player) {
        val session = runCatching { MediaSession.Builder(context, player).setId(java.util.UUID.randomUUID().toString()).build() }
            .reported("Lecteur · session média").getOrNull()
        onStopOrDispose { session?.release() }
    }

    // Téléphones reliés à la télé : tant que la vidéo est à l'écran, ils la voient sur leur écran verrouillé et la commandent.
    if (!isPhone) WhileVisibleEffect(player) {
        app.serveRemotes(object : RemoteTarget {
            // Lu dans le lecteur, pas à l'écran, qui ne suit un ordre qu'un instant après.
            private val playing get() = !Util.shouldShowPlayButton(player)

            override fun status() = RemoteStatus(
                server = settings.plexServerName,
                ratingKey = current.ratingKey,
                title = playerTitle(current),
                subtitle = playerSubtitle(current).orEmpty(),
                art = current.backdropPath ?: current.posterPath,
                playing = playing,
                buffering = playing && player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition,
                durationMs = durationNow(),
                hasNext = nextEp != null,
            )

            override fun run(command: RemoteCommand, value: Long) {
                when (command) {
                    RemoteCommand.PLAY -> player.play()
                    RemoteCommand.PAUSE -> player.pause()
                    RemoteCommand.SEEK_BY -> seekBy(value)
                    RemoteCommand.SEEK_TO -> seekBy(value - player.currentPosition)
                    RemoteCommand.NEXT -> nextEp?.let { advance(it) }
                    RemoteCommand.STOP -> return onExit()
                }
                touch()
            }
        })
    }
    // Boutons du casque : pour cette vidéo, même si une télé joue aussi (voir TvControlsService).
    if (isPhone) DisposableEffect(player) {
        app.phonePlayer = player
        onDispose { app.phonePlayer = null }
    }

    // Réserve du téléphone : elle ne prend la connexion qu'une fois la mémoire du lecteur pleine, et la rend s'il se vide.
    val directUrl = remember(current.ratingKey, transcoding) { if (transcoding) null else PlexClient.directPlayUrl(settings, current) }
    if (reserve != null && directUrl != null && durationMs > 0) WhileVisibleEffect(directUrl, durationMs) {
        launch { reserve.fill(directUrl, durationMs) }
        var full = 0L
        try {
            while (true) {
                val ahead = player.totalBufferedDuration
                val ready = player.playbackState == Player.STATE_READY && !scrubbing
                if (ready && !player.isLoading) { full = ahead; reserve.allowed = true }
                else if (!ready || ahead < full / 2) reserve.allowed = false
                delay(RESERVE_CHECK_MS)
            }
        } finally {
            reserve.allowed = false
        }
    }

    // Part déjà téléchargée, montrée sur la barre.
    LaunchedEffect(controlsVisible, directUrl) {
        while (controlsVisible) {
            val duration = durationNow()
            val more = if (reserve == null || directUrl == null) 0f else withContext(Dispatchers.IO) { reserve.aheadPart(directUrl) }
            loaded = if (duration > 0) (player.bufferedPosition.toFloat() / duration + more).coerceIn(0f, 1f) else 0f
            delay(LOADED_CHECK_MS)
        }
    }

    val small = smallWindow(showPause, videoSize.width, videoSize.height)
    LaunchedEffect(small) { if (small) { showTracks = false; controlsVisible = false } }

    /** Pas des miniatures de cette vidéo. */
    val sceneStep = if (scenes != null) SCENE_STEP_MS else PREVIEW_STEP_MS

    // La scène visée n'est cherchée dans la vidéo qu'une fois celle-ci réduite à l'écran.
    LaunchedEffect(videoPreview, videoPlace != null) {
        videoReduced = false
        if (!videoPreview || videoPlace == null) return@LaunchedEffect
        repeat(3) { withFrameNanos { } }
        videoReduced = true
    }
    LaunchedEffect(videoReduced, scrubMs) { if (videoReduced && scrubbing) scrubMs?.let { player.seekTo(it) } }

    /** Laisse voir la scène visée avant d'y aller, même si elle a tardé à s'afficher. */
    suspend fun waitForScene() {
        val target = scrubMs ?: return
        if (videoPreview) {
            withTimeoutOrNull(SCENE_WAIT_MS) { while (!videoReduced || player.playbackState == Player.STATE_BUFFERING) delay(30) }
        } else {
            val seen = withTimeoutOrNull(SCENE_WAIT_MS) {
                while (previewAt != target / sceneStep * sceneStep) {
                    if (scenes == null && serverPicture(0) == null || scenes?.failed == true) return@withTimeoutOrNull false
                    delay(30)
                }
                true
            }
            if (seen == true) delay(SCENE_SEEN_MS - (SystemClock.elapsedRealtime() - previewSince))
        }
    }

    // Fin de l'avance : la position visée s'efface un instant après, et une touche perdue ne laisse rien en suspens.
    LaunchedEffect(scrubbing, scrubMs, seekHeld) {
        if (scrubMs == null) return@LaunchedEffect
        if (!scrubbing) {
            if (videoPreview) withTimeoutOrNull(SCENE_WAIT_MS) { while (player.playbackState == Player.STATE_BUFFERING) delay(30) }
            else delay(if (settles) SETTLED_LINGER_MS else SCRUB_LINGER_MS)
            videoPreview = false
            scrubMs = null
            return@LaunchedEffect
        }
        if (isPhone) return@LaunchedEffect
        delay(if (seekHeld) HOLD_LOST_MS else SETTLE_MS)
        if (settles) waitForScene()
        endScrub()
    }

    // Images de la vidéo pendant l'avance, une à la fois : la suivante est demandée quand la précédente est là.
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    val scrubActive = scrubMs != null
    LaunchedEffect(current.ratingKey, scrubActive) {
        preview = null
        previewAt = -1L
        while (scrubActive) {
            val at = (scrubMs ?: break) / sceneStep * sceneStep
            if (at != previewAt) {
                if (scenes != null) {
                    scenes.at(at)?.let { preview = it.asImageBitmap() }
                    if (scenes.failed) { preview = null; break }
                } else {
                    val url = serverPicture(at) ?: break
                    preview = context.imageLoader.execute(ImageRequest.Builder(context).data(url).build()).drawable?.toBitmap()?.asImageBitmap() ?: break
                }
                previewSince = SystemClock.elapsedRealtime()
                previewAt = at
            }
            delay(60)
        }
    }

    // Décor derrière la vidéo réduite, chargé d'avance : sinon elle apparaîtrait d'abord sur fond noir.
    val backdrop = remember(current.ratingKey) {
        ImageRequest.Builder(context).data(PlexClient.imageUrl(settings, current.backdropPath, 640, 360)).size(640, 360).build()
    }
    LaunchedEffect(backdrop, isPlaying) {
        if (!settles || !isPlaying) return@LaunchedEffect
        delay(SCENE_WARMUP_MS)
        if (scrubsInPicture()) context.imageLoader.execute(backdrop)
    }

    // Première miniature faite d'avance, une fois la lecture lancée : ouvrir le fichier est le plus long.
    LaunchedEffect(scenes, isPlaying) {
        if (scenes == null || scenes.works || !isPlaying) return@LaunchedEffect
        delay(SCENE_WARMUP_MS)
        scenes.at(player.currentPosition / SCENE_STEP_MS * SCENE_STEP_MS)
    }

    // Sous-titres décalés : la vidéo est relue sur place pour qu'ils se recalent tout de suite, une fois le choix posé.
    LaunchedEffect(subtitleDelayMs) {
        if (renderers.delayMs == subtitleDelayMs) return@LaunchedEffect
        delay(400)
        renderers.delayMs = subtitleDelayMs
        player.seekTo(player.currentPosition)
    }

    // Les options du son s'entendent tout de suite. Pour la première activée et la dernière coupée, la piste est rouverte :
    // le son passe alors de la télé à Homing, ou l'inverse.
    LaunchedEffect(settings.clearVoices, settings.nightSound) {
        val before = sound.active
        sound.clearVoices = settings.clearVoices
        sound.night = settings.nightSound
        if (sound.active == before) return@LaunchedEffect
        fun audioOff(off: Boolean) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, off).build()
        }
        audioOff(true)
        try { delay(SOUND_SWITCH_MS) } finally { audioOff(false) }
    }

    // Épisode suivant (même saison, sinon première de la saison suivante), recalculé à chaque changement.
    LaunchedEffect(current.ratingKey) {
        advancing = false
        autoplayCancelled = false
        upNextVisible = false
        introSkipped = false
        speechEnd = null
        unmarkedShow = null
        marking = null
        // L'épisode en cours passe en dernier, même déjà joué : c'est lui qu'il ne faut pas relancer.
        played -= current.ratingKey
        played += current.ratingKey
        val showKey = current.grandparentRatingKey
        nextEp = if (current.type != "episode") null
        else runCatching { if (shuffle && showKey != null) app.plex.randomEpisode(showKey, played) else app.plex.nextEpisode(current) }.getOrNull()
        // Tous passés : un nouveau tour commence.
        if (nextEp?.ratingKey in played) { played.clear(); played += current.ratingKey }
    }

    // Génériques que Plex n'a pas repérés, demandés à part : la lecture ne les attend pas.
    LaunchedEffect(current.ratingKey) {
        val episode = current
        val duration = episode.duration ?: 0L
        val showKey = episode.grandparentRatingKey
        if (episode.type != "episode" || showKey == null || duration <= 0 || episode.knowsCredits(duration)) return@LaunchedEffect
        val (show, found) = runCatching { app.plex.metadata(showKey).let { it to app.introDb.markers(episode, it, duration) } }
            .reported("Lecteur · génériques en ligne").getOrNull() ?: return@LaunchedEffect
        if (current.ratingKey != episode.ratingKey) return@LaunchedEffect
        current = current.withMarkers(found, duration)
        // Base muette, et non en panne : c'est le moment où un relevé sert.
        if (settings.introDbKey.isNotBlank() && current.introMarker == null && duration in INTRO_FILE_MS && app.introDb.knows(episode, show)) unmarkedShow = show
    }

    // Suivi de la position + auto-skip du générique quand l'épisode arrive par enchaînement. Chaque nouvelle position
    // redessine l'écran du lecteur : contrôles cachés, elle n'est notée que toutes les 5 s, ou quand un générique à
    // passer commence ou finit. Rien ne tourne quand l'app n'est plus à l'écran.
    WhileVisibleEffect(current.ratingKey) {
        while (true) {
            delay(500)
            if (scrubbing) continue
            val pos = player.currentPosition
            val shown = controlsVisible || marking != null || showFacts
            if (shown || kotlin.math.abs(pos - positionMs) >= HIDDEN_POSITION_MS ||
                current.skippableAt(pos, durationMs) != current.skippableAt(positionMs, durationMs)
            ) positionMs = pos
            if (durationMs <= 0) durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            if (autoSkipIntro && !introSkipped) {
                val intro = current.introMarker
                if (intro != null && pos >= intro.start && pos < intro.end - 500) {
                    player.seekTo(intro.end)
                    positionMs = intro.end
                    introSkipped = true
                }
            }
        }
    }

    // App quittée (bouton Accueil, autre app lancée, mise en veille) : la lecture se met en pause, comme
    // sur toute app de salon, et Plex reçoit tout de suite la position. Au retour, on reprend en pause.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (player.isPlaying || player.playWhenReady) {
            player.pause()
            // Au retour, les contrôles sont affichés : on voit tout de suite que la lecture est en pause.
            controlsVisible = true
            lastInteraction = System.currentTimeMillis()
            val duration = player.duration.takeIf { it != C.TIME_UNSET }
            if (duration != null) {
                val position = player.currentPosition
                val playing = current
                app.scope.launch {
                    runCatching { app.plex.reportTimeline(playing, "paused", position, duration) }.reported("Lecteur · Plex reportTimeline")
                }
            }
        }
    }

    // Report périodique de la position à Plex (reprise multi-appareils), tant que l'écran est visible.
    WhileVisibleEffect(current.ratingKey) {
        while (true) {
            delay(10_000)
            val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: continue
            if (scrubbing || stillThere) continue
            val state = if (player.isPlaying) "playing" else "paused"
            runCatching { app.plex.reportTimeline(current, state, player.currentPosition, duration) }.reported("Lecteur · Plex reportTimeline")
        }
    }

    // Masquage auto des contrôles après inactivité (pas pendant la carte « À suivre »).
    LaunchedEffect(controlsVisible, lastInteraction, isPlaying, upNextVisible, scrubbing) {
        if (controlsVisible && isPlaying && (!upNextVisible || countdown == null) && !scrubbing) {
            delay(3500)
            if (System.currentTimeMillis() - lastInteraction >= 3400 && player.isPlaying) controlsVisible = false
        }
    }

    // Fin des dialogues, lue une fois la lecture bien lancée.
    LaunchedEffect(current.ratingKey, nextEp, durationMs > 0) {
        if (nextEp == null || durationMs <= 0 || current.finalCreditsStart(durationMs) != null) return@LaunchedEffect
        val url = PlexClient.directPlayUrl(settings, current) ?: return@LaunchedEffect
        delay(SPEECH_END_DELAY_MS)
        speechEnd = runCatching { app.speechEnd(url, durationMs) }.reported("Lecteur · fin des dialogues").getOrNull()
    }

    // Fin de l'épisode : carte « Prochain épisode », décompte, puis enchaînement. Générique connu : tout part de lui.
    // Estimé après la dernière réplique : la carte se montre un moment sans décompte, puis revient dans les dernières
    // secondes, pour ne couper aucune scène. En pause, le décompte attend aussi.
    // Carte cachée, un relevé par seconde suffit ; affichée, le décompte suit au quart de seconde.
    WhileVisibleEffect(current.ratingKey, nextEp) {
        val following = nextEp ?: return@WhileVisibleEffect
        var shownAt = -1L
        while (true) {
            delay(if (upNextVisible) 250 else 1000)
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: continue
            val pos = player.currentPosition
            val leavesAt = current.upNextStart(dur)
            val suggested = current.finalCreditsStart(dur) == null && speechEnd?.let { pos in it until it + SUGGESTION_MS } == true
            if (autoplayCancelled || scrubMs != null || (pos < leavesAt && !suggested)) {
                upNextVisible = false
                shownAt = -1L
                continue
            }
            if (pos < leavesAt) {
                upNextVisible = true
                countdown = null
                shownAt = -1L
                continue
            }
            if (shownAt !in 0..pos) shownAt = pos
            val left = minOf(shownAt + UP_NEXT_MS, dur) - pos
            upNextVisible = true
            countdown = (left / 1000L).toInt().coerceAtLeast(0)
            if (left <= 800) { follow(following); return@WhileVisibleEffect }
        }
    }

    // Efface le retour visuel du double-tap peu après la dernière tape.
    LaunchedEffect(seekSide, seekAmount) {
        if (seekSide != 0) { delay(650); seekSide = 0; seekAmount = 0 }
    }

    // Générique à passer : celui du début, ou celui de fin quand une scène vient après.
    val skippable = current.skippableAt(positionMs, durationMs)?.takeUnless { introSkipped && it === current.introMarker }
    val showSkip = skippable != null && !small && !stillThere && marking == null

    // Simple proposition, la carte laisse la télécommande à la vidéo et cède la place aux commandes. Au décompte, elle passe devant.
    val countingDown = upNextVisible && countdown != null
    val showCard = upNextVisible && !showTracks && !small && (countingDown || cardFocused || !controlsVisible)
    fun closeCard() {
        if (countingDown) autoplayCancelled = true else speechEnd = null
        upNextVisible = false
        runCatching { surfaceFocus.requestFocus() }
    }

    fun closeMarking() {
        marking = null
        touch()
        runCatching { surfaceFocus.requestFocus() }
    }

    fun sendMarking(mark: IntroMarking, intro: PlexMarker) {
        val show = unmarkedShow ?: return
        val episode = current
        val length = durationNow()
        marking = mark.copy(sending = true, failure = null)
        // Dans l'app et non l'écran : une fois demandé, l'envoi aboutit même si on quitte la vidéo.
        app.scope.launch(Dispatchers.Main) {
            val sent = runCatching { app.introDb.submit(settings.introDbKey, episode, show, intro, length) }.reported("Lecteur · envoi du générique")
            if (current.ratingKey != episode.ratingKey) return@launch
            if (sent.isSuccess) {
                // Il sert déjà ici, sans attendre que la base le valide.
                current = current.withMarkers(listOf(intro), length)
                unmarkedShow = null
            }
            // Quitté pendant l'envoi : un merci serait de trop, mais un échec rouvre le relevé, pour qu'il ne soit pas perdu.
            if (marking != null || sent.isFailure) marking = mark.copy(sending = false, sent = sent.isSuccess, failure = sent.exceptionOrNull()?.let(::introRefusal))
        }
    }

    // Priorité du focus télécommande : carte « À suivre » > bouton générique > surface du lecteur.
    fun restFocus() {
        runCatching {
            when {
                countingDown -> playNowFocus.requestFocus()
                showSkip -> skipFocus.requestFocus()
                else -> surfaceFocus.requestFocus()
            }
        }
    }
    // Sans déranger qui choisit une piste, ou se sert des contrôles.
    LaunchedEffect(upNextVisible, countingDown, showSkip, showTracks, stillThere) {
        if (!showTracks && !stillThere && (countingDown || !(controlsFocused || cardFocused && upNextVisible))) restFocus()
    }
    LaunchedEffect(controlsVisible) { if (!controlsVisible && controlsFocused && !stillThere) restFocus() }
    BackHandler(enabled = showFacts) { showFacts = false }
    BackHandler(enabled = !isPhone && controlsFocused) { restFocus() }
    BackHandler(enabled = showCard) { closeCard() }
    // Aussi juste après l'arrivée : un Retour un peu tardif annule l'avance au lieu de quitter la vidéo.
    BackHandler(enabled = !isPhone && scrubMs != null && (scrubbing || settles)) { cancelScrub() }

    /** Touches de lecture de la télécommande, d'un clavier ou d'un casque, où que soit la sélection. */
    fun onMediaKey(ev: KeyEvent): Boolean {
        // Pendant le relevé d'un générique, la vidéo se place par petits sauts, sans miniature.
        if (marking != null && (ev.key == Key.MediaFastForward || ev.key == Key.MediaRewind)) {
            if (ev.type == KeyEventType.KeyDown) seekBy(if (ev.key == Key.MediaRewind) -SEEK_STEP_MS else SEEK_STEP_MS)
            return true
        }
        if (stillThere && (ev.key == Key.MediaFastForward || ev.key == Key.MediaRewind || ev.key == Key.MediaPrevious)) return true
        if (ev.key == Key.MediaFastForward) return onSeekKey(ev, 1)
        if (ev.key == Key.MediaRewind) return onSeekKey(ev, -1)
        val action: () -> Unit = when (ev.key) {
            Key.MediaPlayPause, Key.HeadsetHook -> ({ togglePlay() })
            Key.MediaPlay -> ({ player.play(); touch() })
            Key.MediaPause, Key.MediaStop -> ({ player.pause(); touch() })
            Key.MediaNext -> ({ nextEp?.let { advance(it) } })
            Key.MediaPrevious -> ({ player.seekTo(0); positionMs = 0; touch() })
            else -> return false
        }
        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) action()
        return true
    }

    var toControls by remember { mutableStateOf<Job?>(null) }

    /** Touches de la télécommande sur la vidéo elle-même (et sur le bouton du générique, sauf OK). */
    fun onSurfaceKey(ev: KeyEvent, withOk: Boolean = true): Boolean {
        // Feuille des pistes tout juste ouverte, pas encore sélectionnée : un appui rapide ne doit pas agir derrière elle.
        if (showTracks) return ev.key != Key.Back
        if (ev.key == Key.DirectionLeft) return onSeekKey(ev, -1)
        if (ev.key == Key.DirectionRight) return onSeekKey(ev, 1)
        if (ev.type != KeyEventType.KeyDown) return false
        when (ev.key) {
            // Pendant une avance, OK y va tout de suite.
            Key.DirectionCenter, Key.Enter, Key.Spacebar -> if (!withOk) return false else if (scrubbing) endScrub() else togglePlay()
            Key.DirectionUp -> { if (tracks.hasAudioOrText()) { toControls?.cancel(); showTracks = true }; touch() }
            // Descendre sur la carte ou les contrôles ; Retour, ou leur disparition, ramène à la vidéo.
            Key.DirectionDown -> if (showCard) runCatching { playNowFocus.requestFocus() } else { touch(); toControls = scope.launch { controlsFocus.requestWhenReady() } }
            else -> return false
        }
        return true
    }

    // La carte de fin prend la place des commandes ; la petite fenêtre n'a que la vidéo.
    val commands = controlsVisible && !showCard && !small && !stillThere && marking == null
    // Les sous-titres montent au-dessus des commandes, et ne redescendent qu'une fois qu'elles ont disparu. Téléphone
    // debout, l'image est loin des commandes.
    val raise = if (!commands) 0f else if (!isPhone) 0.36f else if (LocalConfiguration.current.run { screenWidthDp > screenHeightDp }) 0.32f else 0f
    var subtitleRaise by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(raise) {
        if (raise < subtitleRaise) delay(350)
        subtitleRaise = raise
    }
    HideSystemBars()
    var showCast by remember { mutableStateOf(false) }
    if (showCast) app.cast?.let { CastPicker(it) { showCast = false } }
    // Barre disparue sous le doigt (petite fenêtre) : l'avance s'arrête là, sinon la vidéo resterait figée.
    LaunchedEffect(commands) { if (!commands) endScrub() }
    val logo by produceState(app.knownRailLogo(current), current.ratingKey) { value = runCatching { app.railTitleLogo(current) }.getOrNull() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Les contrôles restent affichés tant que la télécommande sert.
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) { lastInteraction = System.currentTimeMillis(); gesture() }
                onMediaKey(it)
            }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); gesture() } } },
    ) {
        // Laissé un instant de plus : la vidéo ne retrouve sa taille à l'écran qu'après la disparition du décor.
        var showBackdrop by remember { mutableStateOf(false) }
        LaunchedEffect(videoPreview) {
            if (!videoPreview) delay(BACKDROP_LINGER_MS)
            showBackdrop = videoPreview
        }
        if (videoPreview || showBackdrop) {
            AsyncImage(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.35f)
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                }
            },
            update = {
                // Personne ne répond à « Toujours là ? » : la télé peut se mettre en veille.
                it.keepScreenOn = !stillThere
                it.showSubtitles(settings.subtitleLook, raised = if (videoPreview) 0f else subtitleRaise)
                it.shrinkTo(videoPlace?.takeIf { videoPreview })
            },
        )

        // Couche de gestes tactiles : simple tape = afficher/masquer, double-tape gauche/droite = ∓10 s.
        // Elle porte aussi le focus de la vidéo, à côté des boutons et non autour : autour, elle prendrait leurs touches.
        Box(
            Modifier.fillMaxSize().focusRequester(surfaceFocus).onKeyEvent { onSurfaceKey(it) }.focusable().pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (controlsVisible) controlsVisible = false else touch() },
                    onDoubleTap = { offset ->
                        val w = size.width
                        when {
                            offset.x < w * 0.35f -> { seekBy(-SEEK_STEP_MS); seekAmount = if (seekSide == -1) seekAmount + 10 else 10; seekSide = -1 }
                            offset.x > w * 0.65f -> { seekBy(SEEK_STEP_MS); seekAmount = if (seekSide == 1) seekAmount + 10 else 10; seekSide = 1 }
                            else -> togglePlay()
                        }
                        touch()
                    },
                )
            },
        )

        SeekFeedback(seekSide, seekAmount)

        // Commandes affichées, le cercle entoure leur bouton lecture, qui n'est pas au centre de l'écran.
        if (showSpinner && !commands) {
            WaitingRing(Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(
            visible = commands,
            modifier = Modifier.onFocusChanged { controlsFocused = it.hasFocus }
                // Haut quitte les boutons pour la vidéo, où Gauche et Droite déplacent la barre.
                .onPreviewKeyEvent { ev ->
                    if (isPhone || ev.key != Key.DirectionUp) return@onPreviewKeyEvent false
                    if (ev.type == KeyEventType.KeyDown) restFocus()
                    true
                },
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlayerControls(
                PlayerStatus(playerTitle(current), playerSubtitle(current), logo, showPause, showSpinner && !scrubbing, positionMs, scrubMs, durationMs, loaded, preview, videoPreview = videoPreview, factsShown = showFacts),
                PlayerActions(
                    onBack = onExit,
                    onToggle = { togglePlay() },
                    onRestart = { player.seekTo(0); positionMs = 0; touch() },
                    onSeekBack = { step(-1) },
                    onSeekForward = { step(1) },
                    onScrub = { scrubTo(it, moving = true) },
                    onScrubEnd = { endScrub() },
                    onTracks = if (tracks.hasAudioOrText()) ({ showTracks = true; touch() }) else null,
                    onNext = nextEp?.let { next -> { advance(next) } },
                    onMarkIntro = if (unmarkedShow != null && !showPause && positionMs <= INTRO_OFFER_MS) ({ scrubMs = null; marking = IntroMarking() }) else null,
                    onFacts = { showFacts = !showFacts; touch() },
                    onVideoPlace = { videoPlace = it },
                    onCast = if (app.cast != null) ({ showCast = true; touch() }) else null,
                ),
                playFocus = controlsFocus,
                barFocused = !controlsFocused,
            )
        }

        if (showFacts && !small && !stillThere && !videoPreview) {
            val facts by produceState(emptyList<PlaybackFact>(), current.ratingKey, transcoding) {
                while (true) { value = playbackFacts(current, transcoding, player.playing(sound)); delay(FACTS_MS) }
            }
            PlaybackFacts(facts, Modifier.align(Alignment.TopEnd))
        }

        if (showTracks) {
            fun closeTracks() { showTracks = false; touch(); restFocus() }
            BackHandler(enabled = true) { closeTracks() }
            fun pickAudioTrack(group: Tracks.Group, index: Int) {
                val picked = group.toTrack(index)
                keepChoice(choice.copy(audio = picked.toPref()))
                applyOverride(player, group, index)
                // Passer en VO amène les sous-titres français, sauf si l'utilisateur les a déjà réglés.
                if (!choice.hasTextChoice) tracks?.let { applyText(player, it, picked, settings, choice) }
            }
            fun pickTextTrack(group: Tracks.Group?, index: Int) {
                if (group == null) {
                    keepChoice(choice.copy(text = null, textOff = true))
                    disableType(player, C.TRACK_TYPE_TEXT)
                } else {
                    keepChoice(choice.copy(text = group.toTrack(index).toPref(), textOff = false))
                    applyOverride(player, group, index)
                }
            }
            fun lines(type: Int, onPick: (Tracks.Group, Int) -> Unit) = tracks?.ofType(type).orEmpty().map { (group, index) ->
                TrackLine(trackLabel(group.getTrackFormat(index).language, group.getTrackFormat(index).label), group.isTrackSelected(index)) { onPick(group, index) }
            }
            TrackSheet(
                audio = lines(C.TRACK_TYPE_AUDIO, ::pickAudioTrack),
                text = lines(C.TRACK_TYPE_TEXT, ::pickTextTrack),
                onNoText = { pickTextTrack(null, 0) },
                subtitleDelayMs = subtitleDelayMs,
                onSubtitleDelay = { subtitleDelayMs = it.coerceIn(-SUBTITLE_MAX_MS, SUBTITLE_MAX_MS) },
                sound = listOf(
                    TrackLine("Voix plus claires", settings.clearVoices) { scope.launch { app.settings.update { it.copy(clearVoices = !it.clearVoices) } } },
                    TrackLine("Mode nuit", settings.nightSound) { scope.launch { app.settings.update { it.copy(nightSound = !it.nightSound) } } },
                ),
                onClose = { closeTracks() },
            )
        }

        // La feuille de choix ouverte passe devant : le bouton et la carte attendent sa fermeture.
        if (showSkip && skippable != null && !showTracks && !showCard) {
            // Au-dessus des commandes quand elles sont là.
            Box(Modifier.fillMaxSize().padding(start = 36.dp, top = 36.dp, end = 36.dp, bottom = if (!commands) 36.dp else if (isPhone) 116.dp else 168.dp), contentAlignment = Alignment.BottomEnd) {
                PillButton(
                    "Passer le générique",
                    {
                        player.seekTo(skippable.end)
                        positionMs = skippable.end
                        if (skippable === current.introMarker) introSkipped = true
                        runCatching { surfaceFocus.requestFocus() }
                    },
                    Modifier.focusRequester(skipFocus).onKeyEvent { onSurfaceKey(it, withOk = false) },
                    icon = Icons.Default.Forward10,
                )
            }
        }

        marking?.takeIf { !small }?.let { mark ->
            IntroMarkingPanel(
                mark, positionMs, isPlaying = showPause,
                onStep = { seekBy(it); marking = mark.copy(failure = null) },
                onToggle = { if (showPause) player.pause() else player.play() },
                onMark = { marking = mark.at(player.currentPosition) },
                onRestart = { mark.startMs?.let { player.seekTo(it); positionMs = it }; marking = IntroMarking() },
                onSend = { sendMarking(mark, it) },
                onClose = { closeMarking() },
            )
        }

        val next = nextEp
        if (stillThere && next != null) {
            BackHandler(enabled = true) { onExit() }
            StillThere(
                next = listOfNotNull(next.grandparentTitle, nextEpisodeTag(next), next.title).filter { it.isNotBlank() }.joinToString("  ·  "),
                small = small,
                onContinue = { gesture(); advance(next) },
                onStop = onExit,
            )
        }
        if (showCard && next != null) {
            UpNextCard(
                title = next.title,
                tag = nextEpisodeTag(next),
                image = PlexClient.imageUrl(settings, next.thumb, 640, 360),
                secondsLeft = countdown,
                totalSeconds = (UP_NEXT_MS / 1000).toInt(),
                playNowFocus = playNowFocus,
                onPlayNow = { advance(next) },
                onCancel = { closeCard() },
                hint = !isPhone && !countingDown && !cardFocused,
                modifier = Modifier.onFocusChanged { cardFocused = it.hasFocus },
            )
        }
    }
}

/** Apparence des sous-titres, et leur hauteur : [raised] les remonte au-dessus des commandes. */
@OptIn(UnstableApi::class)
private fun PlayerView.showSubtitles(look: SubtitleLook, raised: Float) {
    val view = subtitleView ?: return
    view.applyLook(look)
    view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * look.size.scale)
    view.setBottomPaddingFraction(maxOf(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION, raised))
}

private val VIDEO_SOUND = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

/** Pas entre deux vignettes demandées au serveur pendant une avance. */
private const val PREVIEW_STEP_MS = 2_000L

/** Pas entre deux miniatures tirées du fichier : ses images clés sont souvent plus espacées encore. */
private const val SCENE_STEP_MS = 5_000L

/** Temps laissé à la lecture pour se remplir avant de préparer les miniatures. */
private const val SCENE_WARMUP_MS = 4_000L

/** Réduit l'image à [place], ou lui rend tout l'écran. Par échelle et non par taille : changer celle de la surface la ferait clignoter. */
private fun PlayerView.shrinkTo(place: Rect?) {
    val target = place?.takeIf { width > 0 && height > 0 }
    pivotX = 0f
    pivotY = 0f
    scaleX = target?.let { it.width / width } ?: 1f
    scaleY = target?.let { it.height / height } ?: 1f
    translationX = target?.left ?: 0f
    translationY = target?.top ?: 0f
}


/** Temps laissé à la lecture avant de chercher la fin des dialogues. */
private const val SPEECH_END_DELAY_MS = 8_000L

/** Gros rond translucide côté tapé, avec le cumul de secondes (« 10 s », « 20 s »…). */
@Composable
private fun SeekFeedback(side: Int, amount: Int) {
    if (side == 0) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (side < 0) Arrangement.Start else Arrangement.End) {
            Box(
                Modifier.padding(horizontal = 48.dp).size(120.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        if (side < 0) Icons.Default.Replay10 else Icons.Default.Forward10,
                        contentDescription = null, tint = Palette.Text, modifier = Modifier.size(40.dp),
                    )
                    Text("$amount s", style = MaterialTheme.typography.labelLarge, color = Palette.Text)
                }
            }
        }
    }
}

// --- Pistes audio / sous-titres ---

/** Vrai s'il y a de quoi choisir : plus d'une piste audio, ou au moins un sous-titre. */
private fun Tracks?.hasAudioOrText(): Boolean {
    val groups = this?.groups ?: return false
    val audio = groups.count { it.type == C.TRACK_TYPE_AUDIO }
    val text = groups.count { it.type == C.TRACK_TYPE_TEXT }
    return audio > 1 || text > 0
}

private fun applyOverride(player: ExoPlayer, group: Tracks.Group, trackIndex: Int) {
    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        .setTrackTypeDisabled(group.type, false)
        .build()
}

private fun disableType(player: ExoPlayer, type: Int) {
    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .clearOverridesOfType(type)
        .setTrackTypeDisabled(type, true)
        .build()
}

private fun Tracks.Group.toTrack(index: Int): MediaTrack = getTrackFormat(index).let {
    MediaTrack(it.language, it.label, it.selectionFlags and C.SELECTION_FLAG_FORCED != 0, isTrackSelected(index), isTrackSupported(index))
}

private fun Tracks.ofType(type: Int): List<Pair<Tracks.Group, Int>> =
    groups.filter { it.type == type }.flatMap { group -> List(group.length) { group to it } }

/** Nouveau fichier : plus aucun choix de piste, et pas de sous-titres tant que [applyLanguages] n'a pas décidé. */
private fun resetTracks(player: ExoPlayer, settings: AppSettings, choice: TrackChoice) {
    val languages = listOfNotNull(choice.audio?.language, "fr".takeIf { settings.frenchAudio }).distinct()
    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .clearOverrides()
        .setPreferredAudioLanguages(*languages.toTypedArray())
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        .build()
}

/** Applique le réglage « Langue des vidéos », ou ce qui a été choisi à la main. */
private fun applyLanguages(player: ExoPlayer, tracks: Tracks, settings: AppSettings, choice: TrackChoice) {
    val audios = tracks.ofType(C.TRACK_TYPE_AUDIO)
    val described = audios.map { (group, index) -> group.toTrack(index) }
    val picked = pickAudio(described, settings.frenchAudio, choice)
    if (picked != null && !described[picked].selected) applyOverride(player, audios[picked].first, audios[picked].second)
    applyText(player, tracks, described.getOrNull(picked ?: described.indexOfFirst { it.selected }), settings, choice)
}

private fun applyText(player: ExoPlayer, tracks: Tracks, audio: MediaTrack?, settings: AppSettings, choice: TrackChoice) {
    val texts = tracks.ofType(C.TRACK_TYPE_TEXT)
    val picked = pickText(texts.map { (group, index) -> group.toTrack(index) }, audio, settings.subtitleMode, choice)
    if (picked == null) disableType(player, C.TRACK_TYPE_TEXT) else applyOverride(player, texts[picked].first, texts[picked].second)
}

/** Libellé lisible d'une piste : langue en français, complétée du label du flux s'il apporte autre chose. */
internal fun trackLabel(language: String?, name: String?): String {
    val lang = language?.takeIf { it.isNotBlank() && it != "und" }?.let { code ->
        java.util.Locale(code).getDisplayLanguage(java.util.Locale.FRENCH)
            .replaceFirstChar { it.uppercase() }
            .takeIf { it.isNotBlank() }
    }
    val label = name?.takeIf { it.isNotBlank() }
    return when {
        label != null && lang != null && !label.contains(lang, ignoreCase = true) -> "$lang · $label"
        else -> label ?: lang ?: "Piste"
    }
}

internal val ARROWS = setOf(FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right)

/** Une piste proposée au choix. */
internal class TrackLine(val label: String, val selected: Boolean, val onPick: () -> Unit)

/** Feuille latérale de choix des pistes audio et des sous-titres, façon lecteur TV. Sans [onSubtitleDelay], pas de décalage. */
@Composable
internal fun TrackSheet(
    audio: List<TrackLine>,
    text: List<TrackLine>,
    onNoText: () -> Unit,
    onClose: () -> Unit,
    subtitleDelayMs: Long = 0,
    onSubtitleDelay: ((Long) -> Unit)? = null,
    sound: List<TrackLine> = emptyList(),
) {
    val textDisabled = text.none { it.selected }
    val firstRow = remember { FocusRequester() }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            // Retour ferme du premier coup : sans cela, le premier appui ne ferait qu'enlever la sélection.
            .onKeyEvent { ev ->
                if (ev.key != Key.Back) return@onKeyEvent false
                if (ev.type == KeyEventType.KeyUp) onClose()
                true
            }
            // La sélection ne sort pas de la feuille vers les contrôles du dessous : Retour la ferme.
            .focusProperties { onExit = { if (requestedFocusDirection in ARROWS) cancelFocusChange() } }
            .focusGroup()
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            Modifier.fillMaxHeight().widthIn(max = 440.dp)
                .background(Palette.Surface.copy(alpha = 0.98f))
                .padding(horizontal = 24.dp, vertical = 28.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Audio et sous-titres", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            Spacer(Modifier.height(10.dp))
            if (audio.isNotEmpty()) {
                TrackSectionTitle("Audio")
                audio.forEachIndexed { i, line ->
                    TrackRow(line.label, line.selected, if (i == 0) Modifier.focusRequester(firstRow) else Modifier, line.onPick)
                }
                Spacer(Modifier.height(14.dp))
                if (sound.isNotEmpty()) {
                    TrackSectionTitle("Son")
                    sound.forEach { TrackRow(it.label, it.selected, Modifier, it.onPick) }
                    Spacer(Modifier.height(14.dp))
                }
            }
            TrackSectionTitle("Sous-titres")
            TrackRow("Désactivés", textDisabled, if (audio.isEmpty()) Modifier.focusRequester(firstRow) else Modifier, onNoText)
            text.forEach { TrackRow(it.label, it.selected, Modifier, it.onPick) }
            if (!textDisabled && onSubtitleDelay != null) {
                Spacer(Modifier.height(14.dp))
                TrackSectionTitle("Décalage des sous-titres")
                Text(subtitleDelayLabel(subtitleDelayMs), Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyLarge, color = Palette.Text)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Plus tôt", { onSubtitleDelay(subtitleDelayMs - SUBTITLE_STEP_MS) })
                    PillButton("Plus tard", { onSubtitleDelay(subtitleDelayMs + SUBTITLE_STEP_MS) })
                }
            }
        }
    }
    LaunchedEffect(Unit) { firstRow.requestWhenReady() }
}

/** « Affichés 0,75 s plus tard ». */
internal fun subtitleDelayLabel(delayMs: Long): String {
    if (delayMs == 0L) return "Aucun"
    val seconds = "%.2f".format(java.util.Locale.FRENCH, kotlin.math.abs(delayMs) / 1000f).trimEnd('0').trimEnd(',')
    return "Affichés $seconds s plus ${if (delayMs > 0) "tard" else "tôt"}"
}

@Composable
private fun TrackSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.Muted, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
private fun TrackRow(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), focusedScale = 1.02f) { focused ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (focused) Palette.Focus else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = if (focused) Palette.OnFocus else Palette.Beacon,
                modifier = Modifier.size(20.dp).alpha(if (selected) 1f else 0f),
            )
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused) Palette.OnFocus else Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun playerTitle(item: PlexItem): String = if (item.type == "episode") item.grandparentTitle ?: item.title else item.title

private fun playerSubtitle(item: PlexItem): String? = when (item.type) {
    "episode" -> item.subtitle.takeIf { it.isNotBlank() }
    else -> item.year?.toString()
}

private fun nextEpisodeTag(ep: PlexItem): String? =
    if (ep.parentIndex != null && ep.index != null) "S${ep.parentIndex} · E${ep.index}" else null
