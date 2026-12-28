package io.github.gmalfray.homing.data.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.util.Util
import coil.imageLoader
import coil.request.ImageRequest
import io.github.gmalfray.homing.BuildConfig
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.MainActivity
import io.github.gmalfray.homing.R
import io.github.gmalfray.homing.data.cast.LocalNetwork
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.reported
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.media3.session.R as MediaR

/**
 * Montre sur le téléphone, écran verrouillé compris, ce que joue la télé : c'est le lecteur d'Android, celui de toutes
 * les apps de vidéo, avec l'image du titre en fond. Le service vit en permanence, car Android fige une app en
 * arrière-plan, mais ne cherche la télé que lorsque l'écran s'allume : éteint, il ne fait rien. Il ne prend jamais le
 * son : un autre média peut jouer sur le téléphone, avec ses propres commandes.
 */
class TvControlsService : Service() {
    private val app get() = application as HomingApp
    private val scope = MainScope()
    private val screenOn = MutableStateFlow(true)
    private lateinit var network: LocalNetwork
    private lateinit var remote: PhoneRemote

    private var session: MediaSession? = null
    private var shown: RemoteTv? = null
    private var shownAt = 0L
    private var picture: Picture? = null
    private var loading: Job? = null

    /** Lecture que l'utilisateur a balayée de l'écran : elle n'y revient pas. */
    private var dismissed = 0L

    private class Picture(val path: String?, val bitmap: Bitmap?)

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn.value = intent.action == Intent.ACTION_SCREEN_ON
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        network = LocalNetwork(this)
        remote = PhoneRemote(hosts = { network.broadcasts() + testHosts() }, open = { DatagramSocket().apply { network.bind(this); broadcast = true } })
        screenOn.value = getSystemService(PowerManager::class.java).isInteractive
        val changes = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(this, screen, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            app.settings.flow.map { s -> s.remoteLinks.takeIf { s.watchesTv }.orEmpty() }.distinctUntilChanged().collectLatest { links ->
                if (links.isEmpty()) stopSelf() else screenOn.collectLatest { on -> if (on) watch(links) }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching { ServiceCompat.startForeground(this, IDLE, idleNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            .reported("Commandes de la télé · service").onFailure { stopSelf(); return START_NOT_STICKY }
        when (val action = intent?.action) {
            null -> Unit
            DISMISS -> { dismissed = shown?.status?.epoch ?: 0; hide() }
            else -> Button.entries.firstOrNull { it.name == action }?.let(::press)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        scope.cancel()
        hide()
        super.onDestroy()
    }

    /** Suit la télé tant que l'écran est allumé. */
    private suspend fun watch(links: List<RemoteLink>) {
        val since = SystemClock.elapsedRealtime()
        var misses = 0
        while (true) {
            val tv = if (network.available) remote.look(links) else null
            if (tv != null) show(tv) else if (shown != null && misses >= MISSES_MAX) hide()
            misses = if (tv != null) 0 else misses + 1
            delay(
                when {
                    tv != null -> FOLLOW_MS
                    shown != null -> RETRY_MS
                    // Le Wi-Fi met parfois quelques secondes à revenir quand l'écran s'allume.
                    SystemClock.elapsedRealtime() - since < WAKE_MS -> WAKE_RETRY_MS
                    else -> SEARCH_MS
                },
            )
        }
    }

    // --- Commandes ---

    private enum class Button(val label: String, val icon: Int) {
        BACK("Reculer de 10 secondes", MediaR.drawable.media3_icon_skip_back_10),
        PLAY("Lecture", MediaR.drawable.media3_icon_play),
        PAUSE("Pause", MediaR.drawable.media3_icon_pause),
        FORWARD("Avancer de 10 secondes", MediaR.drawable.media3_icon_skip_forward_10),
        NEXT("Épisode suivant", MediaR.drawable.media3_icon_next),
        STOP("Arrêter la lecture", MediaR.drawable.media3_icon_stop),
    }

    private fun press(button: Button) = when (button) {
        Button.BACK -> order(RemoteCommand.SEEK_BY, -STEP_MS)
        Button.FORWARD -> order(RemoteCommand.SEEK_BY, STEP_MS)
        Button.PLAY -> order(RemoteCommand.PLAY)
        Button.PAUSE -> order(RemoteCommand.PAUSE)
        Button.NEXT -> order(RemoteCommand.NEXT)
        Button.STOP -> order(RemoteCommand.STOP)
    }

    private fun order(command: RemoteCommand, value: Long = 0) {
        val tv = shown ?: return
        val status = tv.status.copy(positionMs = positionNow(tv.status))
        // Montré tout de suite, avant la réponse de la télé.
        when (command) {
            RemoteCommand.PLAY -> show(tv.copy(status = status.copy(playing = true)))
            RemoteCommand.PAUSE -> show(tv.copy(status = status.copy(playing = false)))
            RemoteCommand.SEEK_TO -> show(tv.copy(status = status.copy(positionMs = value)))
            RemoteCommand.SEEK_BY -> show(tv.copy(status = status.copy(positionMs = (status.positionMs + value).coerceIn(0, status.durationMs.coerceAtLeast(0)))))
            RemoteCommand.NEXT -> Unit
            RemoteCommand.STOP -> { dismissed = tv.status.epoch; hide() }
        }
        scope.launch {
            val answer = remote.send(tv, command, value)
            // Télé injoignable : la vidéo n'est peut-être pas arrêtée, ses commandes doivent pouvoir revenir.
            if (command != RemoteCommand.STOP) answer?.let(::show) else if (answer == null) dismissed = 0
        }
    }

    private val controls = object : MediaSession.Callback() {
        override fun onPlay() = press(Button.PLAY)
        override fun onPause() = press(Button.PAUSE)
        override fun onStop() = press(Button.STOP)
        override fun onSeekTo(pos: Long) = order(RemoteCommand.SEEK_TO, pos)
        override fun onCustomAction(action: String, extras: Bundle?) {
            Button.entries.firstOrNull { it.name == action }?.let(::press)
        }

        /** Boutons du casque : pour la vidéo que Homing joue sur le téléphone, s'il y en a une. */
        override fun onMediaButtonEvent(intent: Intent): Boolean {
            val player = app.phonePlayer ?: return super.onMediaButtonEvent(intent)
            val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            if (key?.action != KeyEvent.ACTION_DOWN) return true
            when (key.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> Util.handlePlayPauseButtonAction(player)
                KeyEvent.KEYCODE_MEDIA_PLAY -> player.play()
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> player.pause()
            }
            return true
        }
    }

    // --- Affichage ---

    private fun positionNow(status: RemoteStatus): Long {
        val gone = if (status.playing && !status.buffering) SystemClock.elapsedRealtime() - shownAt else 0
        return (status.positionMs + gone).let { if (status.durationMs > 0) it.coerceAtMost(status.durationMs) else it }
    }

    private fun show(tv: RemoteTv) {
        if (tv.status.epoch == dismissed) return
        val before = shown
        val status = tv.status
        val expected = before?.let { positionNow(it.status) }
        shown = tv
        shownAt = SystemClock.elapsedRealtime()
        val same = before != null && before.status.ratingKey == status.ratingKey && before.link.id == tv.link.id && before.status.durationMs == status.durationMs
        // La barre avance seule : rien à redire tant que la télé suit le rythme prévu.
        if (same && before!!.status.copy(positionMs = 0, seq = 0) == status.copy(positionMs = 0, seq = 0) && abs(status.positionMs - (expected ?: 0)) < DRIFT_MS) return
        val current = session ?: MediaSession(this, "homing-tv").also {
            it.setCallback(controls)
            // Le son sort de la télé : les touches de volume restent au téléphone.
            it.setPlaybackToRemote(object : VolumeProvider(VOLUME_CONTROL_FIXED, 1, 1) {})
            it.isActive = true
            session = it
        }
        if (!same) {
            current.setSessionActivity(openIntent(status))
            loadPicture(status)
            current.setMetadata(metadata(tv))
        }
        current.setPlaybackState(playbackState(status))
        getSystemService(NotificationManager::class.java).notify(PLAYING, notification(tv, current))
    }

    private fun hide() {
        shown = null
        loading?.cancel()
        session?.release()
        session = null
        getSystemService(NotificationManager::class.java).cancel(PLAYING)
    }

    private fun metadata(tv: RemoteTv) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, tv.status.title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, line(tv))
        .putLong(MediaMetadata.METADATA_KEY_DURATION, tv.status.durationMs)
        .apply { pictureOf(tv.status)?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
        .build()

    /** « S1 · E3 · Le titre · Freebox ». */
    private fun line(tv: RemoteTv) = listOf(tv.status.subtitle, tv.link.name).filter { it.isNotBlank() }.joinToString(" · ")

    private fun playbackState(status: RemoteStatus): PlaybackState {
        val state = if (status.buffering) PlaybackState.STATE_BUFFERING else if (status.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val builder = PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(state, status.positionMs, if (state == PlaybackState.STATE_PLAYING) 1f else 0f)
        // Android place les deux premiers de part et d'autre de la pause, les autres au bout.
        buttons(status).filter { it != Button.PLAY && it != Button.PAUSE }
            .forEach { builder.addCustomAction(PlaybackState.CustomAction.Builder(it.name, it.label, it.icon).build()) }
        return builder.build()
    }

    private fun buttons(status: RemoteStatus) = listOfNotNull(
        Button.BACK, if (status.playing) Button.PAUSE else Button.PLAY, Button.FORWARD, Button.NEXT.takeIf { status.hasNext }, Button.STOP,
    )

    private fun notification(tv: RemoteTv, session: MediaSession): Notification {
        channel(CHANNEL, "Lecture sur la télé", NotificationManager.IMPORTANCE_LOW)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tv_controls)
            .setContentTitle(tv.status.title)
            .setContentText(line(tv))
            .setLargeIcon(pictureOf(tv.status))
            .setContentIntent(openIntent(tv.status))
            .setDeleteIntent(serviceIntent(DISMISS))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOngoing(tv.status.playing)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        // Avant Android 13, les boutons viennent de la notification et non de la session.
        buttons(tv.status).forEach { builder.addAction(Notification.Action.Builder(Icon.createWithResource(this, it.icon), it.label, serviceIntent(it.name)).build()) }
        return builder.build()
    }

    private fun idleNotification(): Notification {
        channel(CHANNEL_IDLE, "Recherche de la télé", NotificationManager.IMPORTANCE_MIN)
        return Notification.Builder(this, CHANNEL_IDLE).setSmallIcon(R.drawable.ic_tv_controls).setContentTitle("Commandes de la télé")
            .setContentText("La lecture en cours sur la télé s'affichera ici.").setContentIntent(openIntent(null)).build()
    }

    private fun channel(id: String, name: String, importance: Int) =
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id, name, importance).apply { setShowBadge(false) })

    private fun serviceIntent(action: String): PendingIntent =
        PendingIntent.getForegroundService(this, 0, Intent(this, TvControlsService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    /** Ouvre la fiche du titre, si ce téléphone a le même serveur Plex. */
    private fun openIntent(status: RemoteStatus?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
        if (status != null && isOurs(status)) intent.setAction(Intent.ACTION_VIEW).data = Uri.parse("homing://open/details/${Uri.encode(status.ratingKey)}")
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun isOurs(status: RemoteStatus) = status.server.isNotBlank() && status.server == app.settings.latest?.plexServerName

    private fun pictureOf(status: RemoteStatus) = picture?.takeIf { it.path == status.art }?.bitmap

    private fun loadPicture(status: RemoteStatus) {
        loading?.cancel()
        if (picture?.path == status.art) return
        picture = null
        val settings = app.settings.latest?.takeIf { isOurs(status) } ?: return
        val url = PlexClient.imageUrl(settings, status.art, PICTURE_WIDTH, PICTURE_HEIGHT) ?: return
        loading = scope.launch {
            // Le Wi-Fi se réveille parfois à peine : un second essai suffit.
            repeat(PICTURE_TRIES) {
                val request = ImageRequest.Builder(this@TvControlsService).data(url).allowHardware(false).size(PICTURE_WIDTH, PICTURE_HEIGHT).build()
                val bitmap = imageLoader.execute(request).drawable?.toBitmap()
                val tv = shown?.takeIf { it.status.art == status.art } ?: return@launch
                if (bitmap != null) {
                    picture = Picture(status.art, bitmap)
                    session?.let {
                        it.setMetadata(metadata(tv))
                        getSystemService(NotificationManager::class.java).notify(PLAYING, notification(tv, it))
                    }
                    return@launch
                }
                delay(PICTURE_RETRY_MS)
            }
        }
    }

    private fun testHosts() = testHosts(this)

    companion object {
        private const val CHANNEL = "tv_controls"
        private const val CHANNEL_IDLE = "tv_controls_idle"
        private const val IDLE = 41
        private const val PLAYING = 42
        private const val DISMISS = "dismiss"
        private const val STEP_MS = 10_000L

        /** Rythme des questions quand la télé répond, puis quand elle se tait. */
        private const val FOLLOW_MS = 2_000L
        private const val RETRY_MS = 200L
        private const val MISSES_MAX = 2
        private const val WAKE_MS = 8_000L
        private const val WAKE_RETRY_MS = 500L
        private const val SEARCH_MS = 8_000L
        private const val DRIFT_MS = 1_500L

        private const val PICTURE_WIDTH = 960
        private const val PICTURE_HEIGHT = 540
        private const val PICTURE_TRIES = 3
        private const val PICTURE_RETRY_MS = 2_000L

        /** Lance ou arrête le service, et son départ avec le téléphone. */
        fun follow(context: Context, wanted: Boolean) {
            val starter = ComponentName(context, TvControlsStarter::class.java)
            val state = if (wanted) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (context.packageManager.getComponentEnabledSetting(starter) != state) {
                context.packageManager.setComponentEnabledSetting(starter, state, PackageManager.DONT_KILL_APP)
            }
            val intent = Intent(context, TvControlsService::class.java)
            // Android le refuse à une app en arrière-plan : il partira à la prochaine ouverture de Homing.
            if (wanted) runCatching { ContextCompat.startForegroundService(context, intent) } else context.stopService(intent)
        }

        /** Relie ce téléphone à la télé qui affiche [code]. */
        internal suspend fun pair(context: Context, code: String, phoneName: String): RemoteLink? {
            val network = LocalNetwork(context)
            return PhoneRemote(hosts = { network.broadcasts() + testHosts(context) }, open = { DatagramSocket().apply { network.bind(this); broadcast = true } })
                .pair(code, phoneName)
        }

        /**
         * Builds debug seulement : l'émulateur n'est pas sur le réseau de la maison. On lui donne l'adresse d'une télé
         * d'essai par `adb shell settings put global homing_tv_host 10.0.2.2`.
         */
        private fun testHosts(context: Context): List<InetAddress> = if (!BuildConfig.DEBUG) emptyList() else
            listOfNotNull(Settings.Global.getString(context.contentResolver, "homing_tv_host")?.let { runCatching { InetAddress.getByName(it) }.getOrNull() })
    }
}

/** Téléphone redémarré, ou Homing mis à jour : créer l'app suffit, elle relance le service (voir HomingApp.onCreate). */
class TvControlsStarter : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HomingApp
        val pending = goAsync()
        app.scope.launch {
            try {
                if (app.settings.current().watchesTv) TvControlsService.follow(app, true)
            } finally {
                pending.finish()
            }
        }
    }
}
