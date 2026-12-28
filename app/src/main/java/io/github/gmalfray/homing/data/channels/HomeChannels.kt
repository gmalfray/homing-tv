package io.github.gmalfray.homing.data.channels

import io.github.gmalfray.homing.data.reported
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.R
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem

/**
 * Publie les médias en cours de Homing sur l'accueil Android TV, par deux canaux :
 *  - une **chaîne** « Reprendre sur Homing » (Preview Channel), la vraie rangée visible sur le launcher
 *    Google TV, posée en chaîne par défaut ;
 *  - les entrées **Watch Next** (« Continuer à regarder »), honorées par l'Android TV classique et les
 *    autres appareils (le launcher Google TV, lui, réserve cette rangée à ses partenaires Engage).
 * La source est le onDeck de Plex. Chaque vignette ouvre directement Homing par deep-link.
 */
object HomeChannels {
    private const val TAG = "HomeChannels"
    private const val CHANNEL_ID = "homing-reprendre"
    private const val CHANNEL_NAME = "Reprendre sur Homing"
    private const val PREFS = "home_channels"
    private const val KEY_CHANNEL_ID = "channel_id"

    suspend fun sync(app: HomingApp) {
        val s = app.settings.current()
        if (!s.plexReady) {
            clearWatchNext(app)
            clearChannel(app)
            return
        }
        val deckResult = runCatching { app.plex.onDeck() }.reported("Chaînes Android TV · Reprendre Plex")
        deckResult.exceptionOrNull()?.let { android.util.Log.w(TAG, "onDeck KO", it) }
        // Réseau KO : on garde ce qui est déjà affiché plutôt que de tout effacer.
        val deck = deckResult.getOrNull()
            ?.filter { it.isPlayable && it.ratingKey.isNotBlank() }
            ?: return
        android.util.Log.i(TAG, "onDeck = ${deck.size} média(s) jouable(s)")

        syncChannel(app, s, deck)
        syncWatchNext(app, s, deck)
    }

    // --- Chaîne « Reprendre sur Homing » (rangée dédiée sur le launcher) ---

    private fun syncChannel(context: Context, s: AppSettings, deck: List<PlexItem>) {
        val channelId = runCatching { ensureChannel(context) }.getOrElse {
            android.util.Log.w(TAG, "chaîne KO", it); return
        }
        android.util.Log.i(TAG, "channelId=$channelId")

        val cr = context.contentResolver
        var inserts = 0
        val existing = HashMap<String, Long>()
        runCatching {
            cr.query(TvContractCompat.PreviewPrograms.CONTENT_URI, PreviewProgram.PROJECTION, null, null, null)
                ?.use { c ->
                    while (c.moveToNext()) {
                        val p = PreviewProgram.fromCursor(c)
                        if (p.channelId == channelId) p.internalProviderId?.let { existing[it] = p.id }
                    }
                }
        }

        val keep = HashSet<String>()
        for (item in deck) {
            keep += item.ratingKey
            val values = buildPreviewProgram(s, channelId, item).toContentValues()
            val id = existing[item.ratingKey]
            runCatching {
                if (id != null) {
                    cr.update(TvContractCompat.buildPreviewProgramUri(id), values, null, null)
                } else {
                    val uri = cr.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, values)
                    if (uri != null) inserts++ else android.util.Log.w(TAG, "insert null pour ${item.ratingKey}")
                }
            }.onFailure { android.util.Log.w(TAG, "programme chaîne KO ${item.ratingKey}", it) }
        }
        for ((pid, id) in existing) {
            if (pid !in keep) runCatching { cr.delete(TvContractCompat.buildPreviewProgramUri(id), null, null) }
        }
        android.util.Log.i(TAG, "chaîne : ${keep.size} visé(s), $inserts insert(s) OK, ${existing.size} existant(s)")
    }

    /**
     * Garantit une chaîne Homing unique et renvoie son id. On n'utilise pas `getAllChannels()` : la lib
     * androidx y plante (NPE) sur certaines chaînes du système. On lit juste les `_ID` (tous à nous, le
     * provider est cloisonné par paquet) et on mémorise notre id dans les préférences.
     */
    private fun ensureChannel(context: Context): Long {
        val helper = PreviewChannelHelper(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = ownChannelIds(context)
        val stored = prefs.getLong(KEY_CHANNEL_ID, -1L)

        val builder = PreviewChannel.Builder()
            .setDisplayName(CHANNEL_NAME)
            .setInternalProviderId(CHANNEL_ID)
            .setAppLinkIntentUri(Uri.parse("homing://open/home"))
        BitmapFactory.decodeResource(context.resources, R.drawable.banner)?.let { builder.setLogo(it) }

        val channelId: Long = if (stored > 0 && stored in ids) {
            helper.updatePreviewChannel(stored, builder.build())
            stored
        } else {
            val created = helper.publishDefaultChannel(builder.build())
            prefs.edit().putLong(KEY_CHANNEL_ID, created).apply()
            created
        }
        // Ménage : supprimer les éventuels doublons laissés par une version précédente.
        ids.filter { it != channelId }.forEach {
            runCatching { helper.deletePreviewChannel(it) }
        }
        return channelId
    }

    /** Les id des chaînes de cette app (lecture des seuls `_ID`, sans fromCursor qui peut planter). */
    private fun ownChannelIds(context: Context): List<Long> {
        val ids = ArrayList<Long>()
        runCatching {
            context.contentResolver.query(
                TvContractCompat.Channels.CONTENT_URI,
                arrayOf(TvContractCompat.Channels._ID), null, null, null,
            )?.use { c -> while (c.moveToNext()) ids.add(c.getLong(0)) }
        }
        return ids
    }

    private fun clearChannel(context: Context) {
        val helper = PreviewChannelHelper(context)
        ownChannelIds(context).forEach { runCatching { helper.deletePreviewChannel(it) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_CHANNEL_ID).apply()
    }

    private fun buildPreviewProgram(s: AppSettings, channelId: Long, item: PlexItem): PreviewProgram {
        val resume = (item.viewOffset ?: 0L) > 0L
        val imagePath = if (item.type == "episode") item.thumb ?: item.backdropPath else item.backdropPath ?: item.thumb
        val builder = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(
                if (item.type == "episode") TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE
                else TvContractCompat.PreviewPrograms.TYPE_MOVIE
            )
            .setTitle(item.displayTitle)
            .setInternalProviderId(item.ratingKey)
            .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            .setIntentUri(Uri.parse(deepLink(item, resume)))
        if (item.type == "episode") {
            builder.setEpisodeTitle(item.title)
            item.parentIndex?.let { builder.setSeasonNumber(it) }
            item.index?.let { builder.setEpisodeNumber(it) }
        }
        PlexClient.imageUrl(s, imagePath, 640, 360)?.let { builder.setPosterArtUri(Uri.parse(it)) }
        item.summary?.takeIf { it.isNotBlank() }?.let { builder.setDescription(it) }
        return builder.build()
    }

    // --- Watch Next (« Continuer à regarder » sur l'Android TV classique / autres appareils) ---

    private fun syncWatchNext(context: Context, s: AppSettings, deck: List<PlexItem>) {
        val cr = context.contentResolver
        val existing = HashMap<String, Long>()
        runCatching {
            cr.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)
                ?.use { c ->
                    while (c.moveToNext()) {
                        val p = WatchNextProgram.fromCursor(c)
                        p.internalProviderId?.let { existing[it] = p.id }
                    }
                }
        }
        val keep = HashSet<String>()
        for (item in deck) {
            keep += item.ratingKey
            val values = buildWatchNext(s, item).toContentValues()
            val id = existing[item.ratingKey]
            runCatching {
                if (id != null) cr.update(TvContractCompat.buildWatchNextProgramUri(id), values, null, null)
                else cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, values)
            }
        }
        for ((pid, id) in existing) {
            if (pid !in keep) runCatching { cr.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) }
        }
    }

    private fun clearWatchNext(context: Context) {
        val cr = context.contentResolver
        runCatching {
            cr.query(
                TvContractCompat.WatchNextPrograms.CONTENT_URI,
                arrayOf(TvContractCompat.WatchNextPrograms._ID), null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    cr.delete(TvContractCompat.buildWatchNextProgramUri(c.getLong(0)), null, null)
                }
            }
        }
    }

    private fun buildWatchNext(s: AppSettings, item: PlexItem): WatchNextProgram {
        val resume = (item.viewOffset ?: 0L) > 0L
        val imagePath = if (item.type == "episode") item.thumb ?: item.backdropPath else item.backdropPath ?: item.thumb
        val builder = WatchNextProgram.Builder()
            .setType(
                if (item.type == "episode") TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE
                else TvContractCompat.PreviewPrograms.TYPE_MOVIE
            )
            .setWatchNextType(
                if (resume) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
            )
            .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
            .setTitle(item.displayTitle)
            .setInternalProviderId(item.ratingKey)
            .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            .setIntentUri(Uri.parse(deepLink(item, resume)))
        if (item.type == "episode") {
            builder.setEpisodeTitle(item.title)
            item.parentIndex?.let { builder.setSeasonNumber(it) }
            item.index?.let { builder.setEpisodeNumber(it) }
        }
        PlexClient.imageUrl(s, imagePath, 640, 360)?.let { builder.setPosterArtUri(Uri.parse(it)) }
        item.summary?.takeIf { it.isNotBlank() }?.let { builder.setDescription(it) }
        if (resume) {
            val duration = item.duration ?: 0L
            if (duration > 0L) {
                builder.setDurationMillis(duration.toInt())
                builder.setLastPlaybackPositionMillis((item.viewOffset ?: 0L).coerceIn(0L, duration).toInt())
            }
        }
        return builder.build()
    }

    /** Reprise directe pour un titre commencé, fiche pour un prochain épisode non entamé. */
    private fun deepLink(item: PlexItem, resume: Boolean): String =
        if (resume) "homing://open/player/${item.ratingKey}/true"
        else "homing://open/details/${item.ratingKey}"
}
