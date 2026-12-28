package io.github.gmalfray.homing.data.indexer

import io.github.gmalfray.homing.data.RecentMap
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem

import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.tracking.isFrenchDub
import kotlin.math.abs
import io.github.gmalfray.homing.data.tracking.isFrenchSubbed

/**
 * Choix d'une release « recommandée » à télécharger en un geste, sans avoir à comparer toute la
 * liste. On vise le meilleur compromis pour un visionnage sur Plex : par défaut, version française,
 * 1080p de préférence, une bonne source, et on écarte les captures de cinéma. La langue, la qualité et
 * les Remux se règlent ([RecommendPrefs]). Fonction pure, testée à part.
 */

enum class RecommendLanguage(val label: String) {
    FRENCH("Français"),
    SUBTITLED("VOSTFR"),
    ANY("Toutes"),
}

/** Résolution préférée. Les autres restent proposées, dans l'ordre de [scores], quand elle manque. */
enum class RecommendQuality(val label: String, internal val scores: QualityScores) {
    HD("720p", QualityScores(p720 = 30.0, p1080 = 24.0, p2160 = 18.0)),
    FULL_HD("1080p", QualityScores(p720 = 18.0, p1080 = 30.0, p2160 = 24.0)),
    UHD("4K", QualityScores(p720 = 18.0, p1080 = 24.0, p2160 = 30.0)),
}

internal class QualityScores(val p720: Double, val p1080: Double, val p2160: Double)

/** Critères de la version recommandée, choisis dans les Réglages. */
data class RecommendPrefs(
    val language: RecommendLanguage = RecommendLanguage.FRENCH,
    val quality: RecommendQuality = RecommendQuality.FULL_HD,
    /** Un Remux (copie du disque sans compression) passe après une version plus légère de même qualité. */
    val avoidRemux: Boolean = true,
)

internal val CAM = Regex("(?i)\\b(CAM|CAMRIP|TS|TELESYNC|TC|TELECINE|SCR|SCREENER|HDCAM|HDTS)\\b")
/** Son repris en salle ou au micro : l'image peut être bonne, pas le doublage. */
internal val POOR_SOUND = Regex("(?i)\\b(MD|LD|HDTC|HQCAM)\\b")
private val MULTI = Regex("(?i)\\bMULTI")

fun recommendedRelease(releases: List<Release>, prefs: RecommendPrefs = RecommendPrefs()): Release? {
    if (releases.isEmpty()) return null
    val downloadable = releases.filter { it.seeders > 0 }
    val pool = downloadable.ifEmpty { releases }
    return pool.maxByOrNull { releaseScore(it, prefs) }
}

/**
 * Version à prendre d'office pour un film suivi, ou null s'il faut encore attendre : doublée en français, partagée
 * par quelqu'un, et jamais filmée ou enregistrée en salle.
 */
fun filmToGrab(releases: List<Release>): Release? = recommendedRelease(
    releases.filter { isFrenchDub(it.title) && it.seeders > 0 && !CAM.containsMatchIn(it.title) && !POOR_SOUND.containsMatchIn(it.title) },
)

/** Vrai si cette release convient à la [language] choisie. Un MULTi contient aussi la VO. */
internal fun inLanguage(release: Release, language: RecommendLanguage): Boolean = when (language) {
    RecommendLanguage.FRENCH -> isFrenchDub(release.title)
    RecommendLanguage.SUBTITLED -> isFrenchSubbed(release.title) || MULTI.containsMatchIn(release.title)
    RecommendLanguage.ANY -> true
}

/** Note d'une release : plus c'est haut, meilleur est le compromis pour un téléchargement par défaut. */
fun releaseScore(release: Release, prefs: RecommendPrefs = RecommendPrefs()): Double {
    val t = release.title.uppercase()
    var score = 0.0
    val multi = MULTI.containsMatchIn(t)
    when (prefs.language) {
        RecommendLanguage.FRENCH -> {
            if (isFrenchDub(release.title)) score += 100.0
            if (multi) score += 15.0
        }
        // Un MULTi contient aussi la VO : bon second choix, derrière toute vraie VOSTFR.
        RecommendLanguage.SUBTITLED -> score += if (isFrenchSubbed(release.title)) 100.0 else if (multi) 60.0 else 0.0
        RecommendLanguage.ANY -> Unit
    }
    val quality = prefs.quality.scores
    score += when {
        "1080P" in t -> quality.p1080
        "2160P" in t || "4K" in t || "UHD" in t -> quality.p2160
        "720P" in t -> quality.p720
        else -> 8.0
    }
    if (prefs.avoidRemux && "REMUX" in t) score -= 6.0
    if (CAM.containsMatchIn(t)) score -= 90.0 // mauvaise source, à éviter
    if (release.freeleech) score += 3.0
    score += minOf(release.seeders, 200) * 0.05
    return score
}

private val TITLE_STOPWORDS = setOf(
    "les", "le", "la", "un", "une", "des", "de", "du", "au", "aux", "en", "dans", "et",
    "the", "and", "of", "a", "partie", "part", "vol", "saison", "season", "integrale",
)

/** Tokens significatifs d'un titre : mots d'au moins 3 lettres ou nombres, sans les mots vides. */
private fun titleTokens(title: String): Set<String> =
    java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
        .split(Regex("[^a-z0-9]+"))
        .filter { it.isNotEmpty() && (it.length >= 3 || it.all(Char::isDigit)) }
        .filterNot { it in TITLE_STOPWORDS }
        .toSet()

private val POSSESSIVE = Regex("(?i)['’]s\\b")

/** Mots de chacun de ces titres. « Bluey's Big Play » s'écrit aussi « Blueys.Big.Play » dans un nom de release. */
private fun wantedTitles(titles: List<String>): List<Set<String>> =
    titles.flatMap { listOf(it, it.replace(POSSESSIVE, "s")) }.map { titleTokens(it) }.filter { it.isNotEmpty() }.distinct()

/**
 * Mots de métadonnées qui, dans un nom de release, marquent la fin du titre : année, saison,
 * résolution, langue, source, codec, audio, HDR, édition. Tout ce qui précède est le titre.
 */
private val RELEASE_NOISE = setOf(
    "multi", "french", "truefrench", "vff", "vfi", "vfq", "vf2", "vf", "vof", "vo", "vostfr", "vost",
    "subfrench", "english", "eng",
    "2160p", "1080p", "720p", "576p", "480p", "4k", "uhd",
    "bluray", "brrip", "bdrip", "web", "webrip", "webdl", "hdtv", "hdlight", "dvdrip", "dvd", "remux",
    "hdrip", "amzn", "nf", "dsnp", "atvp", "hmax", "pcok", "iso",
    "x264", "x265", "h264", "h265", "hevc", "avc", "xvid", "divx",
    "ac3", "eac3", "aac", "dts", "truehd", "atmos", "flac",
    "hdr", "hdr10", "dv", "dolby",
    "extended", "unrated", "integrale", "remastered", "final",
)
private val YEAR_OR_SEASON = Regex("^((19|20)\\d{2}|s\\d{1,2}(e\\d{1,3})?|\\d{1,2}x\\d{1,3})$")

/** Mots du titre d'une release : tout ce qui précède la première métadonnée (année, qualité, langue…). */
internal fun coreTitleTokens(name: String): Set<String> = coreTitles.getOrPut(name) { readCoreTitle(name) }

/** Noms déjà lus : les torrents de Deluge reviennent toutes les trois secondes, avec les mêmes noms. */
private val coreTitles = RecentMap<String, Set<String>>(5_000)
private val ACCENTS = Regex("\\p{Mn}+")
private val SEPARATORS = Regex("[^a-z0-9]+")

private fun readCoreTitle(name: String): Set<String> =
    titleWords(name).filter { it.length >= 3 || it.all(Char::isDigit) }.filterNot { it in TITLE_STOPWORDS }.toSet()

/** Les mots d'un nom de release placés avant la première métadonnée, sans accents, dans l'ordre. */
internal fun titleWords(name: String): List<String> {
    val words = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
        .replace(ACCENTS, "")
        .lowercase()
        .split(SEPARATORS)
        .filter { it.isNotEmpty() }
    val boundary = words.indices.firstOrNull { i ->
        val next = words.getOrNull(i + 1)
        when (val word = words[i]) {
            in RELEASE_NOISE -> true
            // Écrits en toutes lettres, ces mots peuvent aussi être dans le titre : la suite tranche.
            "saison", "saisons", "season" -> next?.toIntOrNull() != null
            "complete" -> next == null || next in RELEASE_NOISE || YEAR_OR_SEASON.matches(next)
            else -> YEAR_OR_SEASON.matches(word)
        }
    } ?: -1
    return if (boundary > 0) words.subList(0, boundary) else words
}

/**
 * Celles de ces [releases] qui sont bien [item], des plus partagées aux moins partagées. Même règle pour la
 * fiche et pour la pastille « à télécharger » : elles ne peuvent pas se contredire.
 */
internal fun releasesOf(releases: List<Release>, item: TmdbItem): List<Release> =
    releasesOf(releases, item.id, item.kind, listOfNotNull(item.displayTitle, item.originalTitle, item.originalName), item.year)

/**
 * Par identifiant TMDb quand la release et le titre en ont un : une release identifiée comme un autre titre est
 * écartée, même au nom proche (« Dune » pour « Dune 3 »). Sinon par le titre exact et, pour un film, l'année
 * si elle est écrite (celle d'une série peut être l'année de la saison).
 */
internal fun releasesOf(releases: List<Release>, tmdbId: Int?, kind: MediaKind, titles: List<String>, year: Int?): List<Release> {
    val wanted = wantedTitles(titles)
    return releases.filter { release ->
        val sameKind = release.category == null || release.isShow == (kind == MediaKind.TV)
        sameKind && if (tmdbId != null && release.tmdbId != null) {
            release.tmdbId == tmdbId.toString()
        } else {
            val written = releaseYear(release.title).takeIf { kind == MediaKind.MOVIE }
            coreTitleTokens(release.title) in wanted && (written == null || year == null || written == year)
        }
    }.sortedByDescending { it.seeders }
}

private val YEAR_TOKEN = Regex("^(19|20)\\d{2}$")

/** Année de sortie lue dans un nom de release (« Runner.2024.1080p » → 2024), null si absente. */
internal fun releaseYear(name: String): Int? {
    return java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
        .split(Regex("[^a-z0-9]+"))
        .firstOrNull { YEAR_TOKEN.matches(it) }
        ?.toIntOrNull()
}

/**
 * Parmi les torrents de Deluge, celui qui correspond à la fiche. On isole le cœur du titre du torrent
 * (les mots avant l'année, la saison, la qualité ou la langue) et on exige une égalité exacte avec un
 * des titres candidats (FR ou original). Égalité, et non inclusion : sans quoi « Runner » s'associerait
 * à « Blade Runner », et la liste Deluge couvre tous les téléchargements passés.
 *
 * [year] désambiguïse les homonymes : si le torrent ET la fiche portent une année et qu'elles diffèrent,
 * ce n'est pas la même œuvre (il existe plusieurs films « Runner »), on écarte. Si l'année manque d'un
 * côté, on garde la correspondance par titre seul. On privilégie un téléchargement en cours, puis le plus
 * récent ; un torrent en pause passe en dernier, une autre version l'a sans doute remplacé. Rend null si rien
 * ne correspond.
 *
 * [known] : identifiants des torrents dont on sait déjà qu'ils sont ce titre, quel que soit leur nom.
 */
fun matchingDownload(torrents: List<Torrent>, titles: List<String>, year: Int? = null, known: Set<String> = emptySet()): Torrent? {
    val wanted = wantedTitles(titles)
    if (wanted.isEmpty() && known.isEmpty()) return null
    val matches = torrents.filter { torrent ->
        if (torrent.id in known) return@filter true
        val core = coreTitleTokens(torrent.name)
        if (core.isEmpty() || core !in wanted) return@filter false
        val ty = releaseYear(torrent.name)
        year == null || ty == null || ty == year
    }
    return matches.minWithOrNull(CURRENT_FIRST)
}

private val CURRENT_FIRST = compareBy<Torrent>({ if (it.isComplete) 1 else if (it.state == "Paused") 2 else 0 }, { -it.timeAdded })

/**
 * Celles des [releases] qui sont déjà parmi les [torrents] de Deluge. Le nom du torrent n'est pas toujours celui de
 * l'indexeur : à défaut du même nom, le même film, le même groupe et la même taille, à 1 % près, désignent la même
 * version. Sans le film, un tout autre titre du même groupe et du même poids passerait pour cette version.
 */
internal fun releasesAlreadySent(releases: List<Release>, torrents: List<Torrent>): Set<Release> = sentVersions(releases, torrents).keys

/** Chaque version déjà envoyée, avec les identifiants de ses torrents : la même règle que [releasesAlreadySent]. */
internal fun sentVersions(releases: List<Release>, torrents: List<Torrent>): Map<Release, Set<String>> {
    if (releases.isEmpty() || torrents.isEmpty()) return emptyMap()
    val names = torrents.groupBy { versionKey(it.name) }
    val titles = releases.mapTo(HashSet()) { coreTitleTokens(it.title) }
    val sameTitle = torrents.filter { coreTitleTokens(it.name) in titles }.groupBy { releaseGroup(it.name)?.lowercase() }
    return releases.associateWith { release ->
        val group = releaseGroup(release.title)?.lowercase()
        val year = releaseYear(release.title)
        val twins = if (group == null || release.sizeBytes <= 0) emptyList() else sameTitle[group].orEmpty().filter { torrent ->
            val written = releaseYear(torrent.name)
            (year == null || written == null || year == written) && abs(torrent.totalSize - release.sizeBytes) <= release.sizeBytes / 100
        }
        (names[versionKey(release.title)].orEmpty() + twins).mapTo(HashSet()) { it.id }
    }.filterValues { it.isNotEmpty() }
}

private val VIDEO_EXTENSION = Regex("(?i)\\.(mkv|mp4|avi|ts|iso)$")

/** Nom d'une version sans extension, casse ni séparateurs. */
internal fun versionKey(name: String): String = name.trim().replace(VIDEO_EXTENSION, "").lowercase().filter { it.isLetterOrDigit() }

/** Groupe de release (≈ « uploader ») en fin de titre, après le dernier tiret, ou null. */
internal fun releaseGroup(title: String): String? {
    val after = title.trim().replace(VIDEO_EXTENSION, "").substringAfterLast('-', "").trim()
    return after.takeIf { it.isNotBlank() && it.length in 2..20 && !it.contains(' ') && !it.contains('.') }
}

/**
 * Les torrents de Deluge qui sont de cette série : même nom que l'un de ses [titles], ou que l'une de ses
 * [releases] chez l'indexeur (Plex peut connaître la série sous un autre nom que les releases).
 */
internal fun downloadsOf(torrents: List<Torrent>, titles: List<String>, releases: List<Release>): List<Torrent> {
    val wanted = (wantedTitles(titles) + releases.map { coreTitleTokens(it.title) }).filterTo(HashSet()) { it.isNotEmpty() }
    return torrents.filter { coreTitleTokens(it.name) in wanted }
}

/**
 * Index des téléchargements par titre-noyau, construit une seule fois pour une liste de torrents. Évite de
 * re-tokeniser chaque torrent pour chaque vignette à chaque recomposition : [match] ne tokenise alors que les
 * titres de la fiche cherchée, puis fait une simple recherche. Même règle de choix que [matchingDownload]
 * (année désambiguïsée, un téléchargement en cours puis le plus récent l'emporte).
 */
class DownloadIndex(torrents: List<Torrent>) {
    private val byCore: Map<Set<String>, List<Torrent>> =
        torrents.groupBy { coreTitleTokens(it.name) }.filterKeys { it.isNotEmpty() }

    fun match(titles: List<String>, year: Int? = null): Torrent? {
        for (tokens in wantedTitles(titles)) {
            val best = byCore[tokens]
                ?.filter { year == null || releaseYear(it.name).let { ty -> ty == null || ty == year } }
                ?.minWithOrNull(CURRENT_FIRST)
            if (best != null) return best
        }
        return null
    }
}
