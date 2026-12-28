package io.github.gmalfray.homing.data.launcher

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Une notification du système ou d'une app, telle que la liste de l'accueil l'affiche. */
data class SystemNotice(
    val key: String,
    val app: String,
    val icon: Drawable?,
    val title: String,
    val text: String?,
    val postedAt: Long,
    /** Faux pour une notification qu'Android garde en place : l'effacer serait sans effet. */
    val dismissible: Boolean,
    val open: PendingIntent?,
    /** Android la retire quand on l'ouvre depuis son propre volet : à faire nous-mêmes ici. */
    val removedOnOpen: Boolean,
)

/** Ce qui décide si une notification mérite d'être montrée. */
data class NoticeTraits(
    val groupKey: String,
    val groupSummary: Boolean = false,
    val media: Boolean = false,
    val recommendation: Boolean = false,
    val foregroundService: Boolean = false,
    /** Vient d'un outil de mise à jour : montré même s'il travaille en service. */
    val updater: Boolean = false,
    val silentMinimum: Boolean = false,
    val blank: Boolean = false,
)

/** Mise à jour du système : `fr.freebox.fbx8lc.fbxupdater` sur la Freebox, canal `system_update…` chez Google. */
fun isUpdater(pkg: String, channel: String?): Boolean =
    pkg.contains("updater", ignoreCase = true) || channel.orEmpty().contains("system_update", ignoreCase = true)

/**
 * Clés à montrer parmi [all]. Écartés : la musique (le mini lecteur s'en charge), les recommandations de
 * contenu, les services qui tournent (présents en permanence, sauf une mise à jour), les notifications d'importance minimale ou
 * sans texte, et l'en-tête d'un groupe dont les éléments sont déjà là.
 */
fun visibleNotices(all: Map<String, NoticeTraits>): Set<String> {
    val shown = all.filterValues { !it.media && !it.recommendation && (!it.foregroundService || it.updater) && !it.silentMinimum && !it.blank }
    val groupsWithItems = shown.values.filterNot { it.groupSummary }.mapTo(HashSet()) { it.groupKey }
    return shown.filterValues { !it.groupSummary || it.groupKey !in groupsWithItems }.keys
}

/**
 * Notifications en cours, alimentées par le service d'écoute (sur le fil principal, comme lui).
 * [flow] vaut null tant qu'Android n'a pas connecté le service : accès non donné, ou pas encore prêt.
 */
object SystemNotices {
    private val entries = HashMap<String, Pair<SystemNotice, NoticeTraits>>()
    private val apps = HashMap<String, Pair<String, Drawable?>>()
    private val state = MutableStateFlow<List<SystemNotice>?>(null)

    val flow: StateFlow<List<SystemNotice>?> = state.asStateFlow()

    fun reset(context: Context, active: List<StatusBarNotification>, ranking: RankingMap?) {
        entries.clear()
        active.forEach { put(context, it, ranking) }
        publish()
    }

    fun posted(context: Context, sbn: StatusBarNotification, ranking: RankingMap?) {
        put(context, sbn, ranking)
        publish()
    }

    fun removed(key: String) {
        entries.remove(key)
        publish()
    }

    fun disconnected() {
        entries.clear()
        state.value = null
    }

    private fun publish() {
        val shown = visibleNotices(entries.mapValues { it.value.second })
        state.value = entries.filterKeys { it in shown }.values.map { it.first }.sortedByDescending { it.postedAt }
    }

    private fun put(context: Context, sbn: StatusBarNotification, ranking: RankingMap?) {
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val rank = Ranking().takeIf { ranking?.getRanking(sbn.key, it) == true }
        val (app, icon) = apps.getOrPut(sbn.packageName) { describe(context, sbn) }
        val notice = SystemNotice(
            key = sbn.key,
            app = app,
            icon = icon,
            title = title.ifEmpty { text },
            text = text.takeIf { it.isNotEmpty() && title.isNotEmpty() },
            postedAt = sbn.postTime,
            dismissible = sbn.isClearable,
            open = n.contentIntent,
            removedOnOpen = n.flags and Notification.FLAG_AUTO_CANCEL != 0,
        )
        entries[sbn.key] = notice to NoticeTraits(
            groupKey = sbn.groupKey,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            media = extras.containsKey(Notification.EXTRA_MEDIA_SESSION) || n.category == Notification.CATEGORY_TRANSPORT,
            recommendation = n.category == Notification.CATEGORY_RECOMMENDATION,
            foregroundService = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            updater = isUpdater(sbn.packageName, n.channelId),
            silentMinimum = rank != null && rank.importance in 0..android.app.NotificationManager.IMPORTANCE_MIN,
            blank = title.isEmpty() && text.isEmpty(),
        )
    }

    /** Nom et icône de l'app. Depuis Android 11 un paquet peut nous être caché : la notification le décrit aussi. */
    private fun describe(context: Context, sbn: StatusBarNotification): Pair<String, Drawable?> {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(sbn.packageName, 0) }.getOrNull()
            ?: @Suppress("DEPRECATION") sbn.notification.extras.getParcelable<ApplicationInfo>(EXTRA_APP_INFO)
        val label = info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
        val icon = info?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() }
        return (label ?: "Système") to icon
    }

    /** Ouvre ce que la notification propose ; false si elle ne mène nulle part. */
    fun open(context: Context, notice: SystemNotice): Boolean {
        val intent = notice.open ?: return false
        return runCatching { intent.send(context, 0, null, null, null, null, launchOptions()) }
            .reported("Launcher · ouverture d'une notification").isSuccess
    }

    /** Depuis Android 14, l'app qui déclenche l'intention doit dire qu'elle lui prête son droit d'ouvrir un écran. */
    private fun launchOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle()
    }

    private const val EXTRA_APP_INFO = "android.appInfo"
}
