package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock

/** Durée pendant laquelle la liste du service n'est pas redemandée. */
private const val LIST_MEMO_MS = 30_000L

/**
 * Une série ou un film tel qu'affiché dans l'écran Téléchargements auto, qu'elle vienne du magasin local ou du service central.
 */
data class SeriesEntry(
    val key: String,
    val title: String,
    val tmdbPoster: String?,
    val plexThumb: String?,
    val plexRatingKey: String?,
    val lastCheck: Long,
    val lastMessage: String,
    val ownerLabel: String?,
    val ownerAvatar: String?,
    val known: Set<String> = emptySet(),
    val addedAt: Long = 0,
    val baselinePending: Boolean = false,
)

/**
 * Point d'entrée unique du suivi des séries pour l'UI. Avec un service central configuré, la liste
 * du compte Plex fait foi, la même sur tous ses appareils ; sinon on reste sur le magasin local.
 * Le magasin local sert toujours de reflet des séries que CET appareil suit (bascule de la fiche, hors ligne).
 */
class TrackingRepository(
    private val settings: SettingsStore,
    private val store: TrackingStore,
    private val api: TrackingApi,
    private val shared: SharedLists,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Reflet local des séries suivies par cet appareil (pour la réactivité de la bascule « Téléchargement auto »). */
    val localFlow get() = store.flow

    /** Titres du compte sur le service, avec l'adresse de ce service. Null tant qu'il n'a pas répondu. */
    private val remote = MutableStateFlow<Pair<String, Set<String>>?>(null)

    /** Clés des titres suivis, sur cet appareil ou sur un autre du même compte. */
    val followedKeys: Flow<Set<String>> = combine(store.flow, remote, settings.flow) { local, shared, s ->
        local.map { it.key }.toSet() + shared?.takeIf { s.trackingReady && it.first == source(s) }?.second.orEmpty()
    }.distinctUntilChanged()

    private fun source(s: AppSettings) = "${s.trackingService}|${s.trackingAccount}"

    // Liste du service gardée quelques secondes, et une seule demande à la fois : le launcher, l'app et l'écran des
    // Téléchargements auto la demandent souvent coup sur coup.
    private val listLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var listMemo: Triple<String, Long, List<RemoteShow>>? = null

    private suspend fun remoteList(s: AppSettings, fresh: Boolean = false): List<RemoteShow> = listLock.withLock {
        val from = source(s)
        listMemo?.takeIf { !fresh && it.first == from && now() - it.second < LIST_MEMO_MS }?.let { return@withLock it.third }
        api.list(s).also { list ->
            listMemo = Triple(from, now(), list)
            remote.value = from to list.map { it.key }.toSet()
        }
    }

    /** Une écriture vers le service rend la liste gardée caduque. */
    fun forgetList() { listMemo = null }

    /** Liste brute du service, gardée quelques secondes (voir [remoteList]). */
    suspend fun serviceList(s: AppSettings): List<RemoteShow> = remoteList(s)

    private fun updateRemote(s: AppSettings, change: (Set<String>) -> Set<String>) =
        remote.update { if (it?.first == source(s)) it.first to change(it.second) else it }

    /** Dernière liste obtenue pendant la session, pour réafficher l'écran sans attendre. */
    @Volatile var lastEntries: List<SeriesEntry>? = null
        private set

    /** Liste à afficher dans Téléchargements auto : partagée si le service est prêt, locale sinon (ou en cas d'échec réseau). */
    suspend fun entries(fresh: Boolean = false): List<SeriesEntry> = loadEntries(fresh).also { lastEntries = it }

    private suspend fun loadEntries(fresh: Boolean): List<SeriesEntry> {
        val s = settings.current()
        if (!s.trackingReady) return store.current().map { it.toEntry() }
        return runCatching { remoteList(s, fresh) }.reported("Téléchargement auto · liste")
            .map { list -> list.map { it.toEntry(s) } }
            .getOrElse { store.current().map { it.toEntry() } }
    }

    /**
     * Migre vers le service les séries suivies localement mais absentes de la liste centrale (celle de ce
     * compte). Permet aux suivis d'avant la configuration du service de rejoindre la liste partagée.
     */
    suspend fun syncUp() {
        val s = settings.current()
        if (!s.trackingReady) return
        val known = runCatching { remoteList(s) }.reported("Téléchargement auto · synchronisation").getOrNull()?.map { it.key }?.toSet() ?: return
        store.current().forEach { show ->
            when {
                show.key in known -> markShared(show, s)
                // Titre retiré du service par un autre appareil, ou film téléchargé : le renvoyer le ferait suivre à nouveau.
                show.service == s.trackingService -> store.remove(show.key)
                else -> runCatching { share(s, show) }.reported("Téléchargement auto · envoi d'une série")
            }
        }
    }

    /**
     * Accorde l'adresse du service personnel entre les appareils du compte : un changement fait ici est annoncé
     * au service par défaut, sinon on reprend celui fait ailleurs. Service par défaut muet : rien ne change.
     */
    suspend fun syncService() {
        val s = settings.current()
        if (!s.copy(trackingUrl = "").trackingReady) return
        if (!s.trackingUrlShared) {
            runCatching { api.sharePersonalService(s) }.reported("Téléchargement auto · adresse du service").onSuccess {
                settings.update { if (it.trackingUrl == s.trackingUrl) it.copy(trackingUrlShared = true) else it }
            }
            return
        }
        runCatching { api.personalService(s) }.reported("Téléchargement auto · adresse du service").onSuccess { url ->
            // Un choix fait pendant l'appel l'emporte.
            settings.update { if (it.trackingUrlShared) it.copy(trackingUrl = url.orEmpty()) else it }
        }
    }

    /** Tient à jour la liste vue par les autres comptes du serveur Plex. */
    suspend fun publish() {
        val s = settings.current()
        if (!s.trackingReady || !api.sharingReady(s)) return
        runCatching { remoteList(s) }.reported("Téléchargement auto · liste à partager").onSuccess { list -> shared.publish(list.map { it.toShared() }) }
    }

    enum class Follow { DONE, FULL, OUTDATED, TAKEN }

    /**
     * Suit le titre. Service plein, trop ancien pour connaître les films, ou titre déjà pris par un autre compte du
     * serveur Plex : il n'est alors pas suivi.
     */
    suspend fun follow(show: TrackedShow): Follow {
        if (shared.check(show.key)?.taken == true) return Follow.TAKEN
        store.add(show)
        val s = settings.current()
        if (!s.trackingReady) return Follow.DONE
        val error = runCatching { share(s, show) }.reported("Téléchargement auto · suivre").exceptionOrNull()
        if (error == null) publish()
        val refused = when ((error as? HttpException)?.code) {
            409 -> Follow.FULL
            400 -> if (show.isMovie) Follow.OUTDATED else return Follow.DONE
            else -> return Follow.DONE
        }
        store.remove(show.key)
        return refused
    }

    /** Envoie un titre au service, avec ce que cet appareil en sait déjà s'il n'attend pas de ligne de base. */
    private suspend fun share(s: AppSettings, show: TrackedShow) {
        forgetList()
        api.follow(s, show)
        if (!show.baselinePending) api.reportState(s, show.key, show.known, false, message = show.lastMessage)
        markShared(show, s)
        updateRemote(s) { it + show.key }
    }

    private suspend fun markShared(show: TrackedShow, s: AppSettings) {
        if (show.service != s.trackingService) store.update(show.key) { it.copy(service = s.trackingService) }
    }

    suspend fun unfollow(key: String) {
        forgetList()
        store.remove(key)
        val s = settings.current()
        if (s.trackingReady) runCatching { api.unfollow(s, key) }.reported("Téléchargement auto · ne plus suivre").onSuccess {
            updateRemote(s) { it - key }
            publish()
        }
    }

    private fun RemoteShow.toShared() = SharedTitle(key, title, poster, addedAt)

    private fun TrackedShow.toEntry() =
        SeriesEntry(key, title, tmdbPoster, plexThumb, plexRatingKey, lastCheck, lastMessage, null, null, known, addedAt, baselinePending)

    private fun RemoteShow.toEntry(s: AppSettings) =
        SeriesEntry(key, title, poster, thumb, null, lastCheck, lastMessage, s.plexAccountName, s.plexAccountAvatar, known, addedAt, baselinePending)
}
