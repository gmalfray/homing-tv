package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.deluge.DelugeClient
import io.github.gmalfray.homing.data.deluge.DelugeException
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.deluge.failureOf
import io.github.gmalfray.homing.data.indexer.CAM
import io.github.gmalfray.homing.data.indexer.POOR_SOUND
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.indexer.coreTitleTokens
import io.github.gmalfray.homing.data.indexer.recommendedRelease
import io.github.gmalfray.homing.data.indexer.releaseYear
import io.github.gmalfray.homing.data.indexer.titleWords
import io.github.gmalfray.homing.data.indexer.versionKey
import io.github.gmalfray.homing.data.reported
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Remplace un téléchargement qui échoue (voir [failureOf]) par une autre version du même contenu.
 *
 * Rien n'est jamais retiré de Deluge ni effacé : l'ancien torrent est mis en pause, pour que les deux versions
 * n'arrivent pas ensemble sur un disque compté. Seuls les envois du suivi automatique, notés dans [file] par
 * l'appareil qui les a faits, sont remplacés d'office ; les autres le sont depuis « Téléchargements ».
 */
class OtherVersions(
    private val indexer: TorznabClient,
    private val deluge: DelugeClient,
    private val file: File,
    private val spacingMs: Long = 6_000L,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Un envoi du suivi. [tried] : versions déjà essayées, celle-ci comprise. [failingSince] : premier contrôle où il échouait. */
    @Serializable
    private data class Sent(val id: String, val tried: List<String>, val failingSince: Long? = null)

    private val lock = Mutex()
    private var sent: List<Sent>? = null

    /** Note un torrent que le suivi vient d'envoyer. */
    suspend fun sent(id: String, name: String) = lock.withLock { save(read().filterNot { it.id == id } + Sent(id, listOf(name))) }

    /** Remplace les envois du suivi en échec depuis au moins deux contrôles. Rend le nombre de versions envoyées. */
    suspend fun replaceFailed(settings: AppSettings): Int = lock.withLock {
        if (read().isEmpty() || !settings.delugeReady || !settings.indexerReady) return 0
        val torrents = runCatching { deluge.torrents() }.reported("Autre version · Deluge").getOrElse { return 0 }
        var replaced = 0
        for (entry in read()) {
            val torrent = torrents.firstOrNull { it.id == entry.id }
            // Retiré de Deluge à la main, terminé, ou une autre version est déjà là : plus rien à surveiller.
            if (torrent == null || torrent.isComplete || torrent.wasComplete || replacementOf(torrent, torrents) != null) {
                save(read() - entry)
                continue
            }
            if (failureOf(torrent) == null) {
                if (entry.failingSince != null) put(entry.copy(failingSince = null))
                continue
            }
            val since = entry.failingSince
            if (since == null) put(entry.copy(failingSince = now()))
            else if (now() - since >= CONFIRM_MS && entry.tried.size < MAX_VERSIONS && replace(settings, entry, torrent, torrents)) replaced++
        }
        replaced
    }

    /** Autre version de ce torrent à proposer, ou null si l'indexeur n'en a pas d'acceptable. [spacing] : attente avant chaque recherche. */
    suspend fun find(settings: AppSettings, torrent: Torrent, torrents: List<Torrent>, tried: List<String> = emptyList(), spacing: Long = 0): Release? {
        val names = tried + torrent.name + torrents.filter { sameContent(it.name, torrent.name) }.map { it.name }
        val title = titleWords(torrent.name).joinToString(" ")
        // Le numéro d'abord : les épisodes d'une longue série ne tiennent pas dans une réponse.
        val number = episodeKey(torrent.name) ?: SEASON.find(torrent.name)?.let { "S%02d".format(it.groupValues[1].toInt()) }
        for (query in listOfNotNull(number?.let { "$title $it" }, title)) {
            delay(spacing)
            recommendedRelease(otherVersions(torrent.name, indexer.search(settings, query), names), settings.recommend)?.let { return it }
        }
        return null
    }

    private suspend fun replace(settings: AppSettings, entry: Sent, torrent: Torrent, torrents: List<Torrent>): Boolean {
        val release = runCatching { find(settings, torrent, torrents, entry.tried, spacingMs) }.reported("Autre version · recherche").getOrNull() ?: return false
        val tried = entry.tried + release.title
        val id = runCatching {
            val name = release.title.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120) + ".torrent"
            deluge.addTorrent(name, indexer.downloadTorrent(release), torrent.folder.ifBlank { if (contentLabel(torrent.name) == null) settings.moviesPath else settings.showsPath }.ifBlank { null })
        }.reported("Autre version · envoi à Deluge").getOrElse {
            // Refusée par Deluge : la redemander à chaque contrôle n'y changerait rien.
            if (it is DelugeException) put(entry.copy(tried = tried))
            return false
        }
        save(read().filterNot { it.id == entry.id } + Sent(id, tried))
        runCatching { deluge.pause(torrent.id) }.reported("Autre version · pause de l'ancienne")
        return true
    }

    private suspend fun put(entry: Sent) = save(read().map { if (it.id == entry.id) entry else it })

    private suspend fun read(): List<Sent> = sent ?: withContext(Dispatchers.IO) {
        runCatching { AppJson.decodeFromString<List<Sent>>(file.readText()) }.getOrDefault(emptyList())
    }.also { sent = it }

    private suspend fun save(entries: List<Sent>) {
        sent = entries
        withContext(Dispatchers.IO) { runCatching { file.writeText(AppJson.encodeToString(entries)) }.reported("Autre version · écriture") }
    }

    companion object {
        /** Versions essayées au plus pour un même contenu, la première comprise. */
        const val MAX_VERSIONS = 3

        /** L'échec doit durer d'un contrôle à l'autre : un torrent tout juste relancé a droit à ce délai. */
        private const val CONFIRM_MS = 3 * 60 * 60 * 1000L
    }
}

/** Image ou son pris en salle. */
private fun fromTheater(name: String) = CAM.containsMatchIn(name) || POOR_SOUND.containsMatchIn(name)

/** Même titre, même année si elle est écrite, et même contenu : l'épisode, la saison ou le film. */
internal fun sameContent(a: String, b: String): Boolean {
    val title = coreTitleTokens(a)
    if (title.isEmpty() || title != coreTitleTokens(b) || contentLabel(a) != contentLabel(b)) return false
    val years = listOfNotNull(releaseYear(a), releaseYear(b))
    // L'année d'une série peut être celle de la saison.
    return contentLabel(a) != null || years.distinct().size < 2
}

/** Torrent de même contenu ajouté après [torrent] et non mis en pause : il l'a remplacé. */
internal fun replacementOf(torrent: Torrent, torrents: List<Torrent>): Torrent? =
    torrents.firstOrNull { it.id != torrent.id && it.timeAdded > torrent.timeAdded && (it.isComplete || it.state != "Paused") && sameContent(it.name, torrent.name) }

/**
 * Parmi [found], les autres versions du torrent [name] : même contenu, partagées, jamais essayées, et sans perdre au
 * change (une version française reste française, une copie propre ne devient pas une capture de cinéma).
 */
internal fun otherVersions(name: String, found: List<Release>, tried: List<String>): List<Release> {
    val done = tried.mapTo(HashSet()) { versionKey(it) }
    val original = found.firstOrNull { versionKey(it.title) == versionKey(name) }
    return found.filter { release ->
        release.seeders > 0 && versionKey(release.title) !in done && sameContent(release.title, name) &&
            (original?.tmdbId == null || release.tmdbId == null || release.tmdbId == original.tmdbId) &&
            (original?.category == null || release.category == null || release.isShow == original.isShow) &&
            (!isFrenchDub(name) || isFrenchDub(release.title)) &&
            (fromTheater(name) || !fromTheater(release.title))
    }
}
