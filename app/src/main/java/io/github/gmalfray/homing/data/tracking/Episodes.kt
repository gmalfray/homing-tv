package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.recommendedRelease

/**
 * Repérage d'épisode et filtre de langue pour le suivi automatique de séries.
 * Fonctions pures, sans réseau : c'est le cœur à ne pas se tromper, donc tout est testé à part.
 */

// Forme SxxEyy uniquement (standard des releases). On évite la forme « 1x04 », qui confond avec
// une résolution comme 1920x1080.
internal val EPISODE = Regex("(?i)\\bS(\\d{1,2})[ ._-]?E(\\d{1,3})\\b")

/** Clé normalisée d'un épisode à partir d'un titre de release, ex. « S01E04 », ou null. */
fun episodeKey(title: String): String? {
    val match = EPISODE.find(title) ?: return null
    val season = match.groupValues[1].toIntOrNull() ?: return null
    val episode = match.groupValues[2].toIntOrNull() ?: return null
    return "S%02dE%02d".format(season, episode)
}

fun episodeKey(season: Int, episode: Int): String = "S%02dE%02d".format(season, episode)

internal val EPISODE_RANGE = Regex("(?i)\\bS(\\d{1,2})[ ._-]?E(\\d{1,3})(?:[ ._]?-?[ ._]?E|-)(\\d{1,3})\\b")
internal val SEASON_RANGE = Regex("(?i)\\bS(\\d{1,2})[ ._]?-[ ._]?S?(\\d{1,2})\\b")
internal val SEASON = Regex("(?i)\\b(?:S|SAISON[ ._]?|SEASON[ ._]?)(\\d{1,2})\\b")
private val SEASONS_IN_WORDS = Regex("(?i)\\bSAISONS?[ ._]?(\\d{1,2})[ ._]?(?:-|à|a|au)[ ._]?(?:S|SAISON[ ._]?)?(\\d{1,2})\\b")
private val WHOLE_SHOW = Regex("(?i)\\b(?:INT[EÉ]GRALE?|COMPLETE)\\b")

/** Plusieurs saisons d'affilée dans une même release : « S01-S03 », « Saisons 1 à 3 », « S01.S02.S03 ». Sinon null. */
internal fun seasonRange(title: String): IntRange? {
    for (pattern in listOf(SEASON_RANGE, SEASONS_IN_WORDS)) {
        val (first, last) = pattern.find(title)?.destructured ?: continue
        if (last.toInt() > first.toInt()) return first.toInt()..last.toInt()
    }
    val listed = SEASON.findAll(title).map { it.groupValues[1].toInt() }.toSortedSet()
    return (listed.firstOrNull() ?: return null).rangeTo(listed.last()).takeIf { it.first < it.last && it.count() == listed.size }
}

/** Vrai si le titre annonce la série entière. */
internal fun announcesWholeShow(title: String): Boolean = WHOLE_SHOW.containsMatchIn(title)

/** Ce que contient une release de série, en clair : « Saison 3 · Épisode 4 », « Saison 3 », « Intégrale »… ou null. */
fun contentLabel(title: String): String? {
    fun MatchResult.number(group: Int) = groupValues[group].toInt()
    EPISODE_RANGE.find(title)?.takeIf { it.number(3) > it.number(2) }
        ?.let { return "Saison ${it.number(1)} · Épisodes ${it.number(2)} à ${it.number(3)}" }
    EPISODE.find(title)?.let { return "Saison ${it.number(1)} · Épisode ${it.number(2)}" }
    seasonRange(title)?.let { return "Saisons ${it.first} à ${it.last}" }
    SEASON.find(title)?.let { return "Saison ${it.number(1)}" }
    return if (announcesWholeShow(title)) "Intégrale" else null
}

private val FRENCH_DUB = setOf("FRENCH", "TRUEFRENCH", "VFF", "VF2", "VFI", "VF", "VOF")
private val QUEBEC = setOf("VFQ", "VOQ")

/**
 * Vrai si le titre annonce un doublage français de France (ou un MULTi), faux pour une version
 * québécoise (VFQ/VOQ), une VOSTFR ou une version sous-titrée seulement.
 */
fun isFrenchDub(title: String): Boolean {
    val tokens = title.uppercase().split(Regex("[^A-Z0-9]+"))
    if (tokens.any { it in QUEBEC }) return false
    return tokens.any { it in FRENCH_DUB || it.startsWith("MULTI") }
}

private val FRENCH_SUBS = setOf("VOSTFR", "VOST", "SUBFRENCH")

/** Vrai si le titre annonce une version originale sous-titrée en français. */
fun isFrenchSubbed(title: String): Boolean =
    title.uppercase().split(Regex("[^A-Z0-9]+")).any { it in FRENCH_SUBS }

/** Parmi des releases d'un même épisode, la meilleure version française, sinon null. */
fun bestFrenchRelease(releases: List<Release>): Release? =
    releases.filter { isFrenchDub(it.title) }.maxByOrNull { it.seeders }

/**
 * Face à une liste de releases et à un ensemble d'épisodes déjà connus, rend les épisodes nouveaux
 * avec leur meilleure version française (null si aucune version acceptable n'est encore dispo).
 * Les packs de saison et les titres sans numéro d'épisode sont ignorés.
 */
fun newEpisodes(releases: List<Release>, known: Set<String>): Map<String, Release?> {
    val byEpisode = releases.mapNotNull { release -> episodeKey(release.title)?.let { it to release } }
        .groupBy({ it.first }, { it.second })
    return byEpisode
        .filterKeys { it !in known && seasonKey(it) !in known }
        .toSortedMap()
        .mapValues { (_, group) -> bestFrenchRelease(group) }
}

/** Clé d'une saison prise en entier, écrite comme un épisode 0 : « S01E04 » → « S01E00 ». */
private fun seasonKey(episode: String) = episode.substringBefore('E') + "E00"

/**
 * Saisons entières à prendre pour une série suivie avant sa sortie : les plateformes publient souvent tout d'un coup.
 * Une saison dont on a déjà un épisode continue épisode par épisode. Vide pour les autres séries : leurs anciennes
 * saisons partiraient en téléchargement.
 */
fun newSeasons(releases: List<Release>, known: Set<String>): Map<String, Release> {
    if (TrackedShow.UNRELEASED !in known) return emptyMap()
    val started = known.map { seasonKey(it) }.toSet()
    return releases.filter { isFrenchDub(it.title) && it.seeders > 0 }
        .mapNotNull { release ->
            val content = releaseContent(release.title)
            val season = content.seasons?.takeIf { it.first == it.last && content.episodes == null }?.first ?: return@mapNotNull null
            episodeKey(season, 0) to release
        }
        .filter { (key, _) -> key !in started }
        .groupBy({ it.first }, { it.second })
        .toSortedMap()
        .mapNotNull { (key, group) -> recommendedRelease(group)?.let { key to it } }.toMap()
}

/** Tous les épisodes présents dans une liste de releases, quelle que soit la langue (pour la ligne de base). */
fun allEpisodeKeys(releases: List<Release>): Set<String> =
    releases.mapNotNull { episodeKey(it.title) }.toSet()

/**
 * Épisodes d'une saison proposés par l'indexeur mais pas déjà présents dans la bibliothèque, rendus
 * par numéro d'épisode croissant avec la meilleure version (VF d'abord, sinon le plus de seeders).
 * Sert la fiche série : montrer et proposer au téléchargement ce qui manque à la saison affichée.
 */
fun missingSeasonEpisodes(season: Int, ownedEpisodes: Set<Int>, releases: List<Release>): List<Pair<Int, Release>> {
    val prefix = "S%02d".format(season)
    return releases.mapNotNull { r -> episodeKey(r.title)?.let { it to r } }
        .filter { it.first.startsWith(prefix) }
        .groupBy({ it.first }, { it.second })
        .toSortedMap()
        .mapNotNull { (key, group) ->
            val number = key.substringAfter('E').toIntOrNull() ?: return@mapNotNull null
            if (number in ownedEpisodes) return@mapNotNull null
            val release = bestFrenchRelease(group) ?: group.maxByOrNull { it.seeders } ?: return@mapNotNull null
            number to release
        }
}
