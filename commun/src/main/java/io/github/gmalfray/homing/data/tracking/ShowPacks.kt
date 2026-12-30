package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.indexer.Release

/**
 * Un lot à télécharger, avec les [versions] qui le proposent : la série entière ([seasons] null), des saisons entières
 * ([episodes] null) ou des épisodes d'une saison.
 */
data class ShowPack(val seasons: IntRange?, val versions: List<Release>, val episodes: IntRange? = null) {
    val label: String = when {
        seasons == null -> "Série entière"
        // Saison 0 : les épisodes spéciaux.
        seasons.last == 0 && episodes == null -> "Spéciaux"
        seasons.last == 0 && episodes != null && episodes.first == episodes.last -> "Spécial · Épisode ${episodes.first}"
        episodes != null && episodes.first == episodes.last -> "Saison ${seasons.first} · Épisode ${episodes.first}"
        episodes != null -> "Saison ${seasons.first} · Épisodes ${episodes.first} à ${episodes.last}"
        seasons.first == seasons.last -> "Saison ${seasons.first}"
        else -> "Saisons ${seasons.first} à ${seasons.last}"
    }

    /** Vrai si ce lot contient déjà tout [other]. */
    fun contains(other: ShowPack): Boolean {
        val mine = seasons ?: return true
        val theirs = other.seasons ?: return false
        if (theirs.first !in mine || theirs.last !in mine) return false
        return episodes == null || (other.episodes != null && other.episodes.first in episodes && other.episodes.last in episodes)
    }
}

/**
 * Saisons et série entières parmi ces [releases] : la série entière d'abord, puis les groupes de saisons, du plus
 * large au plus petit, puis chaque saison dans l'ordre. Un groupe qui couvre les [seasonCount] saisons est la série
 * entière. Un titre qui n'annonce ni saison ni intégrale est ignoré, faute de savoir ce qu'il contient.
 */
fun showPacks(releases: List<Release>, seasonCount: Int?): List<ShowPack> =
    releases.mapNotNull { release ->
        val content = releaseContent(release.title)
        val seasons = content.seasons
        when {
            content.episodes != null -> null
            seasons == null -> if (announcesWholeShow(release.title)) null to release else null
            seasons.first < seasons.last && seasons.first <= 1 && seasonCount != null && seasons.last >= seasonCount -> null to release
            else -> seasons to release
        }
    }
        .groupBy({ it.first }, { it.second })
        .map { (seasons, versions) -> ShowPack(seasons, versions) }
        .sortedWith(compareBy({ -(it.seasons?.count() ?: Int.MAX_VALUE) }, { it.seasons?.first ?: 0 }))

/** Épisodes proposés à l'unité, ou à quelques-uns, parmi ces [releases], dans l'ordre de la série. */
fun showEpisodes(releases: List<Release>): List<ShowPack> =
    releases.mapNotNull { release -> releaseContent(release.title).takeIf { it.episodes != null }?.let { it to release } }
        .groupBy({ it.first }, { it.second })
        .map { (content, versions) -> ShowPack(content.seasons, versions, content.episodes) }
        .sortedWith(compareBy({ it.seasons?.first }, { it.episodes?.first }, { it.episodes?.last }))
