package io.github.gmalfray.homing.data.media

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.gmalfray.homing.data.launcher.SystemNotices

/**
 * Service d'écoute des notifications. Il sert à trois choses, comme le launcher Google (tvrecommendations) :
 *  1) donner le droit de lire les sessions média actives via MediaSessionManager (carte « en cours de lecture ») ;
 *  2) **arrêter** un lecteur en annulant sa notification média (`cancelNotification`) — ce qui coupe la lecture
 *     et libère le service de l'app, là où un `stop()` transport est ignoré par Spotify.
 *  3) fournir la liste des notifications du système à la cloche de l'accueil ([SystemNotices]).
 * L'utilisateur doit l'autoriser une fois dans l'accès aux notifications.
 */
class HomingNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        SystemNotices.reset(this, runCatching { activeNotifications }.getOrNull().orEmpty().toList(), currentRanking)
    }

    override fun onListenerDisconnected() = release()

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) =
        SystemNotices.posted(this, sbn, rankingMap)

    override fun onNotificationRemoved(sbn: StatusBarNotification) = SystemNotices.removed(sbn.key)

    private fun release() {
        if (instance !== this) return
        instance = null
        SystemNotices.disconnected()
    }

    private fun cancelFor(pkg: String) {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val fromApp = active.filter { it.packageName == pkg }
        // On vise la notification média (celle qui porte un MediaSession) ; sinon la première de l'app.
        val target: StatusBarNotification? =
            fromApp.firstOrNull { it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
                ?: fromApp.firstOrNull()
        target?.let { runCatching { cancelNotification(it.key) } }
    }

    companion object {
        @Volatile
        private var instance: HomingNotificationListener? = null

        /** Coupe le lecteur [pkg] en annulant sa notification média (comme le launcher Google). */
        fun cancelMediaFor(pkg: String) { instance?.cancelFor(pkg) }

        /** Efface les notifications [keys], comme depuis le volet d'Android. */
        fun dismiss(keys: List<String>) { instance?.runCatching { cancelNotifications(keys.toTypedArray()) } }
    }
}
