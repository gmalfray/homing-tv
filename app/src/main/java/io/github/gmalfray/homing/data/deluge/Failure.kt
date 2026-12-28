package io.github.gmalfray.homing.data.deluge

/** Pourquoi un téléchargement n'aboutira sans doute pas, quand une autre version du même titre peut y remédier. */
enum class DownloadFailure { REFUSED, STALLED }

/** Sans rien recevoir pendant ce temps, un téléchargement est tenu pour bloqué : les sources d'un petit partage s'éteignent la nuit. */
const val STALLED_AFTER_S = 24 * 3600L

// Messages courants des trackers pour un torrent supprimé chez eux. « Host not found » n'en est pas un.
private val REFUSED = Regex(
    "(?i)un-?registered|not registered|(unknown|invalid) torrent|torrent\\b.*\\b(not found|not exist|does not exist|unknown|deleted|removed|introuvable|inconnu|supprim|n'existe|non enregistr)",
)

/** Temps passé sans rien recevoir, en secondes, borné au temps de marche : un torrent ajouté en pause n'est pas bloqué. */
val Torrent.idleTime: Long get() = if (idleSeconds < 0) activeSeconds else minOf(activeSeconds, idleSeconds)

/**
 * Échec de ce torrent, ou null. Jamais pour un torrent en pause ou en file, ni pour un fichier déjà reçu en entier
 * puis effacé par une purge. L'état « Error » de Deluge n'en est pas un non plus : il vient de la seedbox (disque
 * plein, droits), et une autre version y échouerait aussi. Pas plus qu'un tracker injoignable.
 */
fun failureOf(torrent: Torrent): DownloadFailure? = when {
    torrent.isComplete || torrent.wasComplete || torrent.state != "Downloading" || torrent.downloadRate > 0 -> null
    REFUSED.containsMatchIn(torrent.trackerStatus) -> DownloadFailure.REFUSED
    torrent.trackerStatus.startsWith("Error", ignoreCase = true) -> null
    torrent.idleTime >= STALLED_AFTER_S -> DownloadFailure.STALLED
    else -> null
}
