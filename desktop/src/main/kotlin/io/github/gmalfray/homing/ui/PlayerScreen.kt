package io.github.gmalfray.homing.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.INTRO_FILE_MS
import io.github.gmalfray.homing.data.playback.SEEK_STEP_MS
import io.github.gmalfray.homing.data.playback.SUGGESTION_MS
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.UP_NEXT_MS
import io.github.gmalfray.homing.data.playback.asksStillThere
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.pickAudio
import io.github.gmalfray.homing.data.playback.knowsCredits
import io.github.gmalfray.homing.data.playback.pickText
import io.github.gmalfray.homing.data.playback.seriesKey
import io.github.gmalfray.homing.data.playback.skippableAt
import io.github.gmalfray.homing.data.playback.upNextStart
import io.github.gmalfray.homing.data.playback.withMarkers
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.reported
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.PlaybackErrorCode
import org.openani.mediamp.PlaybackException
import org.openani.mediamp.mpv.compose.MpvMediampPlayerSurface
import org.openani.mediamp.playUri

/** Commandes cachées après ce temps sans bouger la souris. */
private const val HIDE_MS = 3_000L
private const val VOLUME_STEP = 5

/** Lecteur de l'ordinateur. Mêmes règles que celui d'Android pour les langues, l'enchaînement et la reprise. */
@Composable
fun PlayerScreen(settings: AppSettings, ratingKey: String, resume: Boolean, shuffle: Boolean = false, onExit: () -> Unit) {
    val app = LocalApp.current
    var item by remember { mutableStateOf<PlexItem?>(null) }
    var choice by remember { mutableStateOf(TrackChoice()) }
    var failure by remember { mutableStateOf<PlayerFailure?>(null) }
    // Position où reprendre après une coupure ; null à la première lecture.
    var startAt by remember { mutableStateOf<Long?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(ratingKey, attempt) {
        if (item != null) return@LaunchedEffect
        runCatching { app.plex.metadata(ratingKey) }.reported("Lecteur · Plex metadata").onSuccess { loaded ->
            // Lu avant de démarrer : la bonne langue s'entend dès la première seconde.
            loaded.seriesKey(settings)?.let { key -> choice = runCatching { app.seriesTracks.get(key) }.reported("Lecteur · choix de la série").getOrDefault(TrackChoice()) }
            item = loaded.withVersion(runCatching { app.versions.chosen(settings, ratingKey).first() }.reported("Lecteur · version choisie").getOrNull())
        }.onFailure { failure = PlayerFailure(it.readable(), null, null, retryAlone = true) }
    }
    OnBack(onExit)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val loaded = item
        val failed = failure
        when {
            failed != null -> PlayerFailureMessage(
                failed,
                onRetry = {
                    failed.item?.let { item = it }
                    startAt = failed.positionMs
                    failure = null
                    attempt++
                },
                onExit = onExit,
            )
            loaded == null -> CenterMessage("Préparation de la lecture", loading = true)
            else -> Playback(settings, loaded, choice, { choice = it }, resume, shuffle, startAt, onExit) { failure = it }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Playback(
    settings: AppSettings,
    item0: PlexItem,
    choice0: TrackChoice,
    onChoice: (TrackChoice) -> Unit,
    resume: Boolean,
    shuffle: Boolean,
    startAt: Long?,
    onExit: () -> Unit,
    onFailure: (PlayerFailure) -> Unit,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val frame = LocalFullscreen.current
    val video = remember { runCatching { VideoPlayer() }.reported("Lecteur · démarrage de mpv").getOrNull() }
    if (video == null) {
        LaunchedEffect(Unit) { onFailure(PlayerFailure("Le lecteur vidéo n'a pas pu démarrer sur cet ordinateur.", null, null, retryAlone = false)) }
        return
    }
    val player = video.player
    val state by player.state.collectAsState()

    var current by remember { mutableStateOf(item0) }
    // Épisodes au hasard déjà passés, pour ne pas y revenir tout de suite.
    val played = remember { linkedSetOf<String>() }
    var nextEp by remember { mutableStateOf<PlexItem?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var loaded by remember { mutableFloatStateOf(0f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(uptimeMs()) }
    // Position visée pendant qu'on fait glisser la barre : la vidéo n'y va qu'à la fin.
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var subtitleDelayMs by remember { mutableLongStateOf(0L) }
    var tracks by remember { mutableStateOf<List<VideoTrack>>(emptyList()) }
    var showTracks by remember { mutableStateOf(false) }
    var showFacts by remember { mutableStateOf(false) }
    var choice by remember { mutableStateOf(choice0) }
    var transcoding by remember { mutableStateOf(false) }
    var convertedWithText by remember { mutableStateOf(false) }
    var volumeShown by remember { mutableStateOf<Int?>(null) }
    // Dernier geste, et épisodes partis seuls depuis : au bout d'un moment, « Toujours là ? » remplace l'enchaînement.
    var chained by remember { mutableIntStateOf(0) }
    var stillThere by remember { mutableStateOf(false) }
    var autoplayCancelled by remember { mutableStateOf(false) }
    var advancing by remember { mutableStateOf(false) }
    var upNextVisible by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var speechEnd by remember { mutableStateOf<Long?>(null) }
    var autoSkipIntro by remember { mutableStateOf(false) }
    var introSkipped by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf<Job?>(null) }

    val surface = remember { FocusRequester() }
    val ignored = remember { FocusRequester() }
    var showSpinner by remember { mutableStateOf(false) }
    val waiting = state.isBuffering || state.mediaStatus == MediaStatus.Opening
    LaunchedEffect(waiting) {
        if (waiting) delay(SPINNER_DELAY_MS)
        showSpinner = waiting
    }

    var pointer by remember { mutableStateOf(Offset.Unspecified) }
    fun touch() { lastInteraction = uptimeMs(); chained = 0; controlsVisible = true }

    // Le plein écran ouvert pour la vidéo se referme avec elle : les autres écrans n'ont pas de bouton pour en sortir.
    DisposableEffect(frame) {
        val already = frame.full
        onDispose { if (!already) frame.exit() }
    }

    fun position() = player.currentPositionMillis.value

    fun seekTo(ms: Long) {
        val target = ms.coerceAtLeast(0L).let { if (durationMs > 0) it.coerceAtMost(durationMs) else it }
        player.seekTo(target)
        positionMs = target
    }

    /** Applique le réglage « Langue des vidéos », ou ce qui a été choisi à la main. */
    fun applyText(all: List<VideoTrack>, audio: VideoTrack?, wanted: TrackChoice) {
        val texts = all.filter { it.type == "sub" }
        video.pickText(pickText(texts.map { it.track }, audio?.track, settings.subtitleMode, wanted)?.let { texts[it].id })
    }

    /** Relit les pistes : mpv ne dit qu'après coup laquelle est choisie. */
    suspend fun readTracksSoon() {
        delay(150)
        tracks = withContext(Dispatchers.IO) { video.tracks() }
    }

    fun start(target: PlexItem, url: String, startMs: Long) {
        opening?.cancel()
        tracks = emptyList()
        opening = scope.launch {
            withContext(Dispatchers.IO) {
                video.prepare(listOfNotNull(choice.audio?.language, "fr".takeIf { settings.frenchAudio }, "fre".takeIf { settings.frenchAudio }, "fra".takeIf { settings.frenchAudio }).distinct())
                video.show(settings.subtitleLook)
                video.subtitleDelay(subtitleDelayMs)
            }
            try {
                player.playUri(url, true, startMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PlaybackException) {
                // Dit aussi par l'état du lecteur, où il est traité.
                return@launch
            }
            if (current.ratingKey != target.ratingKey) return@launch
            val all = withContext(Dispatchers.IO) { video.tracks() }
            val audios = all.filter { it.type == "audio" }
            val picked = pickAudio(audios.map { it.track }, settings.frenchAudio, choice)?.let { audios[it] }
            if (picked != null && !picked.track.selected) video.pickAudio(picked.id)
            applyText(all, picked ?: audios.firstOrNull { it.track.selected }, choice)
            readTracksSoon()
        }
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
        durationMs = target.duration ?: 0L
        val direct = PlexClient.directPlayUrl(settings, target)
        if (direct == null) convert(target, startMs) else start(target, direct, startMs)
    }

    fun keepChoice(picked: TrackChoice) {
        choice = picked
        // Gardé aussi au-dessus : après une coupure, la lecture reprend dans la même langue.
        onChoice(picked)
        val key = current.seriesKey(settings) ?: return
        app.scope.launch { runCatching { app.seriesTracks.set(key, picked) }.reported("Lecteur · choix de la série") }
    }

    fun togglePlay() {
        if (state.playWhenReady) player.pause() else player.play()
        touch()
    }

    fun changeVolume(delta: Int) {
        scope.launch {
            volumeShown = withContext(Dispatchers.IO) { video.volume = video.volume + delta; video.volume }
        }
        touch()
    }
    LaunchedEffect(volumeShown, lastInteraction) { if (volumeShown != null) { delay(1_200); volumeShown = null } }

    /** Dit à Plex où s'arrête l'épisode qu'on quitte. Quitté pendant son générique de fin, il est vu. */
    fun leavingPosition(): Long = position().let { p -> if ((current.finalCreditsStart(durationMs) ?: speechEnd)?.let { p >= it } == true) durationMs else p }

    fun reportLeaving() {
        val finishing = current
        val at = leavingPosition()
        val length = durationMs
        app.scope.launch { runCatching { app.plex.reportTimeline(finishing, "stopped", at, length) }.reported("Lecteur · Plex reportTimeline") }
    }

    fun advance(target: PlexItem) {
        if (advancing) return
        advancing = true
        // Déjà dit à Plex quand la question s'est affichée.
        if (stillThere) stillThere = false else reportLeaving()
        val previous = current
        scope.launch {
            val full = (runCatching { app.plex.metadata(target.ratingKey) }.reported("Lecteur · Plex metadata").getOrNull() ?: target).likeVersionOf(previous)
            positionMs = 0L
            autoSkipIntro = true
            scrubMs = null
            subtitleDelayMs = 0L
            current = full
            load(full, 0L)
        }
    }

    /** Fin d'un épisode que personne n'a interrompu : le suivant part, ou Homing demande d'abord s'il y a quelqu'un. */
    fun follow(target: PlexItem) {
        if (advancing || stillThere) return
        if (asksStillThere(chained, uptimeMs() - lastInteraction, settings.stillThereHours)) {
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

    DisposableEffect(video) {
        pendingStop?.cancel()
        load(current, startAt ?: if (resume) current.viewOffset ?: 0L else 0L)
        onDispose {
            val at = position()
            if (!stillThere) reportStop(app, current, at, durationMs)
            video.close()
        }
    }
    // Aussi quand « Audio et sous-titres » se ferme, quelle que soit la façon : le clavier revient à la vidéo.
    LaunchedEffect(showTracks) { if (!showTracks) surface.requestWhenReady() }

    // Fin et pannes, dites par l'état du lecteur.
    LaunchedEffect(state.mediaStatus) {
        when (val status = state.mediaStatus) {
            MediaStatus.Ended -> {
                val next = nextEp
                if (stillThere || advancing) return@LaunchedEffect
                if (next != null && !autoplayCancelled) follow(next) else onExit()
            }
            is MediaStatus.Error -> {
                val at = positionMs
                io.github.gmalfray.homing.data.ErrorReport.note("Lecteur · ${status.error.code}", status.error)
                val plexAnswers = status.error.code != PlaybackErrorCode.IO || runCatching { app.plex.libraries() }.isSuccess
                when {
                    !plexAnswers -> onFailure(PlayerFailure("La connexion à Plex a été coupée.", current, at, retryAlone = true))
                    // Sans sous-titres à incruster, Plex peut souvent recopier l'image au lieu de la convertir.
                    transcoding && convertedWithText -> convert(current, at, withText = false)
                    transcoding -> onFailure(PlayerFailure("Plex n'arrive pas à lire ce titre sur cet ordinateur.", current, at, retryAlone = false))
                    else -> convert(current, at)
                }
            }
            else -> Unit
        }
    }

    // Position et part déjà téléchargée. Chaque nouvelle position redessine l'écran du lecteur : commandes cachées, elle
    // n'est notée que toutes les 5 s, ou quand un générique à passer commence ou finit.
    WhileVisibleEffect(current.ratingKey) {
        while (true) {
            delay(500)
            if (state.mediaStatus != MediaStatus.Ready) continue
            val pos = position()
            player.mediaProperties.value?.durationMillis?.takeIf { it > 0 }?.let { durationMs = it }
            if (controlsVisible || showFacts || kotlin.math.abs(pos - positionMs) >= HIDDEN_POSITION_MS ||
                current.skippableAt(pos, durationMs) != current.skippableAt(positionMs, durationMs)
            ) positionMs = pos
            if (controlsVisible && durationMs > 0) {
                val ahead = withContext(Dispatchers.IO) { video.aheadMs() }
                loaded = ((pos + ahead).toFloat() / durationMs).coerceIn(0f, 1f)
            }
            val intro = current.introMarker
            if (autoSkipIntro && !introSkipped && intro != null && pos >= intro.start && pos < intro.end - 500) {
                seekTo(intro.end)
                introSkipped = true
            }
        }
    }

    // Épisode suivant (même saison, sinon première de la saison suivante), recalculé à chaque changement.
    LaunchedEffect(current.ratingKey) {
        advancing = false
        autoplayCancelled = false
        upNextVisible = false
        introSkipped = false
        speechEnd = null
        played -= current.ratingKey
        played += current.ratingKey
        val showKey = current.grandparentRatingKey
        nextEp = if (current.type != "episode") null
        else runCatching { if (shuffle && showKey != null) app.plex.randomEpisode(showKey, played) else app.plex.nextEpisode(current) }.getOrNull()
        if (nextEp?.ratingKey in played) { played.clear(); played += current.ratingKey }
    }

    // Génériques que Plex n'a pas repérés, demandés à part : la lecture ne les attend pas.
    LaunchedEffect(current.ratingKey) {
        val episode = current
        val duration = episode.duration ?: 0L
        val showKey = episode.grandparentRatingKey
        if (episode.type != "episode" || showKey == null || duration !in INTRO_FILE_MS || episode.knowsCredits(duration)) return@LaunchedEffect
        val found = runCatching { app.introDb.markers(episode, app.plex.metadata(showKey), duration) }
            .reported("Lecteur · génériques en ligne").getOrNull() ?: return@LaunchedEffect
        if (current.ratingKey == episode.ratingKey) current = current.withMarkers(found, duration)
    }

    // Fin des dialogues, lue une fois la lecture bien lancée.
    LaunchedEffect(current.ratingKey, nextEp, durationMs > 0) {
        if (nextEp == null || durationMs <= 0 || current.finalCreditsStart(durationMs) != null) return@LaunchedEffect
        val url = PlexClient.directPlayUrl(settings, current) ?: return@LaunchedEffect
        delay(SPEECH_END_DELAY_MS)
        speechEnd = runCatching { app.speechEnd(url, durationMs) }.reported("Lecteur · fin des dialogues").getOrNull()
    }

    // Report périodique de la position à Plex (reprise sur un autre appareil), même fenêtre réduite.
    LaunchedEffect(current.ratingKey) {
        while (true) {
            delay(10_000)
            if (durationMs <= 0 || stillThere || state.mediaStatus != MediaStatus.Ready) continue
            runCatching { app.plex.reportTimeline(current, if (state.playWhenReady) "playing" else "paused", position(), durationMs) }.reported("Lecteur · Plex reportTimeline")
        }
    }

    // Carte « Prochain épisode », décompte, puis enchaînement : mêmes règles que sur Android.
    LaunchedEffect(current.ratingKey, nextEp) {
        val following = nextEp ?: return@LaunchedEffect
        var shownAt = -1L
        while (true) {
            delay(if (upNextVisible) 250 else 1000)
            val dur = durationMs.takeIf { it > 0 && state.mediaStatus == MediaStatus.Ready } ?: continue
            val pos = position()
            val leavesAt = current.upNextStart(dur)
            val suggested = current.finalCreditsStart(dur) == null && speechEnd?.let { pos in it until it + SUGGESTION_MS } == true
            if (autoplayCancelled || scrubMs != null || (pos < leavesAt && !suggested)) {
                upNextVisible = false
                shownAt = -1L
                continue
            }
            upNextVisible = true
            if (pos < leavesAt) {
                countdown = null
                shownAt = -1L
                continue
            }
            if (shownAt !in 0..pos) shownAt = pos
            val left = minOf(shownAt + UP_NEXT_MS, dur) - pos
            countdown = (left / 1000L).toInt().coerceAtLeast(0)
            if (left <= 800) { follow(following); return@LaunchedEffect }
        }
    }

    // Commandes et pointeur cachés quand la souris ne bouge plus.
    LaunchedEffect(controlsVisible, lastInteraction, state.playWhenReady, scrubMs) {
        if (controlsVisible && state.playWhenReady && scrubMs == null) {
            delay(HIDE_MS)
            controlsVisible = false
        }
    }
    StayAwake(state.playWhenReady && !stillThere)

    val countingDown = upNextVisible && countdown != null
    val showCard = upNextVisible && !showTracks && (countingDown || !controlsVisible)
    val commands = controlsVisible && !countingDown && !stillThere
    LaunchedEffect(settings.subtitleLook) { withContext(Dispatchers.IO) { video.show(settings.subtitleLook) } }
    LaunchedEffect(commands) { withContext(Dispatchers.IO) { video.subtitleHeight(if (commands) 74 else 100) } }

    fun closeCard() {
        if (countingDown) autoplayCancelled = true else speechEnd = null
        upNextVisible = false
    }

    OnBack(enabled = showFacts) { showFacts = false }
    OnBack(enabled = showCard) { closeCard() }
    OnBack(enabled = showTracks) { showTracks = false }

    /** Raccourcis habituels des lecteurs. */
    fun onKey(event: KeyEvent): Boolean {
        if (showTracks || stillThere) return false
        if (event.type != KeyEventType.KeyDown) return false
        when (event.key) {
            Key.Spacebar, Key.K, Key.MediaPlayPause -> togglePlay()
            Key.DirectionLeft, Key.MediaRewind -> { seekTo(position() - SEEK_STEP_MS); touch() }
            Key.DirectionRight, Key.MediaFastForward -> { seekTo(position() + SEEK_STEP_MS); touch() }
            Key.DirectionUp -> changeVolume(VOLUME_STEP)
            Key.DirectionDown -> changeVolume(-VOLUME_STEP)
            Key.F, Key.Enter -> frame.toggle()
            Key.N, Key.MediaNext -> nextEp?.let { advance(it) } ?: return false
            Key.MoveHome -> { seekTo(0); touch() }
            Key.I -> showFacts = !showFacts
            else -> return false
        }
        return true
    }

    val logo by produceState(app.knownRailLogo(current), current.ratingKey) { value = runCatching { app.railTitleLogo(current) }.getOrNull() }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent(::onKey)
            .onPointerEvent(PointerEventType.Move) { event ->
                // L'écran qui se redessine renvoie des mouvements sur place : seul un vrai déplacement compte.
                val at = event.changes.first().position
                if (at != pointer) { pointer = at; touch() }
            }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val by = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (!showTracks && by != 0f) changeVolume(if (by < 0) VOLUME_STEP else -VOLUME_STEP)
            }
            .then(if (commands || showCard || showTracks || stillThere) Modifier else Modifier.pointerHoverIcon(HiddenPointer, overrideDescendants = true)),
    ) {
        MpvMediampPlayerSurface(player, Modifier.fillMaxSize())
        // Un clic met en pause, deux ouvrent le plein écran.
        Box(
            Modifier.fillMaxSize().focusRequester(surface).focusable().pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { frame.toggle() }, onTap = { if (player.state.value.playWhenReady) player.pause() else player.play(); touch() })
            },
        )
        if (showSpinner && !commands) WaitingRing(Modifier.align(Alignment.Center))

        val hasTracks = tracks.count { it.type == "audio" } > 1 || tracks.any { it.type == "sub" }
        AnimatedVisibility(commands, enter = fadeIn(), exit = fadeOut()) {
            PlayerControls(
                PlayerStatus(playerTitle(current), playerSubtitle(current), logo, state.playWhenReady, showSpinner, positionMs, scrubMs, durationMs, loaded, preview = null as ImageBitmap?, factsShown = showFacts, fullscreen = frame.full),
                PlayerActions(
                    onBack = onExit,
                    onToggle = ::togglePlay,
                    onRestart = { seekTo(0); touch() },
                    onSeekBack = { seekTo(position() - SEEK_STEP_MS); touch() },
                    onSeekForward = { seekTo(position() + SEEK_STEP_MS); touch() },
                    onScrub = { scrubMs = it; touch() },
                    onScrubEnd = { scrubMs?.let(::seekTo); scrubMs = null; touch() },
                    onTracks = if (hasTracks) ({ showTracks = true; touch() }) else null,
                    onNext = nextEp?.let { next -> { advance(next) } },
                    onFacts = { showFacts = !showFacts; touch() },
                    onFullscreen = { frame.toggle(); touch() },
                ),
                playFocus = ignored,
                barFocused = false,
            )
        }

        volumeShown?.let {
            Text(
                "Volume $it %",
                Modifier.align(Alignment.TopCenter).padding(top = 72.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
                style = MaterialTheme.typography.titleMedium, color = Palette.Text,
            )
        }

        if (showFacts && !stillThere) {
            val facts by produceState(emptyList<PlaybackFact>(), current.ratingKey, transcoding, tracks) {
                while (true) {
                    value = playbackFacts(current, transcoding, withContext(Dispatchers.IO) { video.playing(tracks) })
                    delay(1_000)
                }
            }
            PlaybackFacts(facts, Modifier.align(Alignment.TopEnd))
        }

        if (showTracks) {
            fun lines(type: String, onPick: (VideoTrack) -> Unit) = tracks.filter { it.type == type }.map { track ->
                TrackLine(trackLabel(track.track.language, track.track.label), track.track.selected) { onPick(track); scope.launch { readTracksSoon() } }
            }
            TrackSheet(
                audio = lines("audio") { track ->
                    keepChoice(choice.copy(audio = track.track.toPref()))
                    video.pickAudio(track.id)
                    // Passer en VO amène les sous-titres français, sauf si l'utilisateur les a déjà réglés.
                    if (!choice.hasTextChoice) applyText(tracks, track, choice)
                },
                text = lines("sub") { track ->
                    keepChoice(choice.copy(text = track.track.toPref(), textOff = false))
                    video.pickText(track.id)
                },
                onNoText = {
                    keepChoice(choice.copy(text = null, textOff = true))
                    video.pickText(null)
                    scope.launch { readTracksSoon() }
                },
                subtitleDelayMs = subtitleDelayMs,
                onSubtitleDelay = { subtitleDelayMs = it.coerceIn(-SUBTITLE_MAX_MS, SUBTITLE_MAX_MS); video.subtitleDelay(subtitleDelayMs) },
                onClose = { showTracks = false; touch() },
            )
        }

        val skippable = current.skippableAt(positionMs, durationMs)?.takeUnless { introSkipped && it === current.introMarker }
        if (skippable != null && !showTracks && !showCard && !stillThere) {
            Box(Modifier.fillMaxSize().padding(start = 36.dp, top = 36.dp, end = 36.dp, bottom = if (commands) 116.dp else 36.dp), contentAlignment = Alignment.BottomEnd) {
                PillButton("Passer le générique", {
                    seekTo(skippable.end)
                    if (skippable === current.introMarker) introSkipped = true
                }, icon = Icons.Default.Forward10)
            }
        }

        val next = nextEp
        if (stillThere && next != null) {
            StillThere(
                next = listOfNotNull(next.grandparentTitle, nextEpisodeTag(next), next.title).filter { it.isNotBlank() }.joinToString("  ·  "),
                small = false,
                onContinue = { touch(); advance(next) },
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
                playNowFocus = ignored,
                onPlayNow = { advance(next) },
                onCancel = { closeCard() },
                hint = false,
            )
        }
    }
}

/** Pointeur invisible, pendant la vidéo. */
private val HiddenPointer by lazy {
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "invisible"))
}
