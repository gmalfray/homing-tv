package io.github.gmalfray.homing.data.tmdb

import kotlin.math.abs
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.search.SeasonalPick
import io.github.gmalfray.homing.data.search.TOO_ADULT
import io.github.gmalfray.homing.data.abortableText
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

class TmdbException(message: String) : IOException(message)

/** Média TMDb : un film ou une série. Le chemin d'API et les champs de date en dépendent. */
@kotlinx.serialization.Serializable
enum class MediaKind(val path: String) { MOVIE("movie"), TV("tv") }

/**
 * Client de l'API TMDb v3. Sert ce que C411 ne donne pas : synopsis, notes critiques, nouveautés
 * classées par note, et clés des bandes-annonces YouTube. Tout est demandé en français.
 */
class TmdbClient(
    private val http: OkHttpClient,
    private val baseUrl: String = BASE,
    private val youtube: YoutubeTrailers? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val blurry: BlurryTrailers = BlurryTrailers(),
    private val settings: suspend () -> AppSettings,
) {
    // Les fiches détail (classification, marque, chaîne…) ne changent pas : on les garde en mémoire pour
    // la session, ce qui évite de les redemander à chaque passage sur Nouveautés ou l'ouverture d'une fiche.
    private val detailCache = java.util.concurrent.ConcurrentHashMap<String, TmdbItem>()

    // Les listes de nouveautés sont mises en cache un court moment : revenir sur la page ou changer de
    // plateforme puis revenir n'entraîne plus un nouveau chargement complet.
    private data class CachedReleases(val at: Long, val items: List<TmdbItem>)
    private val releasesCache = java.util.concurrent.ConcurrentHashMap<String, CachedReleases>()

    private suspend inline fun <reified T> get(path: String, params: Map<String, String> = emptyMap()): T {
        val s = settings()
        if (!s.tmdbReady) throw TmdbException("Clé API TMDb manquante")
        val builder = ("$baseUrl$path").toHttpUrl().newBuilder()
            .addQueryParameter("api_key", s.tmdbApiKey)
        // Français par défaut, sauf si l'appelant impose sa propre langue (ex. repli VOST en en-US).
        if (!params.containsKey("language")) builder.addQueryParameter("language", "fr-FR")
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        val body = try {
            http.abortableText(Request.Builder().url(builder.build()).build())
        } catch (e: HttpException) {
            throw when (e.code) {
                401 -> TmdbException("Clé API TMDb refusée")
                else -> e
            }
        }
        // Décodage hors du thread appelant : une fiche détail est volumineuse et beaucoup de ces appels
        // partent du Main (badge marque des vignettes via produceState).
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { AppJson.decodeFromString<T>(body) }
    }

    // Bandes-annonces déjà cherchées, absences comprises (null) : le launcher repasse sans cesse sur
    // les mêmes titres, inutile d'interroger TMDb et YouTube à chaque fois. Le launcher peut tourner des jours sans
    // redémarrer : la réponse expire, pour qu'une bande-annonce sortie entre-temps remplace le teaser.
    private class CachedTrailer(val at: Long, val trailer: Trailer?, val load: suspend () -> Trailer?)
    private val trailerCache = java.util.concurrent.ConcurrentHashMap<String, CachedTrailer>()

    /**
     * Nouveautés sorties récemment, les mieux notées d'abord (un plancher de votes écarte le bruit).
     * On agrège les [NEW_RELEASES_PAGES] premières pages TMDb (20 résultats chacune) pour une liste
     * plus fournie ; les pages sont demandées en parallèle.
     */
    suspend fun newReleases(kind: MediaKind, providerId: Int? = null): List<TmdbItem> {
        val today = LocalDate.now()
        val base = when (kind) {
            MediaKind.MOVIE -> mapOf(
                "sort_by" to "vote_average.desc",
                "vote_count.gte" to "200",
                "primary_release_date.gte" to today.minusMonths(8).toString(),
                "primary_release_date.lte" to today.toString(),
                "with_release_type" to "2|3|4|5",
                "region" to "FR",
            )
            MediaKind.TV -> mapOf(
                "sort_by" to "vote_average.desc",
                "vote_count.gte" to "80",
                "first_air_date.gte" to today.minusMonths(12).toString(),
                "first_air_date.lte" to today.toString(),
            )
        }
        // Filtre plateforme : disponibilité sur ce service en France (Netflix, Apple TV+…).
        val params = if (providerId != null) {
            base + mapOf("with_watch_providers" to providerId.toString(), "watch_region" to "FR")
        } else {
            base
        }
        val cacheKey = "${kind.path}:${providerId ?: 0}"
        releasesCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.at < RELEASES_TTL_MS }?.let { return it.items }
        val result = coroutineScope {
            (1..NEW_RELEASES_PAGES)
                .map { page -> async { get<TmdbPage>("/discover/${kind.path}", params + ("page" to page.toString())).results } }
                .awaitAll()
        }.flatten().filter { !it.posterPath.isNullOrBlank() }.distinctBy { it.id }
        releasesCache[cacheKey] = CachedReleases(System.currentTimeMillis(), result)
        return result
    }

    private val seasonalCache = java.util.concurrent.ConcurrentHashMap<SeasonalPick, CachedReleases>()

    /** Films de [pick] déjà chargés, même anciens : leur page les remontre aussitôt au retour d'une fiche. */
    fun cachedSeasonal(pick: SeasonalPick): List<TmdbItem>? = seasonalCache[pick]?.items

    /** Films de saison, les plus demandés du moment d'abord. */
    suspend fun seasonal(pick: SeasonalPick): List<TmdbItem> {
        seasonalCache[pick]?.takeIf { System.currentTimeMillis() - it.at < SEASONAL_TTL_MS }?.let { return it.items }
        val params = pick.criteria + mapOf("sort_by" to "popularity.desc", "include_adult" to "false")
        val items = coroutineScope {
            (1..SEASONAL_PAGES)
                .map { page -> async { get<TmdbPage>("/discover/movie", params + ("page" to page.toString())).results } }
                .awaitAll()
        }.flatten()
            .filter { item -> !item.posterPath.isNullOrBlank() && isReadableTitle(item.displayTitle) && pick.accepts(item) }
            .distinctBy { it.id }
        seasonalCache[pick] = CachedReleases(System.currentTimeMillis(), items)
        return items
    }

    private val genreCache = java.util.concurrent.ConcurrentHashMap<String, CachedReleases>()

    /** Titres bien notés de chacun des [genres], les plus demandés du moment d'abord. */
    suspend fun byGenre(kind: MediaKind, genres: Set<Int>): Map<Int, List<TmdbItem>> = coroutineScope {
        // Peu de demandes à la fois : on peut cocher tous les thèmes, et les autres rangées se chargent en même temps.
        genres.map { genre -> async { genre to genreTurns.withPermit { genreTitles(kind, genre) } } }.awaitAll().toMap()
    }

    private val genreTurns = Semaphore(GENRES_AT_ONCE)

    private suspend fun genreTitles(kind: MediaKind, genre: Int): List<TmdbItem> {
        val key = "${kind.path}:$genre"
        genreCache[key]?.takeIf { System.currentTimeMillis() - it.at < SEASONAL_TTL_MS }?.let { return it.items }
        // Les séries sont mieux notées que les films, par moins de monde.
        val (rating, votes) = if (kind == MediaKind.MOVIE) "6.5" to "300" else "7" to "150"
        val params = mapOf(
            "with_genres" to genre.toString(), "vote_average.gte" to rating, "vote_count.gte" to votes,
            "sort_by" to "popularity.desc", "include_adult" to "false",
        )
        val items = (1..GENRE_PAGES).flatMap { page -> get<TmdbPage>("/discover/${kind.path}", params + ("page" to page.toString())).results }
            .filter { item ->
                !item.posterPath.isNullOrBlank() && isReadableTitle(item.displayTitle) &&
                    // Les films et les séries ont chacun leurs numéros.
                    if (kind == MediaKind.MOVIE) item.id !in TOO_ADULT else item.genreIds.none { it in NOT_SERIES }
            }
            .distinctBy { it.id }
        genreCache[key] = CachedReleases(System.currentTimeMillis(), items)
        return items
    }

    private val upcomingLock = Mutex()
    @Volatile private var upcomingCache: Pair<Long, UpcomingReleases>? = null

    /** Dernières sorties à venir chargées, même anciennes : l'écran les montre pendant la mise à jour. */
    fun cachedUpcoming(): UpcomingReleases? = upcomingCache?.second

    /**
     * Films et nouvelles séries des [UPCOMING_MONTHS] prochains mois : les plus attendus, rangés par date. Pour un
     * film, la liste de TMDb peut porter la date d'un autre pays : la date française de l'étape vient de sa fiche.
     */
    suspend fun upcoming(): UpcomingReleases = upcomingLock.withLock {
        // L'accueil et l'écran « Sorties à venir » peuvent les demander ensemble : le second reprend le résultat du premier.
        upcomingCache?.takeIf { System.currentTimeMillis() - it.first < UPCOMING_TTL_MS }?.let { return@withLock it.second }
        val today = LocalDate.now()
        val from = today.plusDays(1).toString()
        val to = today.plusMonths(UPCOMING_MONTHS).toString()
        suspend fun list(kind: MediaKind, params: Map<String, String>): List<TmdbItem> = coroutineScope {
            (1..UPCOMING_PAGES).map { page ->
                async { get<TmdbPage>("/discover/${kind.path}", params + mapOf("sort_by" to "popularity.desc", "page" to page.toString())).results }
            }.awaitAll()
        }.flatten().distinctBy { it.id }
            .filter { item -> !item.posterPath.isNullOrBlank() && isReadableTitle(item.displayTitle) && isoDate(item.releaseDate ?: item.firstAirDate)?.isAfter(today) == true }
            .sortedBy { it.releaseDate ?: it.firstAirDate }
        // Quelques fiches à la fois : les autres rangées de l'accueil demandent leur contenu au même moment.
        val turns = Semaphore(DETAILS_AT_ONCE)
        suspend fun List<TmdbItem>.frenchDates(step: ReleaseStep): List<TmdbItem> = coroutineScope {
            map { item ->
                async {
                    val date = runCatching { turns.withPermit { detail(MediaKind.MOVIE, item.id) } }.getOrNull()
                        ?.frenchReleases?.firstOrNull { it.first == step }?.second
                    // Fiche muette, ou étape déjà commencée par une sortie limitée : la date de la liste reste.
                    if (date?.isAfter(today) == true) item.copy(releaseDate = date.toString()) else item
                }
            }.awaitAll().sortedBy { it.releaseDate }
        }
        fun films(types: String) = mapOf("region" to "FR", "with_release_type" to types, "release_date.gte" to from, "release_date.lte" to to)
        val loaded = coroutineScope {
            val cinema = async { list(MediaKind.MOVIE, films("3|2")).frenchDates(ReleaseStep.CINEMA) }
            val digital = async { list(MediaKind.MOVIE, films("4")).frenchDates(ReleaseStep.DIGITAL) }
            val shows = async { list(MediaKind.TV, mapOf("first_air_date.gte" to from, "first_air_date.lte" to to)) }
            UpcomingReleases(cinema.await(), digital.await(), shows.await())
        }
        upcomingCache = System.currentTimeMillis() to loaded
        loaded
    }

    /** Fiche détail déjà chargée pendant la session, ou null : évite un squelette quand rien n'est à attendre. */
    fun cachedDetail(kind: MediaKind, id: Int): TmdbItem? = detailCache["${kind.path}:$id"]

    /** Fiche détail. [fresh] : relue même si elle est en mémoire, pour une date de sortie qui a pu changer. */
    suspend fun detail(kind: MediaKind, id: Int, fresh: Boolean = false): TmdbItem {
        val key = "${kind.path}:$id"
        if (!fresh) detailCache[key]?.let { return it }
        val append = if (kind == MediaKind.MOVIE) "release_dates,watch/providers" else "content_ratings"
        val loaded = get<TmdbItem>("/${kind.path}/$id", mapOf("append_to_response" to append))
        detailCache[key] = loaded
        return loaded
    }

    /** Tendances de la semaine (films ou séries). Pour la rangée « Tendances » du launcher. */
    suspend fun trending(kind: MediaKind): List<TmdbItem> =
        runCatching {
            get<TmdbPage>("/trending/${kind.path}/week").results
                .filter { !it.posterPath.isNullOrBlank() }
                .distinctBy { it.id }
        }.reported("TMDb · tendances").getOrDefault(emptyList())

    /** Films à l'affiche au cinéma en France. Pour la rangée « Au cinéma » du launcher. */
    suspend fun nowPlayingMovies(): List<TmdbItem> =
        runCatching {
            get<TmdbPage>("/movie/now_playing", mapOf("region" to "FR")).results
                .filter { !it.posterPath.isNullOrBlank() }
                .distinctBy { it.id }
        }.reported("TMDb · au cinéma").getOrDefault(emptyList())

    /**
     * « Marque » principale (nom + logo) et son lien avec le média, voir [TmdbItem.brand]. Null si aucune.
     */
    suspend fun brand(kind: MediaKind, id: Int): TmdbNetwork? =
        runCatching { detail(kind, id).brand() }.getOrNull()

    /**
     * Logo-titre (« title treatment ») d'un film/série depuis TMDb, pour servir de repli quand Plex n'a pas
     * de clearLogo. On préfère le français, puis l'anglais, puis sans langue (logo neutre), et à qualité
     * égale la note la plus haute. Un logo déposé pour le Canada ne sert que si le film y porte le même titre
     * qu'en France, sinon on verrait son titre québécois. URL prête à afficher (PNG transparent), ou null.
     */
    suspend fun titleLogo(kind: MediaKind, id: Int): String? = runCatching {
        val logos = titleLogos(kind, id)
        val (quebec, others) = logos.partition { it.isQuebec }
        val best = others.maxWithOrNull(LOGO_ORDER)
        val pick = if (best?.language != "fr" && quebec.isNotEmpty() && sameTitleInQuebec(kind, id)) {
            quebec.maxWithOrNull(LOGO_ORDER)
        } else {
            best
        }
        pick?.let { logo(it.filePath, "w500") }
    }.reported("TMDb · logo-titre").getOrNull()

    /**
     * Logo fourni par Plex, ou celui de TMDb (null : aucun) si le film a un logo québécois avec un autre titre qu'en
     * France : Plex a pu prendre celui-là, et rien dans sa réponse ne le dit. TMDb muet ou lent, on garde Plex sans certitude.
     */
    suspend fun frenchLogo(kind: MediaKind, id: Int, plexLogo: String): TitleLogo {
        val doubtful = runCatching {
            withTimeoutOrNull(LOGO_CHECK_MS) { titleLogos(kind, id).any { it.isQuebec } && !sameTitleInQuebec(kind, id) }
        }.reported("TMDb · pays du logo").getOrNull()
        return if (doubtful == true) TitleLogo(titleLogo(kind, id)) else TitleLogo(plexLogo, checked = doubtful != null)
    }

    private suspend fun titleLogos(kind: MediaKind, id: Int): List<TmdbImageFile> =
        get<TmdbImages>("/${kind.path}/$id/images", mapOf("include_image_language" to "fr,en,null")).logos
            .filter { it.filePath.isNotBlank() }

    /** Vrai si TMDb donne le même titre en France et au Québec. Un titre absent ne prouve rien : faux. */
    private suspend fun sameTitleInQuebec(kind: MediaKind, id: Int): Boolean {
        val french = get<TmdbTranslations>("/${kind.path}/$id/translations").translations.filter { it.language == "fr" }
        fun titleIn(country: String) = french.firstOrNull { it.country == country }?.data
            ?.let { plainWords((it.title ?: it.name).orEmpty()) }?.takeIf { it.isNotBlank() }
        val france = titleIn("FR") ?: return false
        return france == titleIn("CA")
    }

    /** Épisodes d'une saison (surtout leur vignette « still »), pour illustrer un épisode absent de la bibliothèque. */
    suspend fun seasonEpisodes(tvId: Int, season: Int): Map<Int, TmdbEpisode> =
        runCatching { get<TmdbSeasonDetail>("/tv/$tvId/season/$season").episodes.associateBy { it.episodeNumber } }.reported("TMDb · épisodes de saison")
            .getOrDefault(emptyMap())

    /** Recherche multi (films + séries) pour proposer des fiches à ouvrir, les plus connues d'abord. */
    suspend fun searchTitles(query: String, page: Int = 1): List<TmdbItem> =
        get<TmdbPage>("/search/multi", mapOf("query" to query, "page" to page.toString())).results
            .filter { it.mediaType in setOf("movie", "tv") && !it.posterPath.isNullOrBlank() }
            .sortedByDescending { it.popularity }
            .take(20)

    /** Identifiant TMDb d'une personne à partir de son nom, ou null. */
    suspend fun personId(name: String): Int? =
        get<TmdbPersonSearch>("/search/person", mapOf("query" to name)).results.firstOrNull()?.id

    /** Fiche d'une personne (bio, naissance, photo). */
    suspend fun person(id: Int): TmdbPerson = get("/person/$id")

    /**
     * Filmographie d'une personne : ses films et séries, les plus marquants d'abord. On écarte les
     * entrées sans affiche et les petits caméos sans notoriété pour garder une liste lisible.
     */
    suspend fun personCredits(id: Int): List<TmdbItem> =
        get<TmdbCredits>("/person/$id/combined_credits").cast
            .filter { !it.posterPath.isNullOrBlank() && it.mediaType in setOf("movie", "tv") }
            .distinctBy { it.mediaType to it.id }
            // Le plus récent d'abord (date de sortie / première diffusion) ; les titres sans date à la fin.
            .sortedWith(
                compareByDescending<TmdbItem> { (it.releaseDate ?: it.firstAirDate).orEmpty() }
                    .thenByDescending { it.popularity },
            )

    /**
     * Titres associés, avec affiche : d'abord les autres films de la même saga dans l'ordre de sortie (ceux
     * sans date à la fin), puis les recommandations de TMDb dans leur ordre. Une saga illisible n'empêche pas
     * d'afficher les recommandations, et inversement.
     */
    suspend fun related(kind: MediaKind, id: Int): List<TmdbItem> = coroutineScope {
        val saga = async {
            if (kind != MediaKind.MOVIE) return@async emptyList()
            runCatching { sagaFilms(id) }.reported("TMDb · saga").getOrDefault(emptyList())
        }
        val recommended = runCatching { get<TmdbPage>("/${kind.path}/$id/recommendations").results }
        val sagaFilms = saga.await()
        val others = if (sagaFilms.isEmpty()) recommended.getOrThrow() else recommended.reported("TMDb · recommandations").getOrDefault(emptyList())
        (sagaFilms + others.filter { !it.posterPath.isNullOrBlank() }.take(20)).filter { it.id != id }.distinctBy { it.id }
    }

    private suspend fun sagaFilms(id: Int): List<TmdbItem> {
        val saga = detail(MediaKind.MOVIE, id).saga ?: return emptyList()
        return get<TmdbSaga>("/collection/${saga.id}").parts
            .filter { !it.posterPath.isNullOrBlank() }
            .sortedWith(compareBy(nullsLast()) { isoDate(it.releaseDate) })
    }

    /**
     * Critiques écrites TMDb d'un titre. Elles sont presque toujours en anglais (TMDb ne les localise
     * pas) : on les demande en anglais ici, la traduction en français se fait côté appelant.
     */
    suspend fun reviews(kind: MediaKind, id: Int): List<TmdbReview> =
        get<TmdbReviewPage>("/${kind.path}/$id/reviews", mapOf("language" to "en-US")).results
            .filter { it.content.isNotBlank() }
            .take(10)

    /** Distribution d'un titre (film/série), dans l'ordre d'affichage de TMDb. */
    suspend fun titleCast(kind: MediaKind, id: Int): List<TmdbCastMember> =
        get<TmdbCast>("/${kind.path}/$id/credits").cast
            .filter { it.name.isNotBlank() }
            .sortedBy { it.order }
            .take(24)

    /**
     * Fiches TMDb correspondant à un titre. Un même titre peut désigner plusieurs œuvres : on garde celles
     * qui portent exactement ce nom, sinon le seul premier résultat. Sans ce tri, une fiche sans
     * bande-annonce française nous ferait lire celle d'un autre film.
     */
    private suspend fun resolveIds(kind: MediaKind, title: String, year: Int?): List<Int> {
        val params = buildMap {
            put("query", title)
            if (year != null) put(if (kind == MediaKind.MOVIE) "year" else "first_air_date_year", year.toString())
        }
        val results = get<TmdbPage>("/search/${kind.path}", params).results
        val sameTitle = results.filter { item ->
            listOf(item.title, item.name, item.originalTitle, item.originalName).any { it.equals(title, ignoreCase = true) }
        }
        return sameTitle.ifEmpty { results.take(1) }.take(CANDIDATES).map { it.id }
    }

    /**
     * Bande-annonce sur YouTube, ou null. Dans l'ordre : la française nette de TMDb, une française en HD trouvée sur
     * YouTube avec le titre français de la fiche, l'anglaise en HD de TMDb, puis une française floue.
     */
    suspend fun trailer(kind: MediaKind, id: Int): Trailer? = cachedTrailer("${kind.path}:$id") {
        orYoutube(tmdbTrailers(kind, id)) { youtube, hdOnly ->
            val item = detail(kind, id)
            youtube.find(item.displayTitle, item.year, series = kind == MediaKind.TV, hdOnly = hdOnly, blurry = blurryKeys())
        }
    }

    /**
     * Bande-annonce d'un titre. La fiche TMDb connue fait foi ; sans elle, on passe par la recherche et on garde la
     * première bande-annonce française trouvée parmi les fiches de ce nom, puis YouTube, puis l'anglaise.
     */
    suspend fun trailer(kind: MediaKind, title: String, year: Int?, knownId: Int?): Trailer? {
        if (knownId != null) return trailer(kind, knownId)
        return cachedTrailer("${kind.path}:$title:$year") {
            var known = TmdbTrailers(null, null)
            for (id in resolveIds(kind, title, year)) {
                val found = tmdbTrailers(kind, id)
                if (found.french != null) {
                    known = found
                    break
                }
                if (known.english == null) known = found
            }
            orYoutube(known) { youtube, hdOnly ->
                youtube.find(title, year, series = kind == MediaKind.TV, hdOnly = hdOnly, blurry = blurryKeys())
            }
        }
    }

    /** Ce que TMDb a de mieux dans chaque langue. */
    private class TmdbTrailers(val french: TmdbVideo?, val english: TmdbVideo?)

    /**
     * Applique l'ordre de [trailer]. Un teaser français net vaut mieux que l'anglaise, mais cède à une vraie
     * bande-annonce française, comme une vidéo dont rien ne confirme la langue. Une recherche
     * YouTube qui échoue ne retire rien à ce que TMDb a donné.
     */
    private inline fun orYoutube(known: TmdbTrailers, search: (YoutubeTrailers, hdOnly: Boolean) -> YoutubeVideo?): Trailer? {
        val french = known.french?.let { Trailer(it.key, teaser = !it.isTrailer) }
        // Taille 0 : TMDb ne la donne pas, rien ne dit que la vidéo est floue.
        val sharp = known.french != null && (known.french.size == 0 || known.french.size >= HD)
        if (sharp && french?.teaser == false && !known.french.doubtful) return french
        val best = if (sharp) french else known.english?.let { Trailer(it.key, teaser = !it.isTrailer, english = true) } ?: french
        if (youtube == null) return best
        return try {
            search(youtube, best != null)?.asTrailer()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (best == null) throw e
            null
        } ?: best
    }

    private fun YoutubeVideo.asTrailer() = Trailer(id, isTeaser)

    /**
     * Bande-annonce en français d'un film ou d'une série qui passe à la télé, dont on n'a que le nom et, pour un film,
     * l'année. Le nom doit être exactement le même. Entre homonymes, l'année tranche pour un film, sinon il en faut un
     * nettement plus connu que les autres : mieux vaut l'image du programme que la bande-annonce d'un autre titre.
     */
    suspend fun broadcastTrailer(kind: MediaKind, title: String, year: Int?): Trailer? = cachedTrailer("tv:${kind.path}:$title:$year") {
        val wanted = plainWords(title)
        val candidates = get<TmdbPage>("/search/${kind.path}", mapOf("query" to title)).results
            .filter { item -> listOf(item.title, item.name, item.originalTitle, item.originalName).any { it != null && plainWords(it) == wanted } }
            // Pour une série, l'année de la grille est celle de l'épisode : elle ne départage rien.
            .filter { item -> kind == MediaKind.TV || year == null || item.year?.let { abs(it - year) <= 1 } == true }
            .sortedByDescending { it.popularity }
        val item = candidates.firstOrNull()
            ?.takeIf { best -> candidates.drop(1).all { it.popularity * CLEARLY_BETTER_KNOWN < best.popularity } }
            ?: return@cachedTrailer null
        val found = trailer(kind, item.id)
        if (found != null && !found.english) return@cachedTrailer found
        // La fiche peut porter un nom plus long (« NCIS : Enquêtes spéciales »), et YouTube celui de la télé. Les
        // bandes-annonces d'une série sont datées de leur saison, pas de ses débuts.
        if (plainWords(item.displayTitle) == wanted) return@cachedTrailer found
        youtube?.find(title, item.year.takeIf { kind == MediaKind.MOVIE }, series = kind == MediaKind.TV, hdOnly = found != null, blurry = blurryKeys())?.asTrailer()
            ?: found
    }

    /**
     * Le lecteur vient de constater que [key] est floue : TMDb se trompe parfois sur la taille, et YouTube ne la dit
     * qu'une fois la lecture lancée. Rend la bande-annonce à jouer à la place, ou null s'il n'y a pas mieux.
     */
    suspend fun insteadOf(key: String): Trailer? {
        if (!withContext(Dispatchers.IO) { blurry.add(key) }) return null
        val stale = trailerCache.filterValues { it.trailer?.key == key }
        stale.keys.forEach(trailerCache::remove)
        return stale.mapNotNull { (name, entry) -> cachedTrailer(name, entry.load) }.minByOrNull { it.english }?.takeIf { it.key != key }
    }

    private suspend fun blurryKeys(): Set<String> = withContext(Dispatchers.IO) { blurry.all() }

    private suspend fun cachedTrailer(key: String, load: suspend () -> Trailer?): Trailer? {
        val known = trailerCache[key]?.takeIf { now() - it.at < TRAILER_TTL_MS }
            ?: CachedTrailer(now(), load(), load).also { trailerCache[key] = it }
        return known.trailer
    }

    /** Les deux langues tiennent dans une seule requête. */
    private suspend fun tmdbTrailers(kind: MediaKind, id: Int): TmdbTrailers {
        val blurry = blurryKeys()
        val all = get<TmdbVideos>("/${kind.path}/$id/videos", mapOf("language" to "fr-FR", "include_video_language" to "fr,en")).results
            .map { if (it.key in blurry) it.copy(size = 1) else it }
        return TmdbTrailers(pickFrenchTrailer(all), pickEnglishTrailer(all))
    }

    /**
     * Meilleure bande-annonce française, ou null. TMDb classe aussi en « fr » les versions originales
     * sous-titrées : seul leur nom les trahit. Les extraits et making-of ne comptent pas, même déclarés bandes-annonces. À défaut de
     * version de France, une version québécoise reste acceptée. Une vidéo floue ne sert que s'il n'y a rien de mieux.
     */
    private fun pickFrenchTrailer(all: List<TmdbVideo>): TmdbVideo? =
        all.filter {
            it.site.equals("YouTube", ignoreCase = true) && it.key.isNotBlank() &&
                it.language.equals("fr", ignoreCase = true) &&
                (it.isTrailer || it.isTeaser) &&
                !EXCERPT.containsMatchIn(plainWords(it.name)) &&
                (FRENCH_DUB.containsMatchIn(it.name) || !ORIGINAL_VERSION.containsMatchIn(it.name))
        }.sortedWith(
            compareBy<TmdbVideo> { it.doubtful }
                .thenBy { it.country.equals("CA", ignoreCase = true) }
                .thenByDescending { it.isTrailer }
                .thenByDescending { it.size >= HD }
                .thenByDescending { it.official }
                // Au-delà du 1080p, rien à gagner : l'aperçu ne joue pas de 4K.
                .thenByDescending { minOf(it.size, FULL_HD) },
        ).firstOrNull()

    /**
     * Classée en français, mais rien dans le nom ne le confirme : « Official Final Trailer », « Les premières minutes ».
     * Sur 172 titres populaires, 9 choix étaient ainsi, et aucun n'était une vraie bande-annonce française de studio.
     */
    private val TmdbVideo.doubtful: Boolean
        get() = name.isNotBlank() && !FRENCH_NAME.containsMatchIn(plainWords(name))

    /** Meilleure bande-annonce anglaise en HD, ou null : floue, elle ne vaut pas mieux que la française. */
    private fun pickEnglishTrailer(all: List<TmdbVideo>): TmdbVideo? =
        all.filter {
            it.site.equals("YouTube", ignoreCase = true) && it.key.isNotBlank() &&
                it.language.equals("en", ignoreCase = true) && it.size >= HD &&
                (it.isTrailer || it.isTeaser) &&
                !ENGLISH_EXCERPT.containsMatchIn(plainWords(it.name))
        }.sortedWith(
            compareByDescending<TmdbVideo> { it.isTrailer }
                .thenByDescending { "trailer" in it.name.lowercase() }
                .thenByDescending { it.official }
                .thenByDescending { minOf(it.size, FULL_HD) },
        ).firstOrNull()

    companion object {
        private const val BASE = "https://api.themoviedb.org/3"
        private const val IMAGE = "https://image.tmdb.org/t/p"
        /** Nombre de fiches TMDb essayées pour un titre avant d'abandonner la bande-annonce. */
        private const val CANDIDATES = 3
        /** Entre homonymes, combien de fois plus populaire doit être celui qu'on retient. */
        private const val CLEARLY_BETTER_KNOWN = 4
        /** Nom d'une vidéo en version originale : « VOST », « VOSTFR », « VO », « sous-titrée »… */
        private val ORIGINAL_VERSION = Regex("""\b(vost\w*|vo|v\.o|subtitled)\b|\bsous[- ]titr""", RegexOption.IGNORE_CASE)
        /** Nom d'un extrait ou d'un résumé, que TMDb range parfois parmi les bandes-annonces. */
        private val EXCERPT = Regex("""\b(clip|extraits?|resume|making of)\b""")
        private val ENGLISH_EXCERPT = Regex("""\b(clip|scene|sizzle|promo|featurette|making of|box set|review|reaction)\b""")
        /** Nom d'une vidéo doublée en français, même si la VOST y est aussi citée. */
        private val FRENCH_DUB = Regex("""\b(vf[fq]?|version française)\b""", RegexOption.IGNORE_CASE)
        private val FRENCH_NAME = Regex("""\b(bandes? annonces?|ba|vf[fq]?|francais\w*|officiel\w*)\b""")
        /** Pages TMDb agrégées pour les Nouveautés (20 résultats par page). */
        private const val NEW_RELEASES_PAGES = 3
        private const val UPCOMING_MONTHS = 6L
        private const val UPCOMING_PAGES = 2
        private const val DETAILS_AT_ONCE = 6
        private const val UPCOMING_TTL_MS = 6 * 60 * 60 * 1000L
        private const val GENRE_PAGES = 3
        private const val GENRES_AT_ONCE = 3
        /** Journaux télévisés, téléréalité, feuilletons quotidiens et débats. */
        private val NOT_SERIES = setOf(10763, 10764, 10766, 10767)
        private const val SEASONAL_PAGES = 5
        private const val SEASONAL_TTL_MS = 6 * 60 * 60 * 1000L
        /** Au-delà, le logo de Plex s'affiche sans vérification. */
        private const val LOGO_CHECK_MS = 3_000L

        private const val HD = 720
        private const val FULL_HD = 1080

        /** S'ajoute aux 6 h de cache réseau des réponses TMDb (voir HomingApp). */
        private const val TRAILER_TTL_MS = 3 * 60 * 60 * 1000L

        private const val RELEASES_TTL_MS = 15 * 60 * 1000L

        fun poster(path: String?, size: String = "w500") = path?.takeIf { it.isNotBlank() }?.let { "$IMAGE/$size$it" }
        fun backdrop(path: String?, size: String = "w1280") = path?.takeIf { it.isNotBlank() }?.let { "$IMAGE/$size$it" }
        fun still(path: String?, size: String = "w300") = path?.takeIf { it.isNotBlank() }?.let { "$IMAGE/$size$it" }

        /** Certains logos sont déposés en SVG, que l'app ne sait pas décoder : TMDb sert le même en PNG à la même adresse. */
        fun logo(path: String?, size: String = "w92") =
            path?.takeIf { it.isNotBlank() }?.let { "$IMAGE/$size${if (it.endsWith(".svg", ignoreCase = true)) it.dropLast(4) + ".png" else it}" }

        fun profile(path: String?, size: String = "w185") = path?.takeIf { it.isNotBlank() }?.let { "$IMAGE/$size$it" }

        /** Du moins bon au meilleur logo-titre : par langue, puis celui de France, puis par note. */
        private val LOGO_ORDER = compareBy<TmdbImageFile> { logoLangRank(it.language) }
            .thenBy { it.language == "fr" && it.country == "FR" }
            .thenBy { it.voteAverage }

        /** Priorité de langue d'un logo-titre : français d'abord, puis anglais, puis neutre (sans langue). */
        private fun logoLangRank(lang: String?) = when (lang) {
            "fr" -> 3
            "en" -> 2
            null, "" -> 1
            else -> 0
        }
    }
}
