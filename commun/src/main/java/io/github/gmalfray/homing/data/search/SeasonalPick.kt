package io.github.gmalfray.homing.data.search

import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.ui.easterSunday
import java.time.LocalDate
import java.time.MonthDay

/**
 * Films de saison, montrés dans une rangée de l'accueil et sur leur page, que la recherche ouvre d'un bouton
 * ([invitation]). [criteria] : filtres de la recherche avancée de TMDb. [excludedGenres] : genres hors sujet, même quand TMDb rattache le film à la fête (il range
 * « Spotlight » ou « L'Arme fatale » parmi les films de Noël).
 */
enum class SeasonalPick(
    val title: String,
    internal val criteria: Map<String, String>,
    internal val excludedGenres: Set<Int> = setOf(HORROR, THRILLER),
) {
    CHRISTMAS(
        "Sélection de Noël",
        mapOf("with_keywords" to CHRISTMAS_KEYWORD, "with_genres" to "$FAMILY|$COMEDY|$ANIMATION|$ROMANCE|$FANTASY", "vote_average.gte" to "6", "vote_count.gte" to "200"),
    ),
    NEW_YEAR("Sélection des fêtes", wellRated(2000) + ("with_genres" to "$COMEDY")),
    VALENTINE("Sélection de la Saint-Valentin", wellRated(1500) + ("with_genres" to "$ROMANCE")),
    EASTER("Sélection de Pâques", wellRated(2000) + mapOf("with_genres" to "$FAMILY", "without_keywords" to CHRISTMAS_KEYWORD)),
    MUSIC("Sélection de la Fête de la musique", wellRated(500) + ("with_genres" to "$MUSICAL")),
    BASTILLE("Sélection du 14 juillet", wellRated(500) + mapOf("with_origin_country" to "FR", "with_original_language" to "fr", "without_keywords" to CHRISTMAS_KEYWORD), excludedGenres = setOf(HORROR)),
    HALLOWEEN("Sélection d'Halloween", mapOf("with_keywords" to "3335", "vote_average.gte" to "6", "vote_count.gte" to "200"), excludedGenres = emptySet()),
    ;

    /** Texte du bouton qui ouvre la page : « Voir la sélection de Noël ». */
    val invitation get() = "Voir la ${title.replaceFirstChar(Char::lowercase)}"

    /** Vrai si le film a sa place dans une sélection montrée à toute la famille. */
    internal fun accepts(film: TmdbItem): Boolean = film.genreIds.none { it in excludedGenres } && film.id !in TOO_ADULT
}

/**
 * Films trop crus ou trop violents pour être proposés d'office ; la recherche les trouve toujours. Par identifiant TMDb, car la
 * classification française ne les distingue pas (« L'Amant » y est tous publics).
 */
internal val TOO_ADULT = setOf(
    319, // True Romance
    649, // Belle de jour
    802, // Lolita (1962)
    803, // Nuit et Brouillard
    979, // Irréversible
    1278, // Innocents : The Dreamers
    1567, // Seul contre tous
    1791, // La Pianiste
    8363, // SuperGrave
    9769, // Lolita (1997)
    10147, // Bad Santa
    10426, // Friday After Next
    10995, // L'Amant
    11986, // 37°2 le matin
    18785, // Very Bad Trip
    43347, // Love et autres drogues
    55465, // Le Joyeux Noël d'Harold et Kumar
    106646, // Le Loup de Wall Street
    152584, // La Vie d'Adèle
    293660, // Deadpool
    296100, // The Night Before
    327331, // The Dirt
    383498, // Deadpool 2
    420634, // Terrifier
    431530, // Bad Moms 2
    436969, // The Suicide Squad
    533535, // Deadpool & Wolverine
    537915, // After
    613504, // After : Chapitre 2
    615777, // Babylon
    663712, // Terrifier 2
    792307, // Pauvres créatures
    899112, // Violent Night
    1064213, // Anora
    1156593, // À contre-sens 2
)

/** Sélection du moment, null hors saison. Elle commence avant la fête, le temps de choisir et de télécharger. */
internal fun seasonalPick(date: LocalDate): SeasonalPick? {
    val day = MonthDay.from(date)
    fun within(fromMonth: Int, fromDay: Int, toMonth: Int, toDay: Int) = day >= MonthDay.of(fromMonth, fromDay) && day <= MonthDay.of(toMonth, toDay)
    val easter = easterSunday(date.year)
    return when {
        within(12, 1, 12, 26) -> SeasonalPick.CHRISTMAS
        within(12, 27, 12, 31) || within(1, 1, 1, 1) -> SeasonalPick.NEW_YEAR
        within(2, 7, 2, 14) -> SeasonalPick.VALENTINE
        within(6, 18, 6, 21) -> SeasonalPick.MUSIC
        within(7, 10, 7, 14) -> SeasonalPick.BASTILLE
        within(10, 17, 10, 31) -> SeasonalPick.HALLOWEEN
        // Du week-end des Rameaux au lundi de Pâques.
        date >= easter.minusDays(8) && date <= easter.plusDays(1) -> SeasonalPick.EASTER
        else -> null
    }
}

/** Mot-clé « Noël » de TMDb. */
private const val CHRISTMAS_KEYWORD = "207317"

private fun wellRated(votes: Int) = mapOf("vote_average.gte" to "7", "vote_count.gte" to votes.toString())

// Genres de film de TMDb.
private const val HORROR = 27
private const val THRILLER = 53
private const val FAMILY = 10751
private const val COMEDY = 35
private const val ANIMATION = 16
private const val ROMANCE = 10749
private const val FANTASY = 14
private const val MUSICAL = 10402
