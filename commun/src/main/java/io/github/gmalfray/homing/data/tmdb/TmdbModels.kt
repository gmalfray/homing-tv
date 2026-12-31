package io.github.gmalfray.homing.data.tmdb

import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Étape de la sortie d'un film. */
enum class ReleaseStep(val label: String) { CINEMA("Cinéma"), DIGITAL("Numérique"), DISC("Disque") }

/** Date TMDb (« 2027-03-04 » ou « 2027-03-04T00:00:00.000Z »), null si absente ou illisible. */
internal fun isoDate(raw: String?): LocalDate? = raw?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** Sorties à venir en France, chaque liste par date. */
data class UpcomingReleases(val cinema: List<TmdbItem>, val digital: List<TmdbItem>, val shows: List<TmdbItem>)

@Serializable
data class TmdbPage(val results: List<TmdbItem> = emptyList())

@Serializable
data class TmdbItem(
    val id: Int = 0,
    val title: String? = null,
    val name: String? = null,
    @SerialName("original_title") val originalTitle: String? = null,
    @SerialName("original_name") val originalName: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("vote_count") val voteCount: Int = 0,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("genre_ids") val genreIds: List<Int> = emptyList(),
    @SerialName("genres") val genres: List<TmdbGenre> = emptyList(),
    /** Nombre de saisons d'une série, donné par sa fiche seulement. */
    @SerialName("number_of_seasons") val seasonCount: Int? = null,
    /** Durée d'un film en minutes, donnée par sa fiche seulement ; 0 quand TMDb ne la connaît pas. */
    val runtime: Int? = null,
    /** Durées habituelles des épisodes d'une série, en minutes ; souvent vide. */
    @SerialName("episode_run_time") val episodeRuntimes: List<Int> = emptyList(),
    // Renseignés par les crédits combinés d'une personne (filmographie).
    @SerialName("media_type") val mediaType: String? = null,
    val character: String? = null,
    val popularity: Double = 0.0,
    // Classification par âge, via append_to_response sur la fiche détail (films / séries).
    @SerialName("release_dates") val releaseDatesBlock: TmdbReleaseDates? = null,
    @SerialName("content_ratings") val contentRatingsBlock: TmdbContentRatings? = null,
    // Marque, présente sur la fiche détail : chaîne/plateforme d'une série, société d'un film.
    @SerialName("networks") val networks: List<TmdbNetwork> = emptyList(),
    @SerialName("production_companies") val productionCompanies: List<TmdbNetwork> = emptyList(),
    // Plateformes de streaming par pays, via append_to_response=watch/providers sur la fiche film.
    @SerialName("watch/providers") val watchProviders: TmdbWatchProviders? = null,
    // Prochain épisode à diffuser (fiche série) : alimente la rangée « Téléchargements auto à venir ».
    @SerialName("next_episode_to_air") val nextEpisodeToAir: TmdbNextEpisode? = null,
    @SerialName("last_episode_to_air") val lastEpisodeToAir: TmdbNextEpisode? = null,
    /** État d'une série, donné par sa fiche : « Returning Series », « Ended », « Canceled »… */
    val status: String? = null,
    // Saga d'un film (fiche détail seulement) ; TMDb n'en a pas pour les séries.
    @SerialName("belongs_to_collection") val saga: TmdbSaga? = null,
) {
    val displayTitle get() = (title ?: name).orEmpty()
    val year get() = (releaseDate ?: firstAirDate)?.take(4)?.toIntOrNull()
    val rating get() = if (voteCount > 0) voteAverage else null

    /** Durée du film, ou d'un épisode de la série (à défaut, celle du dernier diffusé), en minutes. Null si inconnue. */
    val minutes: Int? get() = (listOfNotNull(runtime) + episodeRuntimes + listOfNotNull(lastEpisodeToAir?.runtime)).firstOrNull { it > 0 }

    /** Classification brute française (films via release_dates, séries via content_ratings). */
    private val rawCert: String? get() = releaseDatesBlock?.results?.firstOrNull { it.country == "FR" }
        ?.releaseDates?.firstOrNull { it.certification.isNotBlank() }?.certification
        ?: contentRatingsBlock?.results?.firstOrNull { it.country == "FR" }?.rating?.takeIf { it.isNotBlank() }

    /** Date de sortie en France pour l'un de ces types (voir [TmdbReleaseEntry.type]), la première s'il y en a plusieurs. */
    private fun frenchRelease(vararg types: Int): LocalDate? = releaseDatesBlock?.results?.firstOrNull { it.country == "FR" }
        ?.releaseDates?.filter { it.type in types }?.mapNotNull { isoDate(it.date) }?.minOrNull()

    /** Sorties françaises connues d'un film, dans l'ordre cinéma, numérique, disque. */
    val frenchReleases: List<Pair<ReleaseStep, LocalDate>> get() = listOfNotNull(
        frenchRelease(2, 3)?.let { ReleaseStep.CINEMA to it },
        frenchRelease(4)?.let { ReleaseStep.DIGITAL to it },
        frenchRelease(5)?.let { ReleaseStep.DISC to it },
    )

    /** Première sortie du titre, tous pays confondus : rien n'est téléchargeable avant. Null si aucune date n'est connue. */
    val firstRelease: LocalDate? get() = (
        releaseDatesBlock?.results.orEmpty().flatMap { it.releaseDates }.filter { it.type in 2..6 }.map { it.date } +
            releaseDate + firstAirDate
        ).mapNotNull(::isoDate).minOrNull()

    /** Classification lisible pour la fiche : « Tous publics », « 10+ », « 12+ », « 16+ », « 18+ ». */
    val certification: String? get() = io.github.gmalfray.homing.ageLabel(rawCert)

    /** Âge conseillé dérivé de la classification française, pour la pastille d'âge. */
    val certificationAge: Int? get() = io.github.gmalfray.homing.ageRatingOf(rawCert)

    /** Version compacte pour le badge d'affiche : « 10+ », « 16+ »… (« Tous » pour le tout public). */
    val ageBadge: String? get() = io.github.gmalfray.homing.ageBadgeLabel(rawCert)
    /** Déduit le type (film/série) d'une ligne de filmographie. */
    val kind get() = if (mediaType == "tv" || (mediaType == null && name != null && title == null)) MediaKind.TV else MediaKind.MOVIE

    /**
     * Marque reconnue du média, depuis une fiche détail, avec ce qui les relie (voir [BrandLink]).
     * Série : sa chaîne de diffusion d'origine. Film : la marque qui l'a produit, ou chez qui il est
     * sorti en exclusivité. Être au catalogue d'un service ne suffit pas.
     * Seules les marques de [StreamingBrand] donnent un résultat, au libellé de la marque.
     */
    fun brand(): TmdbNetwork? = if (kind == MediaKind.TV) brandFromNetworks() else brandFromCompanies() ?: exclusiveBrand()

    /** Une série diffusée aussi par une autre chaîne (« Lucifer » : FOX puis Netflix) n'est pas attribuée à la marque. */
    private fun brandFromNetworks(): TmdbNetwork? {
        val brands = networks.map { StreamingBrand.of(it.name) }
        val link = if (brands.distinct().size == 1) BrandLink.ORIGINAL else BrandLink.SHARED
        val matched = networks.zip(brands).mapNotNull { (n, b) -> b?.let { n.copy(name = it.label, link = link) } }
        return matched.firstOrNull { !it.logoPath.isNullOrBlank() } ?: matched.firstOrNull()
    }

    /** Film produit par une marque, sauf si les abonnements français connus le proposent tous ailleurs que chez elle. */
    private fun brandFromCompanies(): TmdbNetwork? {
        val services = frenchServices()
        val matched = productionCompanies.mapNotNull { c ->
            StreamingBrand.of(c.name)?.takeIf { it.onFilms && (services.isEmpty() || it in services) }
                ?.let { c.copy(name = it.label) }
        }
        return matched.firstOrNull { !it.logoPath.isNullOrBlank() } ?: matched.firstOrNull()
    }

    /**
     * Film sorti directement chez une marque que TMDb ne cite pas comme productrice (« Roma », « CODA ») :
     * sortie numérique notée à son nom dans l'année de la première sortie, sans sortie au cinéma en France
     * avant elle, et aucun autre abonnement français. Un film arrivé plus tard au catalogue ne remplit pas ces
     * conditions. La sortie notée peut être étrangère si l'abonnement français confirme la marque.
     */
    private fun exclusiveBrand(): TmdbNetwork? {
        val services = frenchServices()
        val limit = firstRelease?.plusYears(1) ?: return null
        val cinema = frenchRelease(2, 3)
        for (country in releaseDatesBlock?.results.orEmpty()) for (r in country.releaseDates) {
            if (r.type != 4) continue
            val brand = StreamingBrand.of(r.note) ?: continue
            val date = isoDate(r.date) ?: continue
            val direct = !date.isAfter(limit) && (cinema == null || cinema.isAfter(date))
            val confirmed = if (services.isEmpty()) country.country == "FR" else services.keys.singleOrNull() == brand
            if (direct && confirmed) {
                return TmdbNetwork(name = brand.label, logoPath = services[brand], link = BrandLink.EXCLUSIVE)
            }
        }
        return null
    }

    private fun frenchServices(): Map<StreamingBrand, String?> {
        val services = LinkedHashMap<StreamingBrand, String?>()
        for (p in watchProviders?.results?.get("FR")?.flatrate.orEmpty()) {
            StreamingBrand.ofProvider(p.providerName)?.let { b -> services.getOrPut(b) { p.logoPath } }
        }
        return services
    }
}

/** Ce qui relie un média à une marque. */
enum class BrandLink {
    /** Film produit par la marque, ou série diffusée à l'origine par elle seule : « Film Netflix ». */
    ORIGINAL,

    /** Film sorti en exclusivité chez la marque, sans qu'elle soit citée à la production : « Exclu Disney+ » pour « Luca ». */
    EXCLUSIVE,

    /** Série partagée avec une autre chaîne : sert au filtre par plateforme, sans mention à l'écran. */
    SHARED,
}

/**
 * Marques éditoriales qui valent un badge (« Film Netflix », « Série HBO »…). Tout ce qui n'est pas dans
 * cette liste n'est pas étiqueté. [onFilms] = la marque peut aussi badger un film ; réservé aux marques
 * nativement streaming, pour ne pas confondre une plateforme avec le studio de cinéma d'un même groupe
 * (Disney+ ≠ Walt Disney Pictures, Paramount+ ≠ Paramount Pictures). Match par nom TMDb normalisé.
 */
enum class StreamingBrand(
    val label: String,
    val onFilms: Boolean,
    private val aliases: List<String>,
    private val exact: List<String> = emptyList(),
) {
    NETFLIX("Netflix", true, listOf("netflix")),
    APPLE("Apple TV+", true, listOf("apple tv", "apple studios", "apple original")),
    HBO("HBO", true, listOf("hbo", "home box office"), exact = listOf("max")),
    PRIME("Prime Video", true, listOf("prime video", "amazon studios", "amazon mgm"), exact = listOf("amazon")),
    DISNEY("Disney+", false, listOf("disney+", "disney plus")),
    PARAMOUNT("Paramount+", false, listOf("paramount+", "paramount plus")),
    CANAL("Canal+", false, listOf("canal+")),
    OCS("OCS", false, emptyList(), exact = listOf("ocs"));

    private fun matches(name: String): Boolean {
        val n = name.trim().lowercase()
        return exact.any { it == n } || aliases.any { n.contains(it) }
    }

    companion object {
        /** Première marque de la liste blanche qui correspond à ce nom de network/société, ou null. */
        fun of(name: String): StreamingBrand? = entries.firstOrNull { it.matches(name) }

        /**
         * Même recherche pour un service de streaming TMDb. « Paramount Plus Apple TV Channel » est Paramount+
         * vendu par Apple, pas Apple TV+ : le nom du revendeur est retiré avant de chercher.
         */
        fun ofProvider(name: String): StreamingBrand? = of(name.trim().replace(RESELLER, ""))

        private val RESELLER = Regex("""\s+(amazon|apple tv)\s+channel$""", RegexOption.IGNORE_CASE)
    }
}

/** Saga (« collection » TMDb). Ses films ne sont donnés que par sa propre page. */
@Serializable
data class TmdbSaga(val id: Int = 0, val parts: List<TmdbItem> = emptyList())

@Serializable
data class TmdbGenre(val name: String = "")

/** Images d'une fiche TMDb ; seuls les logos-titres (« title treatments ») nous intéressent ici. */
@Serializable
data class TmdbImages(val logos: List<TmdbImageFile> = emptyList())

@Serializable
data class TmdbImageFile(
    @SerialName("file_path") val filePath: String = "",
    @SerialName("iso_639_1") val language: String? = null,
    @SerialName("iso_3166_1") val country: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
) {
    val isQuebec get() = language == "fr" && country == "CA"
}

/** Logo retenu pour un titre, ou aucun. [checked] est faux si TMDb n'a pas pu dire de quel pays il vient. */
data class TitleLogo(val url: String?, val checked: Boolean = true)

/** Titres d'un média par langue et par pays. */
@Serializable
data class TmdbTranslations(val translations: List<TmdbTranslation> = emptyList())

@Serializable
data class TmdbTranslation(
    @SerialName("iso_639_1") val language: String = "",
    @SerialName("iso_3166_1") val country: String = "",
    val data: TmdbTranslatedTitle = TmdbTranslatedTitle(),
)

/** `title` pour un film, `name` pour une série. */
@Serializable
data class TmdbTranslatedTitle(val title: String? = null, val name: String? = null)

/** Chaîne (série) ou société de production (film) : même forme, seul le logo nous intéresse. */
@Serializable
data class TmdbNetwork(
    val id: Int = 0,
    val name: String = "",
    @SerialName("logo_path") val logoPath: String? = null,
    /** Posé par [TmdbItem.brand], absent des réponses TMDb. */
    val link: BrandLink = BrandLink.ORIGINAL,
)

/** Plateformes de streaming d'un film par pays (clé = code ISO 3166-1, ex. « FR »). */
@Serializable
data class TmdbWatchProviders(val results: Map<String, TmdbWatchRegion> = emptyMap())

@Serializable
data class TmdbWatchRegion(
    @SerialName("flatrate") val flatrate: List<TmdbProvider> = emptyList(),
)

@Serializable
data class TmdbProvider(
    @SerialName("provider_name") val providerName: String = "",
    @SerialName("logo_path") val logoPath: String? = null,
)

@Serializable
data class TmdbReleaseDates(val results: List<TmdbReleaseCountry> = emptyList())

@Serializable
data class TmdbReleaseCountry(
    @SerialName("iso_3166_1") val country: String = "",
    @SerialName("release_dates") val releaseDates: List<TmdbReleaseEntry> = emptyList(),
)

@Serializable
data class TmdbReleaseEntry(
    val certification: String = "",
    /** 1 avant-première, 2 et 3 cinéma, 4 numérique, 5 disque, 6 télévision. */
    val type: Int = 0,
    @SerialName("release_date") val date: String? = null,
    /** Précision libre, souvent le service pour une sortie numérique (« Netflix »). */
    val note: String = "",
)

@Serializable
data class TmdbContentRatings(val results: List<TmdbContentRating> = emptyList())

@Serializable
data class TmdbContentRating(
    @SerialName("iso_3166_1") val country: String = "",
    val rating: String = "",
)

@Serializable
data class TmdbPerson(
    val id: Int = 0,
    val name: String = "",
    val biography: String? = null,
    val birthday: String? = null,
    val deathday: String? = null,
    @SerialName("place_of_birth") val placeOfBirth: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
    @SerialName("known_for_department") val department: String? = null,
)

@Serializable
data class TmdbPersonSearch(val results: List<TmdbPerson> = emptyList())

@Serializable
data class TmdbCredits(val cast: List<TmdbItem> = emptyList())

@Serializable
data class TmdbCast(val cast: List<TmdbCastMember> = emptyList())

@Serializable
data class TmdbCastMember(
    val id: Int = 0,
    val name: String = "",
    val character: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
    val order: Int = 0,
)

@Serializable
data class TmdbReviewPage(val results: List<TmdbReview> = emptyList())

@Serializable
data class TmdbReview(
    val id: String = "",
    val author: String = "",
    val content: String = "",
    @SerialName("author_details") val authorDetails: TmdbReviewAuthor? = null,
    @SerialName("created_at") val createdAt: String? = null,
    // Texte d'origine (anglais) quand `content` a été traduit ; null si pas de traduction.
    val original: String? = null,
)

@Serializable
data class TmdbReviewAuthor(
    val rating: Double? = null,
    @SerialName("avatar_path") val avatarPath: String? = null,
)

@Serializable
data class TmdbSeasonDetail(val episodes: List<TmdbEpisode> = emptyList())

@Serializable
data class TmdbEpisode(
    @SerialName("episode_number") val episodeNumber: Int = 0,
    val name: String? = null,
    @SerialName("still_path") val stillPath: String? = null,
    @SerialName("air_date") val airDate: String? = null,
)

/** Prochain épisode annoncé d'une série (champ next_episode_to_air de la fiche TMDb). */
@Serializable
data class TmdbNextEpisode(
    @SerialName("air_date") val airDate: String? = null,
    @SerialName("season_number") val seasonNumber: Int = 0,
    @SerialName("episode_number") val episodeNumber: Int = 0,
    val name: String? = null,
    @SerialName("still_path") val stillPath: String? = null,
    /** Durée en minutes. */
    val runtime: Int? = null,
)

@Serializable
data class TmdbVideos(val results: List<TmdbVideo> = emptyList())

@Serializable
data class TmdbVideo(
    val key: String = "",
    val site: String = "",
    val type: String = "",
    val official: Boolean = false,
    val name: String = "",
    @SerialName("iso_639_1") val language: String = "",
    @SerialName("iso_3166_1") val country: String = "",
    /** Hauteur de l'image : 360, 480, 720, 1080, 2160. 0 si TMDb ne la donne pas. */
    val size: Int = 0,
) {
    /** TMDb range aussi des teasers parmi les bandes-annonces : leur nom les trahit. */
    val isTeaser: Boolean get() = type.equals("Teaser", ignoreCase = true) || (type.equals("Trailer", ignoreCase = true) && namesTeaser(name))
    val isTrailer: Boolean get() = type.equals("Trailer", ignoreCase = true) && !isTeaser
}

/** Bande-annonce à jouer. [teaser] : ce n'est encore qu'un teaser. [english] : faute de version française correcte. */
data class Trailer(val key: String, val teaser: Boolean, val english: Boolean = false)

/** Faux pour un titre que TMDb n'a pas en alphabet latin, même en partie (coréen, japonais…) : il n'a pas de version française. */
internal fun isReadableTitle(title: String): Boolean =
    title.none { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }
