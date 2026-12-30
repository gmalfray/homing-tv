package io.github.gmalfray.homing.data.deluge

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.reported
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Dernière liste de torrents lue, en mémoire et dans [file]. Elle ne vaut que pour le Deluge qui l'a donnée. */
internal class KnownDownloads(private val file: File) {

    @Serializable
    private data class Known(val server: String, val torrents: List<Torrent>)

    private var known: Known? = null
    private var loaded = false

    /** Torrents connus de [server], vide si aucun n'a jamais été lu. */
    suspend fun of(server: String): List<Torrent> {
        if (!loaded) {
            known = known ?: withContext(Dispatchers.IO) { runCatching { AppJson.decodeFromString<Known>(file.readText()) }.getOrNull() }
            loaded = true
        }
        return known?.takeIf { it.server == server }?.torrents.orEmpty()
    }

    /** L'avancement change toutes les trois secondes : le disque n'est touché que si un torrent arrive, part ou se termine. */
    suspend fun save(server: String, torrents: List<Torrent>) {
        val before = known
        known = Known(server, torrents)
        loaded = true
        if (before?.server == server && before.torrents.outline() == torrents.outline()) return
        withContext(Dispatchers.IO) {
            runCatching { file.writeText(AppJson.encodeToString(known)) }.reported("Deluge · dernier état connu")
        }
    }

    private fun List<Torrent>.outline() = mapTo(HashSet()) { it.id to it.isComplete }
}
