package io.github.gmalfray.homing.data.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import io.github.gmalfray.homing.data.reported
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * De la musique (ou un autre média) joue sur l'appareil, lancée par n'importe quelle app. Ne demande aucun accès.
 * L'aperçu d'une bande-annonce peut prendre le son d'Android (vu sur la Freebox) : Spotify se met alors en pause.
 */
fun musicPlaying(context: Context): Boolean =
    (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).isMusicActive

/** Ce qui est affiché dans la carte « en cours de lecture » de l'accueil. */
data class NowPlayingInfo(
    val title: String,
    val artist: String?,
    val app: String?,
    val art: ImageBitmap?,
    val isPlaying: Boolean,
    val hasPrev: Boolean,
    val hasNext: Boolean,
)

/**
 * Suit la session média active du système (Spotify, YouTube Music…) et expose titre/artiste/pochette +
 * les commandes transport. Nécessite que [HomingNotificationListener] soit autorisé dans les réglages.
 */
class NowPlayingController(private val context: Context) {

    private val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val component = ComponentName(context, HomingNotificationListener::class.java)
    private val handler = Handler(Looper.getMainLooper())

    var info by mutableStateOf<NowPlayingInfo?>(null)
        private set
    var accessGranted by mutableStateOf(false)
        private set

    private var controller: MediaController? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        bind(list.orEmpty())
    }

    private val controllerCb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        override fun onSessionDestroyed() { refreshSessions() }
    }

    // Dernier instant de lecture réelle. Une session en pause n'est montrée que brièvement après, pour laisser
    // reprendre ; sinon une Spotify laissée en pause resterait affichée en permanence.
    private var lastPlayingAt = 0L
    // La session suivie jouait au dernier état connu : sa pause vient donc d'arriver.
    private var wasPlaying = false
    private val hideWhenGraceOver = Runnable { update() }

    fun start() {
        accessGranted = hasAccess()
        if (!accessGranted) { clearController(); info = null; return }
        runCatching {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            bind(msm.getActiveSessions(component))
        }
    }

    fun stop() {
        runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        clearController()
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() { controller?.transportControls?.skipToNext() }

    fun previous() { controller?.transportControls?.skipToPrevious() }

    fun stopPlayback() {
        val c = controller ?: return
        val pkg = c.packageName
        // Même recette que le launcher Google : pause, puis annuler la notification média (ce qui coupe
        // vraiment la lecture et libère le service de l'app). Le délai laisse l'app quitter le premier plan
        // pour que sa notification devienne annulable.
        runCatching { c.transportControls.pause() }
        handler.postDelayed({ HomingNotificationListener.cancelMediaFor(pkg) }, 300)
        dismissedPackage = pkg
        info = null
    }

    private val accessSettings = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /**
     * L'appareil a-t-il l'écran « Accès aux notifications » ? Absent de la Freebox Player POP : proposer
     * « Activer » y serait un bouton sans effet (l'accès s'y donne par adb, voir docs/launcher-freebox.md).
     */
    val canRequestAccess: Boolean by lazy { accessSettings.resolveActivity(context.packageManager) != null }

    fun openAccessSettings() {
        runCatching { context.startActivity(Intent(accessSettings).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .reported("Launcher · accès aux notifications")
    }

    private fun refreshSessions() { runCatching { bind(msm.getActiveSessions(component)) } }

    private fun bind(sessions: List<MediaController>) {
        // Le lecteur de Homing a sa propre session, pour les touches de lecture : ce n'est pas une autre app.
        val list = sessions.filter { it.packageName != context.packageName }
        // Une app qui JOUE l'emporte sur une session seulement en pause (ex. une Spotify en pause laissée là),
        // sinon on retombe sur la première session active, puis sur n'importe laquelle.
        val chosen = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { isActive(it.playbackState?.state) }
            ?: list.firstOrNull()
        // Une AUTRE app prend la main : la coupure précédente ne tient plus, on réaffiche.
        if (dismissedPackage != null && chosen != null && chosen.packageName != dismissedPackage) {
            dismissedPackage = null
        }
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(controllerCb)
            controller = chosen
            wasPlaying = false
            controller?.registerCallback(controllerCb, handler)
        }
        update()
    }

    private fun clearController() {
        controller?.unregisterCallback(controllerCb)
        controller = null
        wasPlaying = false
    }

    private fun update() {
        val c = controller
        val state = c?.playbackState?.state
        // Carte coupée par stop : on la garde masquée, lecture en cours ou non. La coupure ne se lève que
        // lorsqu'une autre app prend la main (géré dans bind) ou au redémarrage de la box.
        if (c != null && c.packageName != null && c.packageName == dismissedPackage) {
            info = null
            return
        }
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
        if (c == null || md == null || title.isNullOrBlank() || !isActive(state)) {
            info = null
            return
        }
        // On n'affiche qu'une lecture en cours, ou une pause toute récente (fenêtre de grâce) pour pouvoir
        // reprendre. Une session restée en pause (Spotify oublié) finit donc par disparaître d'elle-même.
        val playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        handler.removeCallbacks(hideWhenGraceOver)
        // Android ne prévient qu'aux changements d'état : la minute part de la pause, pas du début de la lecture.
        if (playing || wasPlaying) lastPlayingAt = SystemClock.elapsedRealtime()
        wasPlaying = playing
        if (!playing) {
            val sincePlaying = SystemClock.elapsedRealtime() - lastPlayingAt
            if (sincePlaying >= PAUSE_GRACE_MS) {
                info = null
                return
            }
            handler.postDelayed(hideWhenGraceOver, PAUSE_GRACE_MS - sincePlaying)
        }
        val actions = c.playbackState?.actions ?: 0L
        info = NowPlayingInfo(
            title = title,
            artist = (md.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))?.takeIf { it.isNotBlank() },
            app = appLabel(c.packageName),
            art = (md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON))?.asImageBitmap(),
            isPlaying = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING,
            hasPrev = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            hasNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
        )
    }

    private fun isActive(state: Int?): Boolean = when (state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_PAUSED,
        PlaybackState.STATE_BUFFERING,
        -> true
        else -> false
    }

    private fun appLabel(pkg: String?): String? {
        pkg ?: return null
        return runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull()
    }

    private fun hasAccess(): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }

    companion object {
        // App « coupée » par le bouton stop. Au niveau du process (pas de l'instance) pour survivre à une
        // recréation du launcher : sinon un simple retour à l'accueil ramènerait la carte. On retient le
        // paquet et non le jeton, car Spotify recrée des sessions avec de nouveaux jetons.
        private var dismissedPackage: String? = null

        // Durée d'affichage d'une session en pause après la dernière lecture réelle.
        private const val PAUSE_GRACE_MS = 60_000L
    }
}
