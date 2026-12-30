package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.inLanguage
import io.github.gmalfray.homing.data.indexer.recommendedRelease

/** Où en est une série de la bibliothèque : ses épisodes présents, et ceux déjà diffusés, par saison. */
data class ShowProgress(val owned: Map<Int, Set<Int>>, val aired: Map<Int, Set<Int>>) {

    /** Vrai si aucun épisode n'est dans la bibliothèque. */
    val isEmpty get() = owned.values.all { it.isEmpty() }

    /**
     * Parmi ces [releases], celles à proposer d'abord : celles du premier épisode qui manque. Un pack passe après
     * les épisodes seuls quand la saison est entamée, avant eux quand elle ne l'est pas. Vide si aucune n'apporte
     * quoi que ce soit de nouveau.
     */
    fun next(releases: List<Release>): List<Release> {
        if (isEmpty) return releases
        val ranked = releases.mapNotNull { release -> rank(releaseContent(release.title))?.let { it to release } }
        val first = ranked.minOfOrNull { it.first } ?: return emptyList()
        return ranked.filter { it.first == first }.map { it.second }
    }

    /** Vrai si toutes ces saisons ([seasons] null : toute la série) sont déjà au complet. */
    fun hasAll(seasons: IntRange?): Boolean = span(seasons).let { span -> span.isNotEmpty() && span.all(::complete) }

    /** Vrai si tout ce lot est déjà là. */
    fun hasAll(pack: ShowPack): Boolean = pack.episodes?.let { owned[pack.seasons?.first].orEmpty().containsAll(it.toList()) } ?: hasAll(pack.seasons)

    /** Vrai si au moins un épisode de ces saisons est déjà là. */
    fun hasSome(seasons: IntRange?): Boolean = span(seasons).any { !owned[it].isNullOrEmpty() }

    /** Vrai si cette release réunit plusieurs épisodes dont au moins un est déjà là. */
    fun hasPartOf(release: Release): Boolean {
        val content = releaseContent(release.title)
        val episodes = content.episodes ?: return hasSome(content.seasons)
        return episodes.first < episodes.last && owned[content.seasons?.first].orEmpty().any { it in episodes }
    }

    private fun span(seasons: IntRange?): List<Int> = seasons?.toList()
        // Une saison annoncée mais pas commencée ne manque pas encore.
        ?: (owned.keys + aired.keys).filter { it > 0 && (!owned[it].isNullOrEmpty() || !aired[it].isNullOrEmpty()) }

    /** Place de ce contenu dans l'ordre de la série, ou null s'il est déjà entièrement là. */
    private fun rank(content: ReleaseContent): Int? {
        val seasons = content.seasons
            ?: return LAST.takeIf { !hasAll(null) }
        if (seasons.first != seasons.last) return LAST.takeIf { seasons.any { !complete(it) } }
        val season = seasons.first
        val present = owned[season].orEmpty()
        val episodes = content.episodes
        // Épisodes spéciaux : utiles seulement quand rien d'autre ne manque.
        if (season == 0) return SPECIALS.takeIf { if (episodes == null) !complete(0) else episodes.any { it !in present } }
        if (episodes == null) return if (complete(season)) null else season * SEASON + if (present.isEmpty()) 0 else SEASON - 1
        return episodes.firstOrNull { it !in present }?.let { season * SEASON + it }
    }

    /** Saison au complet. Si on ignore ce qui a été diffusé, une saison entamée est tenue pour complète. */
    private fun complete(season: Int): Boolean {
        val present = owned[season].orEmpty()
        val known = aired[season].orEmpty()
        return if (known.isEmpty()) present.isNotEmpty() else present.containsAll(known)
    }

    private companion object {
        /** Écart entre deux saisons, au-delà du plus grand numéro d'épisode écrit dans une release. */
        const val SEASON = 1_001
        const val LAST = Int.MAX_VALUE - 1
        const val SPECIALS = Int.MAX_VALUE
    }
}

/**
 * Version recommandée d'une série. Déjà commencée ([progress]) : ce qui manque d'abord, voir [toContinue]. Sinon on
 * la prend par le début : la première saison entière, ou à défaut son premier épisode. La note ne départage que des
 * versions de même contenu, sans quoi l'épisode le plus partagé passerait devant la saison. Un pack sans source, ou
 * absent de la langue choisie, ne passe pas devant des épisodes qui conviennent.
 */
fun recommendedForShow(releases: List<Release>, progress: ShowProgress?, prefs: RecommendPrefs = RecommendPrefs()): Release? {
    if (progress != null && !progress.isEmpty) return toContinue(releases, progress, prefs)
    val shared = releases.filter { it.seeders > 0 }.ifEmpty { releases }
    val pool = shared.filter { inLanguage(it, prefs.language) }.ifEmpty { shared }
    val byStart = pool.groupBy { startOf(it.title) }
    val first = byStart.keys.minWithOrNull(compareBy({ it.season }, { it.size }, { it.episode })) ?: return null
    return recommendedRelease(byStart.getValue(first), prefs)
}

/**
 * Suite d'une série commencée : l'épisode qui manque, ou la saison entière s'il en manque au moins deux dans cette
 * saison. Elle reprend des épisodes déjà là, mais évite de les chercher un par un.
 */
private fun toContinue(releases: List<Release>, progress: ShowProgress, prefs: RecommendPrefs): Release? {
    val next = recommendedRelease(progress.next(releases), prefs) ?: return null
    val content = releaseContent(next.title)
    val season = content.seasons?.first?.takeIf { content.episodes != null } ?: return next
    val inSeason = releases.filter { releaseContent(it.title).seasons == season..season }
    val out = progress.aired[season].orEmpty() + inSeason.flatMap { releaseContent(it.title).episodes ?: IntRange.EMPTY }
    if ((out - progress.owned[season].orEmpty()).size < 2) return next
    val packs = inSeason.filter {
        releaseContent(it.title).episodes == null && it.seeders > 0 && (inLanguage(it, prefs.language) || !inLanguage(next, prefs.language))
    }
    return recommendedRelease(packs, prefs) ?: next
}

/** Où commence une release dans la série, et sa [size] : 0 une saison, 1 plusieurs saisons ou tout, 2 des épisodes. */
private data class Start(val season: Int, val size: Int, val episode: Int)

private fun startOf(title: String): Start {
    val content = releaseContent(title)
    val seasons = content.seasons ?: return if (announcesWholeShow(title)) Start(1, 1, 0) else Start(Int.MAX_VALUE, 1, 0)
    // Les épisodes spéciaux (saison 0) passent après les vraies saisons.
    val season = if (seasons.last == 0) Int.MAX_VALUE - 1 else seasons.first.coerceAtLeast(1)
    return when {
        content.episodes != null -> Start(season, 2, content.episodes.first)
        seasons.first == seasons.last -> Start(season, 0, 0)
        else -> Start(season, 1, 0)
    }
}

/** Ce que contient une release de série. Sans saison : toute la série. Sans épisode : la saison entière. */
internal data class ReleaseContent(val seasons: IntRange?, val episodes: IntRange?)

internal fun releaseContent(title: String): ReleaseContent {
    fun MatchResult.number(group: Int) = groupValues[group].toInt()
    fun one(number: Int) = number..number
    EPISODE_RANGE.find(title)?.takeIf { it.number(3) > it.number(2) }
        ?.let { return ReleaseContent(one(it.number(1)), it.number(2)..it.number(3)) }
    EPISODE.find(title)?.let { return ReleaseContent(one(it.number(1)), one(it.number(2))) }
    seasonRange(title)?.let { return ReleaseContent(it, null) }
    SEASON.find(title)?.let { return ReleaseContent(one(it.number(1)), null) }
    return ReleaseContent(null, null)
}
