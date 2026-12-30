package io.github.gmalfray.homing.data.media

import android.accessibilityservice.AccessibilityService
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import io.github.gmalfray.homing.HomeApp
import io.github.gmalfray.homing.HomeRole
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.OnScreen
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.imposedHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Donne la touche muet de la télécommande à l'aperçu (bande-annonce) du launcher. Sur une TV, Android garde
 * muet et volume +/- pour lui et ne les passe jamais à l'app affichée ; un service d'accessibilité voit muet
 * avant ce tri (pas volume +/-, qui continue donc de régler la TV ou l'ampli).
 *
 * Il fait aussi passer Homing devant un écran d'accueil imposé par l'appareil (OQEE sur la Freebox), si le réglage
 * le demande : la touche Accueil ouvre alors le launcher de Homing, et cet autre accueil lui cède la place quand il
 * s'affiche. Service arrêté, l'appareil retrouve son accueil d'origine.
 *
 * L'utilisateur l'autorise une fois (voir docs/launcher-freebox.md). Hors aperçu, muet garde son effet habituel.
 * Aucune autre touche n'est retenue ni enregistrée.
 */
class RemoteKeysService : AccessibilityService() {

    private val role by lazy { HomeRole(applicationContext) }
    private val scope = MainScope()

    /** Activité de l'accueil imposé auquel Homing passe devant, null si le réglage est coupé. */
    private var replaced: HomeApp? = null
    private var override = false
    private val homeKey = HomeKey(
        // Rien d'autre ici : sans réponse en une demi-seconde, Android ouvre aussi son propre accueil.
        wanted = { replaced != null },
        open = { scope.launch { wakeScreen(); role.openLauncher(); refreshReplaced() } },
    )

    override fun onServiceConnected() {
        connected = true
        scope.launch {
            var takeOver = SystemClock.elapsedRealtime() < STARTUP_MS || justUpdated()
            (application as HomingApp).settings.flow.map { it.homeOverride }.distinctUntilChanged().collect {
                override = it
                refreshReplaced()
                // Au démarrage de l'appareil, l'autre accueil s'affiche avant que le service l'observe. Une mise à
                // jour de Homing ferme aussi le launcher, et l'autre accueil apparaît dessous.
                if (takeOver && replaced != null) role.openLauncher()
                takeOver = false
            }
        }
    }

    /**
     * Vrai juste après une mise à jour de Homing, s'il était à l'écran, même avec une musique en fond. Sinon,
     * une lecture en cours peut être celle de l'app affichée : on ne la couvre pas.
     */
    private fun justUpdated(): Boolean {
        val updated = runCatching { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }.getOrDefault(0L)
        return System.currentTimeMillis() - updated in 0..UPDATE_MS &&
            (OnScreen(this).homing || getSystemService(AudioManager::class.java)?.isMusicActive != true)
    }

    /**
     * Quitte l'économiseur d'écran. Android le fait quand il traite lui-même la touche Accueil ; prise par le
     * service, elle ouvrirait sinon Homing derrière lui.
     */
    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        runCatching {
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "homing:accueil")
                .acquire(WAKE_MS)
        }.reported("Touche Accueil · réveil de l'écran")
    }

    /**
     * L'accueil imposé peut changer sans prévenir (app désactivée) : relu après chaque touche Accueil. Hors du fil
     * principal, car lire le nom des autres accueils ouvre leurs fichiers, ce qui traîne sur une box qui se réveille.
     */
    private suspend fun refreshReplaced() {
        val wanted = override
        val home = if (wanted) withContext(Dispatchers.IO) { if (role.current) null else imposedHome(role.others()) } else null
        // Réglage changé entre-temps : sa propre lecture fait foi.
        if (wanted != override) return
        if (home == replaced) return
        replaced = home
        // Seul le nom de l'écran affiché par cet accueil est demandé, jamais son contenu.
        serviceInfo = serviceInfo?.apply {
            eventTypes = if (home == null) 0 else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            packageNames = home?.let { arrayOf(it.packageName) }
        } ?: return
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        connected = false
        scope.cancel()
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean =
        muteKey.handle(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount) ||
            homeKey.handle(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount)

    /** L'autre accueil s'affiche sans la touche (démarrage de la box, sortie d'une app) : Homing le remplace. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val home = replaced ?: return
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // Ses autres écrans (réglages, messages) restent utilisables.
        if (event.packageName == home.packageName && event.className == home.activity) role.openLauncher()
    }

    override fun onInterrupt() = Unit

    companion object {
        /** Partagé avec le launcher, qui y pose son action tant qu'un aperçu est à l'écran. */
        val muteKey = MuteKey()

        /** Service autorisé et actif. */
        @Volatile
        var connected = false
            private set

        /** Durée depuis l'allumage pendant laquelle le lancement du service est celui du démarrage de l'appareil. */
        private const val STARTUP_MS = 3 * 60_000L

        /** Durée après une mise à jour pendant laquelle le lancement du service est celui qui la suit. */
        private const val UPDATE_MS = 2 * 60_000L
        private const val WAKE_MS = 1_000L
    }
}

/**
 * La touche Accueil, laissée au système si [wanted] est faux. [open] n'est appelé qu'au relâchement : pendant que
 * Homing s'ouvre, le service répondrait trop tard à la suite de l'appui et Android ouvrirait son propre accueil.
 */
class HomeKey(private val wanted: () -> Boolean, private val open: () -> Unit) {
    private var held = false

    /** Vrai si l'événement est pris. */
    fun handle(keyCode: Int, down: Boolean, repeatCount: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_HOME) return false
        if (!down) return held.also { held = false; if (it) open() }
        if (repeatCount == 0) held = wanted()
        return held
    }
}

/** La touche muet, détournée tant que [action] est posée. */
class MuteKey {
    var action: (() -> Unit)? = null

    // Appui pris pour l'aperçu : son relâchement l'est aussi, même si l'aperçu s'est terminé entre-temps.
    private var held = false

    /** Vrai si l'événement est pris : le système ne coupe alors pas le son de la TV. */
    fun handle(keyCode: Int, down: Boolean, repeatCount: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_MUTE) return false
        if (!down) return held.also { held = false }
        if (repeatCount > 0) return held
        val run = action
        held = run != null
        run?.invoke()
        return held
    }
}
