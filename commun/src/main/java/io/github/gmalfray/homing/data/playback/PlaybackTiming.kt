package io.github.gmalfray.homing.data.playback

import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker

/** Un appui bref sur Gauche ou Droite. */
const val SEEK_STEP_MS = 10_000L

/** Durée d'affichage de la carte « Prochain épisode » avant l'enchaînement. */
const val UP_NEXT_MS = 20_000L

/** Vrai s'il faut demander « Toujours là ? » avant d'enchaîner : [chained] épisodes partis seuls, [idleMs] sans un geste. */
fun asksStillThere(chained: Int, idleMs: Long, hours: Int): Boolean = hours > 0 && chained > 0 && idleMs >= hours * 3_600_000L

/**
 * Durée de vidéo parcourue par seconde de touche maintenue : de plus en plus vite, mais jamais au point de traverser
 * la vidéo entière en moins de [FULL_SWEEP_S] secondes.
 */
fun holdSpeed(heldMs: Long, durationMs: Long): Long {
    val speed = when {
        heldMs < 1_500 -> 20L
        heldMs < 3_000 -> 60L
        heldMs < 5_000 -> 150L
        else -> 300L
    }
    return speed.coerceAtMost((durationMs / 1000 / FULL_SWEEP_S).coerceAtLeast(20L))
}

private const val FULL_SWEEP_S = 12L

/** Écart admis entre la fin d'un générique et celle du fichier : au-delà, il y a encore une scène derrière. */
private const val END_MARGIN_MS = 10_000L

/** Génériques repérés par Plex, sinon les chapitres de la seconde moitié qui en portent le nom. */
private fun PlexItem.credits(durationMs: Long): List<PlexMarker> =
    markers.filter { it.type == "credits" && it.end > it.start }.ifEmpty {
        chapters.filter { it.end > it.start && it.start > durationMs / 2 && CREDITS_NAME.containsMatchIn(it.tag) }
            .map { PlexMarker("credits", it.start, it.end) }
    }

internal fun PlexItem.hasCredits(durationMs: Long) = credits(durationMs).isNotEmpty()

private val CREDITS_NAME = Regex("credits?\\b|g[ée]n[ée]rique|\\boutro\\b|end titles", RegexOption.IGNORE_CASE)

/** Début du générique qui va jusqu'au bout du fichier, s'il est connu. */
fun PlexItem.finalCreditsStart(durationMs: Long): Long? =
    credits(durationMs).firstOrNull { durationMs > 0 && it.end >= durationMs - END_MARGIN_MS && it.start > durationMs / 2 }?.start

/** Générique à passer à cet instant : celui du début, ou un générique de fin suivi d'une scène. */
fun PlexItem.skippableAt(positionMs: Long, durationMs: Long): PlexMarker? =
    (listOfNotNull(introMarker) + credits(durationMs).filter { durationMs > 0 && it.end < durationMs - END_MARGIN_MS })
        .firstOrNull { positionMs >= it.start && positionMs < it.end }

/** Moment où l'épisode suivant se prépare à partir seul : au générique de fin s'il est connu, sinon [UP_NEXT_MS] avant la fin. */
fun PlexItem.upNextStart(durationMs: Long): Long =
    minOf(finalCreditsStart(durationMs) ?: Long.MAX_VALUE, (durationMs - UP_NEXT_MS).coerceAtLeast(0))

/**
 * Fin des dialogues d'après les sous-titres complets, ou null si on ne peut rien en dire. Le générique suit le plus
 * souvent dans les vingt secondes, mais une longue scène muette peut encore venir. Les traducteurs signent souvent
 * pendant le générique : une ou deux lignes isolées à la fin ne comptent pas.
 */
fun speechEnd(tracks: List<SubtitleTimes>, durationMs: Long): Long? {
    val ends = tracks.filter { !it.forced && it.starts.size >= FULL_TRACK_LINES }.map { track ->
        var last = track.starts.lastIndex
        for (i in last downTo last - SIGNATURE_LINES + 1) if (track.starts[i] - track.starts[i - 1] >= SIGNATURE_GAP_MS) last = i - 1
        track.starts[last] + LINE_MS
    }
    // La piste qui finit la première a le moins de lignes ajoutées, sauf si elle est incomplète.
    val latest = ends.maxOrNull() ?: return null
    return ends.filter { it >= latest - TRACKS_SPREAD_MS }.min().takeIf { it > durationMs * 3 / 4 && it < durationMs - UP_NEXT_MS }
}

/** Durée d'affichage de la carte après [speechEnd] : si c'était une scène muette, elle ne la cache pas longtemps. */
const val SUGGESTION_MS = 30_000L

private const val FULL_TRACK_LINES = 50
private const val SIGNATURE_LINES = 2
private const val SIGNATURE_GAP_MS = 20_000L
private const val TRACKS_SPREAD_MS = 90_000L

/** Temps laissé à la dernière réplique, dont l'index ne donne que le début, et au plan qui la suit. */
private const val LINE_MS = 8_000L
