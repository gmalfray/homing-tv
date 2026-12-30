package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.ui.readable
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.SettingsStore
import io.github.gmalfray.homing.data.deluge.AlreadyInDelugeException
import io.github.gmalfray.homing.data.deluge.DelugeClient
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.indexer.releasesOf
import io.github.gmalfray.homing.data.indexer.filmToGrab
import io.github.gmalfray.homing.data.indexer.matchingDownload
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Vérifie les titres suivis et envoie à Deluge les nouveaux épisodes et les films sortis, en version française.
 * Le premier passage d'une série déjà diffusée ne fait qu'établir la ligne de base, sans téléchargement. Un film
 * quitte le suivi une fois téléchargé ; une série y reste.
 *
 * Quand le suivi centralisé est configuré, l'état fait foi côté service : on ne traite QUE les séries
 * dont ce compte Plex est propriétaire (les autres appareils ne grabbent pas), et on reporte l'état au
 * service au lieu du magasin local. Sans service configuré, on retombe sur le magasin local.
 */
class ShowTracker(
    private val settings: SettingsStore,
    private val indexer: TorznabClient,
    private val deluge: DelugeClient,
    private val store: TrackingStore,
    private val api: TrackingApi,
    private val repo: TrackingRepository,
    private val shared: SharedLists,
    private val tmdb: TmdbClient,
    private val otherVersions: OtherVersions,
    /** Ce titre est-il déjà dans la bibliothèque Plex ? */
    private val owned: suspend (TmdbItem, AppSettings) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // L'ouverture de l'app, la tâche périodique et « Tout vérifier » peuvent se croiser : un seul contrôle à la fois,
    // sinon le même épisode partirait deux fois.
    private val lock = Mutex()
    private var searches = 0
    /** Titres dont un autre compte du serveur Plex s'occupe déjà, avec son nom. Voir [SharedView.handled]. */
    private var handled = emptyMap<String, String?>()

    /**
     * Bilan d'un contrôle : épisodes et films mis en téléchargement, titres (ou envois) en échec, et la cause du dernier.
     * [elsewhere] : un autre appareil du compte s'en charge, rien n'a été contrôlé ici.
     */
    data class Outcome(val grabbed: Int = 0, val failures: Int = 0, val cause: Throwable? = null, val elsewhere: Boolean = false) {
        operator fun plus(other: Outcome) = Outcome(grabbed + other.grabbed, failures + other.failures, other.cause ?: cause)
    }

    /**
     * Ce qu'un contrôle change à un titre. [added] rejoint ses épisodes connus. [checked] faux : rien n'a été cherché.
     * [finished] : le film est là, il quitte le suivi. [restart] : la ligne de base sera refaite au prochain contrôle.
     */
    private data class Step(
        val message: String,
        val added: Set<String> = emptySet(),
        val grabbed: Int = 0,
        val failure: Throwable? = null,
        val checked: Boolean = true,
        val finished: Boolean = false,
        val restart: Boolean = false,
    )

    /** Contrôle tous les titres suivis. */
    suspend fun checkAll(): Outcome = lock.withLock {
        searches = 0
        val s = settings.current()
        // Avec plusieurs appareils sur le même compte, un seul doit télécharger : les autres se taisent.
        if (s.trackingReady && !s.downloaderDevice) return Outcome(elsewhere = true)
        val shows = runCatching { followed(s) }.reported("Téléchargement auto · liste").getOrElse { return Outcome(failures = 1, cause = it) }
        // Service de partage muet : on garde ce qu'il disait au dernier contrôle.
        if (s.trackingReady) shared.publish(shows.map { SharedTitle(it.key, it.title, it.tmdbPoster, it.addedAt) })?.let { handled = it.handled }
        shows.fold(Outcome()) { sum, show -> sum + check(s, show) }.also { otherVersions.replaceFailed(s) }
    }

    /** Retire du suivi les films envoyés à Deluge et arrivés depuis. Vrai s'il y en avait. */
    suspend fun removeDownloaded(): Boolean = lock.withLock {
        val s = settings.current()
        if (!s.delugeReady || (s.trackingReady && !s.downloaderDevice)) return false
        val sent = runCatching { followed(s) }.getOrDefault(emptyList()).filter { it.isMovie && TrackedShow.SENT in it.known }
        sent.count { show -> film(s, show).finished.also { if (it) repo.unfollow(show.key) } } > 0
    }

    /** Titres dont cet appareil s'occupe : ceux du compte sur le service, sinon ceux du magasin local. */
    private suspend fun followed(s: AppSettings): List<TrackedShow> {
        if (!s.trackingReady) return store.current()
        return repo.serviceList(s).filter { it.owner == s.trackingAccount }.map {
            TrackedShow(
                key = it.key, title = it.title, tmdbId = it.tmdbId, tmdbPoster = it.poster, addedAt = it.addedAt, baselinePending = it.baselinePending,
                known = it.known, lastCheck = it.lastCheck, lastMessage = it.lastMessage,
            )
        }
    }

    private suspend fun check(s: AppSettings, show: TrackedShow): Outcome {
        val step = when {
            !s.indexerReady || !s.delugeReady -> if (s.trackingReady) return Outcome() else Step("Indexeur ou Deluge non configuré")
            show.isMovie -> film(s, show)
            else -> episodes(s, show)
        }
        if (step.finished) repo.unfollow(show.key) else save(s, show, step)
        return Outcome(step.grabbed, if (step.failure != null) 1 else 0, step.failure)
    }

    private suspend fun save(s: AppSettings, show: TrackedShow, step: Step) {
        // Rien de neuf sur un film qui attend sa sortie : pas d'écriture, les quotas du service sont comptés.
        if (!step.checked && step.added.isEmpty() && step.message == show.lastMessage) return
        // Une recherche ou un réglage en échec laisse la ligne de base à établir.
        val baselinePending = step.restart || show.baselinePending && (step.failure != null || !s.indexerReady || !s.delugeReady)
        val lastCheck = if (step.checked) now() else null
        if (s.trackingReady) {
            repo.forgetList()
            runCatching { api.reportState(s, show.key, step.added.ifEmpty { null }, baselinePending, lastCheck, step.message) }
                .reported("Téléchargement auto · envoi de l'état")
        } else {
            store.update(show.key) {
                it.copy(known = it.known + step.added, baselinePending = baselinePending, lastCheck = lastCheck ?: it.lastCheck, lastMessage = step.message)
            }
        }
    }

    private suspend fun episodes(s: AppSettings, show: TrackedShow): Step {
        if (show.known == setOf(TrackedShow.UNRELEASED)) {
            detail(s, MediaKind.TV, show)?.firstRelease?.takeIf { it.isAfter(LocalDate.now()) }
                ?.let { return Step(TrackedShow.releaseMessage(it), checked = false) }
        }
        // Un autre compte récupère cette série : s'il l'arrête un jour, on repartira des épisodes sortis d'ici là.
        if (show.key in handled) return Step(takenLabel(handled[show.key]), checked = false, restart = true)
        val releases = runCatching { showReleases(search(s, show.title), show.tmdbId, show.key, show.title) }
            .reported("Téléchargement auto · recherche indexeur").getOrElse { return Step("Recherche impossible. ${it.readable()}", failure = it) }

        if (show.baselinePending) {
            val baseline = allEpisodeKeys(releases)
            return Step("Activé · ${(show.known + baseline).size} épisode(s) déjà connu(s), on guette la suite", added = baseline)
        }

        val seasons = newSeasons(releases, show.known)
        val candidates = newEpisodes(releases, show.known + seasons.keys)
        val grabbed = mutableListOf<String>()
        val present = mutableListOf<String>()
        var failure: Throwable? = null
        for ((key, release) in (seasons.entries + candidates.entries).filter { it.value != null }.take(MAX_PER_RUN)) {
            runCatching { send(release!!, s.showsPath) }.reported("Téléchargement auto · envoi à Deluge")
                .onSuccess { added -> if (added) grabbed += key else present += key }.onFailure { failure = it }
        }

        val pendingNoFrench = candidates.count { it.value == null }
        val message = when {
            grabbed.isNotEmpty() -> "En téléchargement : ${episodeNames(grabbed)}"
            failure != null -> "Envoi à Deluge impossible. ${failure?.readable()}"
            present.isNotEmpty() -> "Déjà dans Deluge : ${episodeNames(present)}"
            pendingNoFrench > 0 -> "$pendingNoFrench épisode(s) dispo(s) mais pas en français pour l'instant"
            releases.isEmpty() && TrackedShow.UNRELEASED in show.known && show.known.size == 1 -> "Pas encore disponible"
            else -> "À jour, rien de nouveau"
        }
        return Step(message, (grabbed + present).toSet(), grabbed.size, failure)
    }

    private fun episodeNames(keys: List<String>) =
        keys.sorted().joinToString(", ") { if (it.endsWith("E00")) "saison ${it.drop(1).take(2).toInt()}" else it }

    /** Fiche TMDb, relue à chaque contrôle : une date de sortie se décale souvent. Null si elle manque. */
    private suspend fun detail(s: AppSettings, kind: MediaKind, show: TrackedShow): TmdbItem? {
        val id = (show.tmdbId ?: TrackedShow.tmdbIdOf(show.key))?.takeIf { s.tmdbReady } ?: return null
        return runCatching { tmdb.detail(kind, id, fresh = true) }.reported("Téléchargement auto · TMDb").getOrNull()
    }

    private suspend fun film(s: AppSettings, show: TrackedShow): Step {
        val item = detail(s, MediaKind.MOVIE, show)
        val titles = listOfNotNull(show.title, item?.displayTitle, item?.originalTitle).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (item != null && runCatching { owned(item, s) }.getOrDefault(false)) return Step("Dans ta bibliothèque", finished = true)

        val torrents = runCatching { deluge.torrents() }.reported("Téléchargement auto · Deluge")
            .getOrElse { return Step("Deluge ne répond pas. ${it.readable()}", failure = it) }
            // Un torrent d'avant le suivi est celui d'un autre film du même nom.
            // Sauf si un autre compte s'en chargeait : le sien est le bon.
            .filter { show.lastMessage.startsWith(TAKEN_PREFIX) || it.timeAdded * 1000 >= show.addedAt - CLOCK_MARGIN_MS }
        val sent = TrackedShow.SENT in show.known
        val torrent = matchingDownload(torrents, titles, item?.year)
            // Trouvé par son identifiant, un film peut porter un autre nom dans Deluge que sur sa fiche.
            ?: if (sent) torrents.firstOrNull { sameName(it.name, show.lastMessage.removePrefix(SENT_MESSAGE).removePrefix(PRESENT_MESSAGE)) } else null
        if (torrent?.isComplete == true) return Step("Téléchargé", finished = true)
        if (torrent != null) return Step(if (sent) show.lastMessage else SENT_MESSAGE + torrent.name, added = setOf(TrackedShow.SENT) - show.known, checked = false)
        // Envoyé, puis disparu de Deluge : terminé et rangé, ou retiré exprès. Dans les deux cas on ne le reprend pas.
        if (sent) return Step("Téléchargé", finished = true)

        if (item != null) {
            val date = item.firstRelease
            if (date == null || date.isAfter(LocalDate.now())) return Step(TrackedShow.releaseMessage(date), checked = false)
        }
        if (show.key in handled) return Step(takenLabel(handled[show.key]), checked = false)
        val releases = runCatching {
            titles.firstNotNullOfOrNull { title ->
                releasesOf(search(s, title), show.tmdbId, MediaKind.MOVIE, titles, item?.year).ifEmpty { null }
            }.orEmpty()
        }.reported("Téléchargement auto · recherche indexeur").getOrElse { return Step("Recherche impossible. ${it.readable()}", failure = it) }
        val release = filmToGrab(releases)
            ?: return Step(if (releases.isEmpty()) "Sorti, pas encore disponible" else "Disponible, mais pas encore en bonne version française")
        val added = runCatching { send(release, s.moviesPath) }.reported("Téléchargement auto · envoi à Deluge")
            .getOrElse { return Step("Envoi à Deluge impossible. ${it.readable()}", failure = it) }
        return Step((if (added) SENT_MESSAGE else PRESENT_MESSAGE) + release.title, added = setOf(TrackedShow.SENT), grabbed = if (added) 1 else 0)
    }

    /** Même nom, aux séparateurs et à l'extension près. */
    private fun sameName(torrent: String, release: String): Boolean {
        fun words(name: String) = name.lowercase().replace(Regex("\\.(mkv|mp4|avi|torrent)$"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return words(torrent) == words(release)
    }

    /** Faux si Deluge avait déjà ce torrent : rien à renvoyer, ni à remplacer d'office, il a pu être ajouté à la main. */
    private suspend fun send(release: Release, folder: String): Boolean {
        val torrent = indexer.downloadTorrent(release)
        val name = release.title.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120) + ".torrent"
        val id = try {
            deluge.addTorrent(name, torrent, folder.ifBlank { null })
        } catch (e: AlreadyInDelugeException) {
            return false
        }
        otherVersions.sent(id, release.title)
        return true
    }

    /** L'indexeur refuse les longues rafales : passé les premières recherches, elles sont espacées. */
    private suspend fun search(s: AppSettings, title: String): List<Release> {
        if (++searches > BURST) delay(SPACING_MS)
        return indexer.search(s, title)
    }

    companion object {
        /** Garde-fou : jamais plus de ce nombre d'épisodes ou de saisons récupérés par série et par passage. */
        const val MAX_PER_RUN = 5
        private const val SENT_MESSAGE = "En téléchargement · "
        private const val PRESENT_MESSAGE = "Déjà dans Deluge · "
        private const val BURST = 10
        private const val SPACING_MS = 6_000L
        /** Écart toléré entre l'horloge de la seedbox et celle de l'appareil. */
        private const val CLOCK_MARGIN_MS = 10 * 60 * 1000L
    }
}

/**
 * Parmi les résultats d'une recherche par nom, ceux de la série suivie : sans ce tri, un épisode d'une série au
 * nom proche partirait en téléchargement. L'identifiant TMDb se lit dans la clé quand il n'est pas donné à part.
 */
internal fun showReleases(found: List<Release>, tmdbId: Int?, key: String, title: String): List<Release> =
    releasesOf(found, tmdbId ?: key.substringAfter("tmdb:", "").toIntOrNull(), MediaKind.TV, listOf(title), year = null)
