package io.github.gmalfray.homing.data.plex

import io.github.gmalfray.homing.data.cast.CastStep
import io.github.gmalfray.homing.data.cast.CastWay
import io.github.gmalfray.homing.data.reported
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.TrackChoice
import io.github.gmalfray.homing.data.playback.pickAudio
import io.github.gmalfray.homing.data.playback.pickText
import io.github.gmalfray.homing.data.RecentMap
import io.github.gmalfray.homing.data.text
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class PlexClient(
    private val http: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis,
    private val settings: suspend () -> AppSettings,
) {

    // Résultats de recherche gardés pour la session : les Nouveautés interrogent la bibliothèque pour
    // chaque titre, souvent les mêmes d'une plateforme à l'autre.
    private val searchCache = java.util.concurrent.ConcurrentHashMap<String, List<PlexItem>>()

    // Médias déjà reçus dans une liste (rangée, grille, recherche), pour annoncer une fiche avant sa réponse.
    private val listed = RecentMap<String, PlexItem>(400)

    /** Ce qu'une liste a déjà appris de ce média (fond, titre, type), ou null. La fiche complète suit. */
    fun preview(ratingKey: String): PlexItem? = listed[ratingKey]

    private fun url(s: AppSettings, path: String, params: Map<String, String> = emptyMap()): HttpUrl {
        val builder = (s.plexServerUrl + path).toHttpUrl().newBuilder()
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build()
    }

    // Réponses de liste gardées quelques secondes, et demandes identiques en cours partagées : le launcher, l'app et
    // plusieurs écrans ouverts coup sur coup demandent souvent la même chose (rangées, nombre de titres d'une
    // bibliothèque). Toute écriture vers Plex (vu, progression, pistes) les oublie. Les fiches n'y passent pas :
    // leur progression doit être celle du moment.
    private val memo = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MediaContainer>>()
    private val pending = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<MediaContainer>>()

    private fun forgetLists() = memo.clear()

    private suspend fun get(path: String, params: Map<String, String> = emptyMap(), keep: Boolean = !path.startsWith("/library/metadata/")): MediaContainer {
        val s = settings()
        check(s.plexReady) { "Serveur Plex non configuré" }
        val address = url(s, path, params)
        val key = s.plexServerToken.hashCode().toString() + " " + address
        if (keep) memo[key]?.takeIf { now() - it.first < LIST_MEMO_MS }?.let { return it.second }
        val mine = kotlinx.coroutines.CompletableDeferred<MediaContainer>()
        val running = pending.putIfAbsent(key, mine)
        if (running != null) {
            try {
                return running.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                // C'est l'autre demande qui a été annulée, pas celle-ci : on la refait.
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                return get(path, params, keep)
            }
        }
        try {
            val container = fetch(s, address)
            if (keep) {
                // Les réponses périmées ne restent pas en mémoire : une page de bibliothèque peut être grosse.
                val at = now()
                memo.entries.removeIf { at - it.value.first >= LIST_MEMO_MS }
                memo[key] = at to container
            }
            mine.complete(container)
            return container
        } catch (e: Throwable) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            pending.remove(key, mine)
        }
    }

    private suspend fun fetch(s: AppSettings, address: HttpUrl): MediaContainer {
        val request = Request.Builder().url(address).plexHeaders(s.clientId, s.plexServerToken).build()
        val body = http.text(request)
        // Décodage hors du thread appelant (souvent le Main) : les conteneurs de bibliothèque sont gros.
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            AppJson.decodeFromString<PlexResponse>(body).container.also { c ->
                c.metadata.forEach { listed[it.ratingKey] = it }
                c.hubs.forEach { hub -> hub.metadata.forEach { listed[it.ratingKey] = it } }
            }
        }
    }

    private suspend fun ping(path: String, params: Map<String, String>) {
        forgetLists()
        val s = settings()
        val request = Request.Builder().url(url(s, path, params)).plexHeaders(s.clientId, s.plexServerToken).build()
        http.text(request)
    }

    /** Réponse brute, demandée en français : les libellés des réglages sont écrits par le serveur. */
    private suspend fun raw(path: String, params: Map<String, String> = emptyMap()): String {
        val s = settings()
        check(s.plexReady) { "Serveur Plex non configuré" }
        val request = Request.Builder().url(url(s, path, params)).plexHeaders(s.clientId, s.plexServerToken)
            .header("Accept-Language", "fr").header("X-Plex-Language", "fr").build()
        return http.text(request)
    }

    suspend fun serverId(): String = parseServerId(raw("/identity"))

    suspend fun serverInfo(): PlexServerInfo = parseServerInfo(raw("/"))

    /** Processeur et mémoire. Null quand le serveur ne les mesure pas, en général faute de Plex Pass. */
    suspend fun serverUsage(): PlexUsage? = parseUsage(raw("/statistics/resources", mapOf("timespan" to "6")))

    /** Lectures en cours. Réservé au propriétaire du serveur. */
    suspend fun sessions(): List<PlexSession> = parseSessions(raw("/status/sessions"))

    /** Réglages du serveur, en lecture. Réservé au propriétaire du serveur. */
    suspend fun serverSettings(): List<PlexSetting> = parseServerSettings(raw("/:/prefs"))

    /** Bibliothèques de films et de séries (la musique et les photos sont ignorées). */
    suspend fun libraries(): List<PlexDirectory> =
        get("/library/sections").directories.filter { it.type == "movie" || it.type == "show" }

    suspend fun onDeck(): List<PlexItem> = get("/library/onDeck", mapOf("includeGuids" to "1")).metadata

    /**
     * Ajouts récents d'une bibliothèque, groupés comme l'appli Plex : une saison entière ou une série
     * entière devient une seule carte (type `season`/`show`, avec `leafCount`), un épisode seul reste un
     * épisode. On passe par le hub promu du serveur, qui fait ce regroupement ; à défaut on retombe sur
     * l'endpoint brut (liste d'épisodes non groupée).
     */
    suspend fun recentlyAdded(sectionKey: String, limit: Int = 30): List<PlexItem> {
        val grouped = runCatching { recentlyAddedHub(sectionKey, limit) }.reported("Plex · ajouts récents").getOrDefault(emptyList())
        if (grouped.isNotEmpty()) return grouped
        return get(
            "/library/sections/$sectionKey/recentlyAdded",
            mapOf("includeGuids" to "1", "X-Plex-Container-Start" to "0", "X-Plex-Container-Size" to limit.toString()),
        ).metadata
    }

    private suspend fun recentlyAddedHub(sectionKey: String, limit: Int): List<PlexItem> {
        val container = get(
            "/hubs/promoted",
            mapOf(
                "contentDirectoryID" to sectionKey,
                "count" to limit.toString(),
                "includeGuids" to "1",
                "X-Plex-Container-Start" to "0",
                "X-Plex-Container-Size" to limit.toString(),
            ),
        )
        // Le hub « récemment ajoutés » de cette section (ex. `tv.recentlyadded.4`, `movie.recentlyadded.1`).
        return container.hubs.firstOrNull {
            it.hubIdentifier.contains(".recentlyadded.") && it.hubIdentifier.endsWith(".$sectionKey")
        }?.metadata.orEmpty()
    }

    /**
     * Les contenus les plus regardés du serveur, tous comptes confondus (endpoint « Top Watched »).
     * `type` : 1 = films, 2 = séries. Rend une liste vide si le serveur ne fournit pas ces statistiques.
     */
    suspend fun topWatched(type: Int, limit: Int = 20): List<PlexItem> =
        get(
            "/library/all/top",
            mapOf("type" to type.toString(), "limit" to limit.toString(), "includeGuids" to "1"),
        ).metadata

    /** Une page du contenu d'une bibliothèque, selon le tri et les filtres Plex demandés. Rend aussi le total. */
    suspend fun libraryPage(
        section: PlexDirectory,
        start: Int,
        size: Int,
        sort: String = "titleSort",
        filters: Map<String, String> = emptyMap(),
        keep: Boolean = true,
    ): Pair<List<PlexItem>, Int> {
        val container = get(
            "/library/sections/${section.key}/all",
            buildMap {
                put("type", if (section.type == "show") "2" else "1")
                put("sort", sort)
                // Inclut les <Guid> (dont tmdb://…) dès la liste, pour le logo de plateforme sur les vignettes.
                put("includeGuids", "1")
                put("X-Plex-Container-Start", start.toString())
                put("X-Plex-Container-Size", size.toString())
                putAll(filters)
            },
            keep,
        )
        return container.metadata to (container.totalSize ?: container.metadata.size)
    }

    /**
     * Tous les titres d'une bibliothèque, sans leurs résumés, fichiers ni distribution : la recherche
     * tolérante aux fautes les compare un à un, et une petite box doit pouvoir les garder en mémoire.
     */
    suspend fun allTitles(section: PlexDirectory): List<PlexItem> {
        val light = mapOf("excludeFields" to "summary,tagline", "excludeElements" to "Media,Genre,Role,Director,Writer,Country,Collection")
        val titles = mutableListOf<PlexItem>()
        do {
            val (page, total) = libraryPage(section, titles.size, TITLES_PAGE, filters = light, keep = false)
            // Les serveurs qui ignorent ces exclusions renvoient tout : on allège aussi de notre côté.
            page.mapTo(titles) { it.copy(summary = null, tagline = null, media = emptyList(), genres = emptyList(), roles = emptyList(), directors = emptyList()) }
        } while (page.isNotEmpty() && titles.size < total)
        return titles
    }

    /** Les genres disponibles dans une bibliothèque (pour filtrer). `key` = valeur de filtre, `title` = libellé. */
    suspend fun genres(section: PlexDirectory): List<PlexDirectory> =
        runCatching { get("/library/sections/${section.key}/genre").directories }.reported("Plex · genres").getOrDefault(emptyList())

    /** Numéros des épisodes d'une série présents sur le serveur, par saison. */
    suspend fun ownedEpisodes(showKey: String): Map<Int, Set<Int>> =
        get("/library/metadata/$showKey/allLeaves").metadata
            .filter { it.parentIndex != null && it.index != null }
            .groupBy({ it.parentIndex!! }, { it.index!! })
            .mapValues { it.value.toSet() }

    suspend fun metadata(ratingKey: String): PlexItem =
        get(
            "/library/metadata/$ratingKey",
            mapOf("includeMarkers" to "1", "includeChapters" to "1", "includeGuids" to "1"),
        ).metadata.firstOrNull() ?: error("Média introuvable")

    suspend fun children(ratingKey: String): List<PlexItem> =
        get("/library/metadata/$ratingKey/children").metadata

    /** Films et séries de la bibliothèque qui correspondent à la recherche. */
    suspend fun search(query: String): List<PlexItem> {
        searchCache[query]?.let { return it }
        val result = get("/hubs/search", mapOf("query" to query, "limit" to "30", "includeGuids" to "1")).hubs
            .filter { it.type == "movie" || it.type == "show" }
            .flatMap { it.metadata }
        searchCache[query] = result
        return result
    }

    /** Le titre de la bibliothèque qui porte cet identifiant de catalogue Plex, ou null s'il n'y est pas. */
    suspend fun byCatalogId(type: String, id: String): PlexItem? = get(
        "/library/all",
        mapOf("type" to if (type == "show") "2" else "1", "guid" to "plex://$type/$id", "includeGuids" to "1"),
    ).metadata.firstOrNull { it.guid == "plex://$type/$id" }

    suspend fun refreshLibrary(sectionKey: String) = ping("/library/sections/$sectionKey/refresh", emptyMap())

    suspend fun reportTimeline(item: PlexItem, state: String, positionMs: Long, durationMs: Long) = ping(
        "/:/timeline",
        mapOf(
            "ratingKey" to item.ratingKey,
            "key" to "/library/metadata/${item.ratingKey}",
            "state" to state,
            "time" to positionMs.coerceAtLeast(0).toString(),
            "duration" to durationMs.coerceAtLeast(0).toString(),
        ),
    )

    suspend fun markWatched(ratingKey: String) = ping(
        "/:/scrobble", mapOf("identifier" to "com.plexapp.plugins.library", "key" to ratingKey),
    )

    suspend fun markUnwatched(ratingKey: String) = ping(
        "/:/unscrobble", mapOf("identifier" to "com.plexapp.plugins.library", "key" to ratingKey),
    )

    /**
     * Retire un titre de « Continuer à regarder » (rangée Reprendre) sans effacer la progression : endpoint
     * dédié des serveurs Plex récents (PUT). Un échec est rendu tel quel : marquer « non vu » le sortirait
     * aussi de la rangée, mais en effaçant la progression.
     */
    suspend fun removeFromContinueWatching(ratingKey: String) {
        forgetLists()
        val s = settings()
        check(s.plexReady) { "Serveur Plex non configuré" }
        val request = Request.Builder()
            .url(url(s, "/actions/removeFromContinueWatching", mapOf("ratingKey" to ratingKey)))
            .plexHeaders(s.clientId, s.plexServerToken)
            .put(ByteArray(0).toRequestBody(null))
            .build()
        http.text(request)
    }

    /**
     * Enregistre sur Plex la langue et les sous-titres voulus pour ce fichier, comme le fait l'appli Plex. À appeler
     * seulement avant une conversion : c'est la seule façon d'en choisir la langue. Ne fait rien si Plex a déjà
     * les bonnes pistes. [withText] à faux retire les sous-titres, même ceux notés par un premier appel.
     */
    suspend fun selectTracks(item: PlexItem, choice: TrackChoice, withText: Boolean = true) {
        val s = settings()
        val part = item.media.firstOrNull()?.parts?.firstOrNull()?.takeIf { it.id > 0 && it.streams.isNotEmpty() } ?: return
        val audios = part.streams.filter { it.streamType == PlexStream.AUDIO }
        val texts = part.streams.filter { it.streamType == PlexStream.TEXT }
        val current = audios.firstOrNull { it.selected }
        val audio = pickAudio(audios.map { it.toTrack() }, s.frenchAudio, choice)?.let(audios::get)
        val text = pickText(texts.map { it.toTrack() }, (audio ?: current ?: audios.firstOrNull())?.toTrack(), s.subtitleMode, choice)?.let(texts::get)
        val params = buildMap {
            if (audio != null && audio != current) put("audioStreamID", audio.id.toString())
            // 0 : aucun sous-titre.
            if (!withText) put("subtitleStreamID", "0")
            else if (text != texts.firstOrNull { it.selected }) put("subtitleStreamID", (text?.id ?: 0).toString())
        }
        if (params.isEmpty()) return
        forgetLists()
        val request = Request.Builder()
            .url(url(s, "/library/parts/${part.id}", params + ("allParts" to "1")))
            .plexHeaders(s.clientId, s.plexServerToken)
            .put(ByteArray(0).toRequestBody(null))
            .build()
        http.text(request)
    }

    /** Un épisode au hasard d'une série, hors épisodes spéciaux et si possible hors de ceux déjà [played]. */
    suspend fun randomEpisode(showKey: String, played: Set<String> = emptySet()): PlexItem? {
        val all = get("/library/metadata/$showKey/allLeaves").metadata.filter { it.type == "episode" && it.parentIndex != 0 }
        return all.filter { it.ratingKey !in played }.randomOrNull() ?: all.filter { it.ratingKey != played.lastOrNull() }.randomOrNull()
    }

    /** L'épisode qui suit : le suivant de la saison, sinon le premier de la saison suivante. */
    suspend fun nextEpisode(ep: PlexItem): PlexItem? {
        if (ep.type != "episode") return null
        val seasonKey = ep.parentRatingKey ?: return null
        val siblings = children(seasonKey).filter { it.type == "episode" }.sortedBy { it.index ?: 0 }
        val idx = siblings.indexOfFirst { it.ratingKey == ep.ratingKey }
        if (idx >= 0 && idx + 1 < siblings.size) return siblings[idx + 1]
        val showKey = ep.grandparentRatingKey ?: return null
        val seasons = children(showKey).filter { it.type == "season" && (it.index ?: -1) > 0 }.sortedBy { it.index ?: 0 }
        val here = seasons.indexOfFirst { it.ratingKey == seasonKey }
        val nextSeason = seasons.getOrNull(here + 1) ?: return null
        return children(nextSeason.ratingKey).filter { it.type == "episode" }.minByOrNull { it.index ?: 0 }
    }

    /**
     * Jeton provisoire du serveur, à confier à un appareil Cast : les autres téléphones du réseau peuvent lire l'adresse
     * de la vidéo en cours, donc le vrai jeton n'a pas à s'y trouver.
     */
    suspend fun temporaryToken(): String =
        AppJson.decodeFromString<PlexTokenResponse>(raw("/security/token", mapOf("type" to "delegation", "scope" to "all"))).container.token
            .ifBlank { error("Plex n'a pas donné de jeton provisoire") }

    /** Ce que Plex répond à une demande de conversion, avant de la lancer. */
    suspend fun castDecision(item: PlexItem, step: CastStep, session: String): PlexDecision {
        val s = settings()
        val request = Request.Builder().url(castUrl(s, item, step, session, s.plexServerToken, "decision")).header("Accept", "application/json").build()
        return AppJson.decodeFromString<PlexDecisionResponse>(http.text(request)).container
    }

    /**
     * Sous-titres en texte choisis par [selectTracks], tels que Plex les donne (SRT ou ASS). Ceux rangés dans un MKV
     * demandent à Plex de parcourir tout le fichier : c'est long pour un gros film.
     */
    suspend fun castSubtitles(item: PlexItem, stream: PlexStream): String {
        val s = settings()
        subtitleUrl(s, stream)?.let { return http.text(Request.Builder().url(it).build()) }
        val session = UUID.randomUUID().toString()
        val step = CastStep(CastWay.COPY, flow = "mkv")
        return try {
            // Sans la question d'abord, Plex renvoie une réponse vide.
            http.text(Request.Builder().url(castUrl(s, item, step, session, s.plexServerToken, "decision", sidecar = true)).build())
            http.text(Request.Builder().url(castUrl(s, item, step, session, s.plexServerToken, "subtitles", sidecar = true)).build())
        } finally {
            withContext(NonCancellable) { runCatching { stopConversion(session) } }
        }
    }

    /** Garde en vie une conversion que l'appareil Cast a mise en pause. */
    suspend fun keepConversion(session: String) = ping("/video/:/transcode/universal/ping", mapOf("session" to session))

    /** Arrête une conversion : le serveur n'en mène qu'un nombre limité à la fois. */
    suspend fun stopConversion(session: String) = ping("/video/:/transcode/universal/stop", mapOf("session" to session))

    companion object {
        /** Titres demandés par requête pour parcourir une bibliothèque entière. */
        private const val TITLES_PAGE = 300
        /** Durée pendant laquelle une même liste n'est pas redemandée à Plex. */
        internal const val LIST_MEMO_MS = 30_000L

        /** Image redimensionnée par le serveur : inutile de charger une affiche 4K pour une vignette. */
        fun imageUrl(s: AppSettings, path: String?, width: Int, height: Int): String? {
            if (path.isNullOrBlank() || !s.plexReady) return null
            return (s.plexServerUrl + "/photo/:/transcode").toHttpUrl().newBuilder()
                .addQueryParameter("width", width.toString())
                .addQueryParameter("height", height.toString())
                .addQueryParameter("minSize", "1")
                .addQueryParameter("upscale", "1")
                .addQueryParameter("url", path)
                .addQueryParameter("X-Plex-Token", s.plexServerToken)
                .build().toString()
        }

        /** URL directe d'une image (logo transparent…) sans passer par le transcodeur, pour garder l'alpha du PNG. */
        fun rawImageUrl(s: AppSettings, path: String?): String? {
            if (path.isNullOrBlank() || !s.plexReady) return null
            return (s.plexServerUrl + path).toHttpUrl().newBuilder()
                .addQueryParameter("X-Plex-Token", s.plexServerToken)
                .build().toString()
        }

        /** Lecture directe du fichier, sans transcodage. */
        fun directPlayUrl(s: AppSettings, item: PlexItem): String? {
            val part = item.media.firstOrNull()?.parts?.firstOrNull()?.key ?: return null
            return (s.plexServerUrl + part).toHttpUrl().newBuilder()
                .addQueryParameter("X-Plex-Token", s.plexServerToken).build().toString()
        }

        /** Image de la vidéo à un instant donné, ou null si le serveur ne prépare pas ces vignettes. */
        fun videoThumbUrl(s: AppSettings, item: PlexItem, positionMs: Long): String? {
            val part = item.media.firstOrNull()?.parts?.firstOrNull()?.takeIf { it.id > 0 } ?: return null
            if (part.indexes?.split(',')?.contains("sd") != true) return null
            return rawImageUrl(s, "/library/parts/${part.id}/indexes/sd/$positionMs")
        }

        /**
         * Flux HLS transcodé par le serveur, utilisé quand l'appareil ne sait pas lire le fichier. Plex y met les
         * pistes sélectionnées sur le fichier, quoi qu'on demande ici : voir [selectTracks].
         */
        fun transcodeUrl(s: AppSettings, item: PlexItem, session: String = UUID.randomUUID().toString()): String =
            (s.plexServerUrl + "/video/:/transcode/universal/start.m3u8").toHttpUrl().newBuilder()
                .addQueryParameter("path", "/library/metadata/${item.ratingKey}")
                .addQueryParameter("mediaIndex", "${item.mediaIndex}")
                .addQueryParameter("partIndex", "0")
                .addQueryParameter("protocol", "hls")
                .addQueryParameter("directPlay", "0")
                .addQueryParameter("directStream", "1")
                .addQueryParameter("fastSeek", "1")
                .addQueryParameter("videoQuality", "100")
                .addQueryParameter("maxVideoBitrate", "20000")
                .addQueryParameter("videoResolution", "1920x1080")
                .addQueryParameter("subtitles", "burn")
                .addQueryParameter("session", session)
                .addQueryParameter("X-Plex-Platform", "Chrome")
                .addQueryParameter("X-Plex-Product", PLEX_PRODUCT)
                .addQueryParameter("X-Plex-Client-Identifier", s.clientId)
                .addQueryParameter("X-Plex-Token", s.plexServerToken)
                .build().toString()

        /** Adresse d'un fichier de sous-titres, en SRT. */
        private fun subtitleUrl(s: AppSettings, stream: PlexStream): String? = stream.key?.let { key ->
            (s.plexServerUrl + key).toHttpUrl().newBuilder().addQueryParameter("encoding", "utf-8").addQueryParameter("format", "srt")
                .addQueryParameter("X-Plex-Token", s.plexServerToken).build().toString()
        }

        /** Adresse de la vidéo pour un appareil Cast. [offsetMs] : où commence un flux continu, sinon ignoré. [sidecar] : sous-titres à part. [file] à « decision » : ce que Plex en ferait, sans rien lancer. */
        fun castUrl(s: AppSettings, item: PlexItem, step: CastStep, session: String, token: String, file: String = if (step.flow != null) "start" else if (step.dash) "start.mpd" else "start.m3u8", offsetMs: Long = 0, sidecar: Boolean = false): String {
            if (step.way == CastWay.FILE) {
                val part = item.media.first().parts.first().key
                return (s.plexServerUrl + part).toHttpUrl().newBuilder().addQueryParameter("X-Plex-Token", token).build().toString()
            }
            return (s.plexServerUrl + "/video/:/transcode/universal/$file").toHttpUrl().newBuilder()
                .addQueryParameter("path", "/library/metadata/${item.ratingKey}")
                .addQueryParameter("mediaIndex", "${item.mediaIndex}")
                .addQueryParameter("partIndex", "0")
                .addQueryParameter("protocol", if (step.flow != null) "http" else if (step.dash) "dash" else "hls")
                .apply { if (step.flow != null) addQueryParameter("offset", (offsetMs / 1000).toString()) }
                .addQueryParameter("directPlay", "0")
                .addQueryParameter("directStream", "1")
                .addQueryParameter("fastSeek", "1")
                .addQueryParameter("videoQuality", "100")
                // Ni débit ni taille maximale : même très haute, une limite fait convertir l'image d'un fichier que Plex
                // n'a pas encore analysé en détail.
                .addQueryParameter("subtitles", if (sidecar) "sidecar" else if (step.withText && step.flow == null) "segmented" else "none")
                .addQueryParameter("session", session)
                .addQueryParameter("X-Plex-Platform", "Chrome")
                .addQueryParameter("X-Plex-Product", PLEX_PRODUCT)
                .addQueryParameter("X-Plex-Client-Identifier", s.clientId)
                .addQueryParameter("X-Plex-Client-Profile-Extra", castProfile(step))
                .addQueryParameter("X-Plex-Token", token)
                .build().toString()
        }

        /**
         * Formats qu'un appareil Cast sait lire, à la place de ceux que Plex prête à un navigateur : sans quoi il recopie
         * un son en MP3 que l'appareil refuse, et convertit le HEVC. En HLS, l'image et le son sont ensemble dans les
         * mêmes segments : l'appareil ne sait les séparer qu'en MPEG-TS, un MP4 le laisse bloqué sans image.
         */
        private fun castProfile(step: CastStep): String {
            // Une télé lit l'AC3 de naissance : le son garde ses 5.1 canaux au lieu d'être converti.
            step.flow?.let { container ->
                val sound = if (step.stereo) "aac" else "ac3,aac,eac3,mp3"
                return listOfNotNull(
                    "add-transcode-target(type=videoProfile&context=streaming&protocol=http&container=$container&videoCodec=h264,hevc&audioCodec=$sound&replace=true)",
                    "add-limitation(scope=videoAudioCodec&scopeName=aac&type=upperBound&name=audio.channels&value=2)".takeIf { step.stereo },
                ).joinToString("+")
            }
            val (protocol, container, video) = if (step.dash) Triple("dash", "mp4", "hevc,h264") else Triple("hls", "mpegts", "h264")
            return listOfNotNull(
                "add-transcode-target(type=videoProfile&context=streaming&protocol=$protocol&container=$container&videoCodec=$video&audioCodec=aac&replace=true)",
                "add-transcode-target(type=subtitleProfile&context=all&protocol=hls&container=webvtt&subtitleCodec=webvtt)".takeIf { step.withText },
                "add-limitation(scope=videoAudioCodec&scopeName=aac&type=upperBound&name=audio.channels&value=2)".takeIf { step.stereo },
            ).joinToString("+")
        }
    }
}
