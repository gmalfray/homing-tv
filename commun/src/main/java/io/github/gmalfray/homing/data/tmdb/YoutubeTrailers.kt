package io.github.gmalfray.homing.data.tmdb

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.text
import java.text.Normalizer
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Une vidéo trouvée par la recherche YouTube. [seconds] est null si la durée est absente (direct). */
data class YoutubeVideo(val id: String, val title: String, val seconds: Int?, val channel: String = "") {
    /** « Teaser », ou « bande-annonce teaser » : pas encore la vraie bande-annonce. */
    val isTeaser: Boolean get() = namesTeaser(title)
}

/** Vrai pour un nom de vidéo qui annonce un teaser. */
internal fun namesTeaser(name: String): Boolean = TEASER.containsMatchIn(plainWords(name))

/**
 * Cherche sur YouTube la bande-annonce française que TMDb ne connaît pas. La recherche est celle du site,
 * sans clé d'API : son format n'est pas garanti, d'où une lecture tolérante. Mieux vaut ne rien rendre que
 * lire une autre vidéo, donc le titre du film et la mention du français sont exigés.
 */
class YoutubeTrailers(private val http: OkHttpClient, private val baseUrl: String = BASE) {

    /**
     * [series] : le titre est une série, et les films du même nom ne comptent pas.
     * [hdOnly] : une vraie bande-annonce en HD ou rien, quand on a déjà de quoi se passer d'elle.
     * [blurry] : vidéos dont le lecteur a vu qu'elles ne sont pas en HD.
     *
     * YouTube ne dit la définition d'une vidéo que par son filtre « HD ». On cherche donc avec lui, et sans lui
     * seulement s'il ne donne rien et qu'on n'a rien d'autre.
     */
    suspend fun find(title: String, year: Int?, series: Boolean = false, hdOnly: Boolean = false, blurry: Set<String> = emptySet()): YoutubeVideo? {
        val query = listOfNotNull(title, year?.toString(), "bande annonce VF").joinToString(" ")
        val hd = rankFrenchTrailers(search(query, hd = true), title, year, series)
            .filterNot { it.isTeaser || it.id in blurry || plainWords(it.channel) in FAKE_HD }.take(MAX_CHECKED)
        hd.firstOrNull { isEmbeddable(it.id) }?.let { return it }
        if (hdOnly) return null
        return rankFrenchTrailers(search(query, hd = false), title, year, series)
            .filterNot { it in hd }.take(MAX_CHECKED).firstOrNull { isEmbeddable(it.id) }
    }

    private suspend fun search(query: String, hd: Boolean): List<YoutubeVideo> {
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB")
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "fr")
                    put("gl", "FR")
                }
            }
            put("query", query)
            if (hd) put("params", HD_FILTER)
        }
        val request = Request.Builder().url("$baseUrl/youtubei/v1/search?prettyPrint=false")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val body = http.text(request)
        return withContext(Dispatchers.Default) { parseYoutubeSearch(body) }
    }

    /** Certaines vidéos ne se lisent que sur YouTube : oEmbed les refuse, et notre lecteur aussi. */
    private suspend fun isEmbeddable(id: String): Boolean {
        val url = "$baseUrl/oembed".toHttpUrl().newBuilder()
            .addQueryParameter("url", "https://www.youtube.com/watch?v=$id")
            .addQueryParameter("format", "json")
            .build()
        return try {
            http.text(Request.Builder().url(url).build())
            true
        } catch (_: HttpException) {
            false
        }
    }

    private companion object {
        const val BASE = "https://www.youtube.com"
        const val CLIENT_VERSION = "2.20261201.00.00"
        const val MAX_CHECKED = 3
        /** Le filtre « HD » de la page de recherche, tel qu'elle l'écrit dans son adresse (sp=). */
        const val HD_FILTER = "EgIgAQ=="
    }
}

/** Extrait les vidéos d'une réponse de recherche YouTube, où qu'elles soient dans l'arbre. */
internal fun parseYoutubeSearch(body: String): List<YoutubeVideo> {
    val videos = mutableListOf<YoutubeVideo>()
    fun visit(element: JsonElement) {
        when (element) {
            is JsonObject -> {
                (element["videoRenderer"] as? JsonObject)?.let { it.toVideo()?.let(videos::add) }
                element.values.forEach(::visit)
            }
            is JsonArray -> element.forEach(::visit)
            is JsonPrimitive -> Unit
        }
    }
    visit(AppJson.parseToJsonElement(body))
    return videos.distinctBy { it.id }
}

private fun JsonObject.toVideo(): YoutubeVideo? {
    val id = (this["videoId"] as? JsonPrimitive)?.contentOrNull ?: return null
    val title = youtubeText(this["title"]).ifBlank { return null }
    val seconds = youtubeText(this["lengthText"]).split(":").map { it.trim().toIntOrNull() }
        .takeIf { parts -> parts.none { it == null } }
        ?.fold(0) { total, part -> total * 60 + part!! }
    return YoutubeVideo(id, title, seconds, youtubeText(this["ownerText"]))
}

/** YouTube écrit un texte soit en « simpleText », soit en morceaux « runs ». */
private fun youtubeText(element: JsonElement?): String {
    val node = element as? JsonObject ?: return ""
    (node["simpleText"] as? JsonPrimitive)?.contentOrNull?.let { return it }
    return (node["runs"] as? JsonArray).orEmpty()
        .joinToString("") { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty() }
}

/**
 * Garde les bandes-annonces françaises de ce titre, les teasers en dernier, les « VF » d'abord, sinon dans
 * l'ordre de YouTube. Pour un film ancien, celles qui portent l'année passent devant : ses extraits sont souvent
 * publiés sous le nom de bande-annonce. Pas pour un film récent, où le studio n'écrit pas l'année.
 * Une suite (« Le Chat potté 2 » pour « Le Chat potté ») ou une autre version du film (année éloignée)
 * est écartée, comme un film dont le nom contient celui demandé (« Billie, à la croisée des mondes »).
 */
internal fun rankFrenchTrailers(videos: List<YoutubeVideo>, title: String, year: Int?, series: Boolean = false): List<YoutubeVideo> {
    val wanted = plainWords(title)
    if (wanted.isEmpty()) return emptyList()
    val old = !series && year != null && year < STUDIOS_ON_YOUTUBE
    val titleNumbers = NUMBER.findAll(wanted).map { it.value }.toSet()
    return videos.filter { video ->
        val name = plainWords(video.title)
        // Le nom du film retiré, il ne reste que l'habillage : « bande annonce vf 2026 ».
        val rest = " $name ".replaceFirst(" $wanted ", " | ")
        val years = YEAR.findAll(rest).map { it.value.toInt() }.toList()
        val otherNumbers = NUMBER.findAll(rest.replace(NUMBERED_LABEL, " ")).map { it.value }.filter { it !in titleNumbers }
        '|' in rest && isolatesTitle(rest) &&
            video.seconds != null && video.seconds in TRAILER_SECONDS &&
            TRAILER.containsMatchIn(rest) &&
            (DUBBED.containsMatchIn(rest) || (FRENCH_LABEL.containsMatchIn(rest) && !SUBTITLED.containsMatchIn(rest))) &&
            !NOT_A_TRAILER.containsMatchIn(rest) &&
            otherNumbers.none() &&
            !(series && looksLikeFilm(rest)) &&
            (year == null || years.isEmpty() || years.any { abs(it - year) <= 1 })
    }.sortedWith(
        compareBy<YoutubeVideo> { it.isTeaser }
            .thenByDescending { DUBBED.containsMatchIn(plainWords(it.title)) }
            .thenByDescending { old && YEAR.containsMatchIn(plainWords(it.title).replaceFirst(wanted, "")) },
    )
}

/** Vrai si le nom du film (la barre dans [rest]) n'est entouré que d'habillage, donc n'est pas un bout d'un autre nom. */
private fun isolatesTitle(rest: String): Boolean {
    val (before, after) = rest.split("|", limit = 2).map { it.trim().split(" ").filter(String::isNotEmpty) }
    fun dressing(word: String) = word in DRESSING || YEAR.matches(word)
    // Un article ne dit rien de la suite : « la bande annonce » va, mais « Sous le soleil de Riccione » est un autre titre.
    val next = after.dropWhile { it in ARTICLES }.firstOrNull()
    return before.all(::dressing) && (after.isEmpty() || (next != null && dressing(next)))
}

/** Une vidéo de série annonce une saison ou un épisode ; une année seule, ou le mot film, désigne un film du même nom. */
private fun looksLikeFilm(rest: String): Boolean =
    FILM.containsMatchIn(rest) || (YEAR.containsMatchIn(rest) && !SERIES_LABEL.containsMatchIn(rest))

/** Minuscules, sans accents ni ponctuation, mots séparés par une espace. */
internal fun plainWords(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")
    .lowercase()
    .replace("œ", "oe")
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()

private val DRESSING = setOf(
    "bande", "bandes", "annonce", "annonces", "ba", "trailer", "teaser", "vf", "vff", "vfq", "version", "francaise", "francais",
    "officiel", "officielle", "nouveau", "nouvelle", "premier", "premiere", "derniere", "exclu", "extrait",
    "film", "serie", "saison", "le", "la", "du", "de", "en", "4k", "hd",
    "disney", "pixar", "marvel", "netflix",
)
/** Chaînes qui publient en « HD » de vieilles copies agrandies, avec leur publicité, ou le mauvais film (vérifié à l'œil). */
private val FAKE_HD = setOf("films exclu", "retro movie trailers", "cine concept", "julca edit")
private val ARTICLES = setOf("le", "la", "du", "de", "en")
private val FILM = Regex("\\b(film|cinema)\\b")
private val SERIES_LABEL = Regex("\\b(saison|serie|episodes?|semaine)\\b")
private val TRAILER_SECONDS = 20..300
/** Avant cette année, YouTube n'existait pas : la bande-annonce d'un film y a été mise après coup, par n'importe qui. */
private const val STUDIOS_ON_YOUTUBE = 2005
private val TRAILER = Regex("\\b(bandes? annonces?|trailer|teaser|ba)\\b")
private val TEASER = Regex("\\bteasers?\\b")
private val DUBBED = Regex("\\b(vf[fq]?|version francaise|en francais|trailer francais|doublage francais)\\b")
private val FRENCH_LABEL = Regex("\\bbandes? annonces?\\b")
private val SUBTITLED = Regex("\\b(vost\\w*|vo|v o|stfr|sous titr\\w*|subtitle\\w*)\\b")
private val NOT_A_TRAILER = Regex("\\b(reactions?|review|critique|avis|analyse|explications?|parodie|fan ?made|concept|gameplay|jeu video|making of)\\b")
private val YEAR = Regex("\\b(19|20)\\d{2}\\b")
private val NUMBER = Regex("\\b\\d{1,2}\\b")
/** Numéros qui ne désignent pas une suite : « bande annonce 2 », « saison 3 », « 25 décembre », « 15.07.26 »… */
private val NUMBERED_LABEL = Regex(
    "\\b(annonce|trailer|teaser|vf|saison|season|no|n)( officielle?)? \\d{1,2}\\b|" +
        "\\b\\d{1,2} (janvier|fevrier|mars|avril|mai|juin|juillet|aout|septembre|octobre|novembre|decembre)\\b|" +
        "\\b\\d{1,2} \\d{1,2} (20)?\\d{2}\\b|" +
        "\\b4 ?k\\b",
)
