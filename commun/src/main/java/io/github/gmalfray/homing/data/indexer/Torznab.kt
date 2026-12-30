package io.github.gmalfray.homing.data.indexer

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.CleartextRefusedException
import io.github.gmalfray.homing.data.ErrorReport
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.call
import io.github.gmalfray.homing.data.text
import java.io.IOException
import java.net.UnknownHostException
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException

@kotlinx.serialization.Serializable
data class Release(
    val title: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val seeders: Int,
    val leechers: Int,
    val category: Int?,
    val pubDate: String?,
    val freeleech: Boolean,
    val imdbId: String? = null,
    val tmdbId: String? = null,
) {
    /** Les catégories Torznab 5000 à 5999 désignent les séries. */
    val isShow get() = category != null && category in 5000..5999

    /** Date d'upload en millisecondes epoch (pour trier/filtrer today vs 7 jours), null si illisible. */
    val pubEpochMs: Long? get() = parsePubDate(pubDate)
}

/** Parse une date RFC 822 de flux Torznab (« Mon, 15 Dec 2026 14:30:00 +0000 ») en epoch ms. */
private fun parsePubDate(raw: String?): Long? {
    val value = raw?.trim().orEmpty().ifEmpty { return null }
    val patterns = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "dd MMM yyyy HH:mm:ss Z")
    for (p in patterns) {
        val ms = runCatching {
            java.text.SimpleDateFormat(p, java.util.Locale.ENGLISH).parse(value)?.time
        }.getOrNull()
        if (ms != null) return ms
    }
    return null
}

/** Échec de l'indexeur, dit en clair : le message s'affiche tel quel. La [cause] technique ne va que dans le journal d'erreurs. */
class IndexerException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    override fun toString() = super.toString() + (cause?.let { " ($it)" } ?: "")
}

private const val CHECK_ADDRESS = "vérifie son adresse dans Réglages > Comptes et services"

/** Nom court d'un site d'après son adresse (« c411.org » donne « C411 »), vide pour une adresse IP. */
internal fun siteName(host: String): String =
    if (host.all { it.isDigit() || it == '.' } || ':' in host) "" else host.removePrefix("www.").substringBefore('.').uppercase()

/** Ce que dit l'app quand le site [host] ne donne pas ce qu'on lui demande : qui est en panne, et quoi faire. */
internal fun indexerFailure(host: String, error: Exception): IOException {
    val site = siteName(host).ifEmpty { "L'indexeur" }
    val text = when (error) {
        is IndexerException, is CleartextRefusedException -> return error as IOException
        is UnknownHostException -> "$site est introuvable. Vérifie ta connexion ; si le site a déménagé, $CHECK_ADDRESS."
        is HttpException -> when (error.code) {
            401, 403 -> "$site refuse l'accès : vérifie la clé API dans Réglages > Comptes et services."
            429 -> "Trop de recherches d'affilée sur $site : réessaie dans une minute."
            in 500..599 -> "$site est en panne pour le moment : réessaie un peu plus tard."
            else -> "$site n'a pas répondu comme prévu. Si ça dure, $CHECK_ADDRESS."
        }
        is IOException -> "$site ne répond pas pour le moment. Si ça dure, $CHECK_ADDRESS."
        // Une page web à la place des résultats : maintenance, blocage ou site parti ailleurs.
        else -> "$site n'a pas répondu comme prévu. Si ça dure, $CHECK_ADDRESS."
    }
    return IndexerException(text, error)
}

object TorznabParser {
    fun parse(xml: String): List<Release> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val root = factory.newDocumentBuilder().parse(InputSource(xml.reader())).documentElement
        if (root.tagName == "error") {
            throw IndexerException(root.getAttribute("description").ifBlank { "Erreur de l'indexeur" })
        }
        // Une page web bien formée se lirait comme une recherche sans résultat.
        if (root.tagName != "rss") throw SAXException("Réponse inattendue : <${root.tagName}>")
        val items = root.getElementsByTagName("item")
        return (0 until items.length).mapNotNull { parseItem(items.item(it) as Element) }
    }

    private fun parseItem(item: Element): Release? {
        val attrs = mutableMapOf<String, String>()
        val attrNodes = item.getElementsByTagName("torznab:attr")
        for (i in 0 until attrNodes.length) {
            val attr = attrNodes.item(i) as Element
            // La catégorie est répétée (parent puis enfant) : on garde la première, la plus générale.
            attrs.putIfAbsent(attr.getAttribute("name"), attr.getAttribute("value"))
        }
        val enclosure = item.getElementsByTagName("enclosure").item(0) as? Element
        val downloadUrl = enclosure?.getAttribute("url")?.takeIf { it.isNotBlank() }
            ?: item.childText("link")
            ?: return null
        val title = item.childText("title") ?: return null
        return Release(
            title = title,
            downloadUrl = downloadUrl,
            sizeBytes = item.childText("size")?.toLongOrNull()
                ?: attrs["size"]?.toLongOrNull()
                ?: enclosure?.getAttribute("length")?.toLongOrNull()
                ?: 0L,
            seeders = attrs["seeders"]?.toIntOrNull() ?: 0,
            leechers = attrs["peers"]?.toIntOrNull() ?: 0,
            category = attrs["category"]?.toIntOrNull(),
            pubDate = item.childText("pubDate"),
            freeleech = attrs["downloadvolumefactor"]?.toDoubleOrNull() == 0.0,
            imdbId = (attrs["imdbid"] ?: attrs["imdb"])?.takeIf { it.isNotBlank() },
            tmdbId = (attrs["tmdbid"] ?: attrs["tmdb"] ?: attrs["themoviedbid"])?.takeIf { it.isNotBlank() },
        )
    }

    private fun Element.childText(name: String): String? {
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName == name) return node.textContent?.trim()?.takeIf { it.isNotEmpty() }
        }
        return null
    }
}

/** Client Torznab. C411 expose cette API sur /api/torznab avec une clé générée dans le profil. */
class TorznabClient(private val http: OkHttpClient) {

    suspend fun search(settings: AppSettings, query: String): List<Release> =
        searchPage(settings, query, 0).sortedByDescending { it.seeders }

    /**
     * Comme [search], en lisant la suite quand la première page est pleine : les épisodes d'une longue série la
     * remplissent à eux seuls et cachaient ses saisons entières. Au plus [SHOW_PAGES] pages, l'indexeur refusant
     * les recherches trop rapprochées. Si une page suivante échoue, on garde ce qui est déjà lu.
     */
    suspend fun searchShow(settings: AppSettings, query: String): List<Release> {
        val found = LinkedHashMap<String, Release>()
        for (page in 0 until SHOW_PAGES) {
            val batch = try {
                searchPage(settings, query, page * PAGE_SIZE)
            } catch (e: IOException) {
                if (page == 0) throw e
                ErrorReport.note("Indexeur · page ${page + 1} d'une série", e)
                break
            }
            val before = found.size
            batch.forEach { found.putIfAbsent(it.downloadUrl, it) }
            if (batch.size < PAGE_SIZE || found.size == before) break
        }
        return found.values.sortedByDescending { it.seeders }
    }

    private suspend fun searchPage(settings: AppSettings, query: String, offset: Int): List<Release> {
        val url = baseUrl(settings)
            .addQueryParameter("t", "search")
            .addQueryParameter("q", query)
            .addQueryParameter("cat", "2000,5000")
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .also { if (offset > 0) it.addQueryParameter("offset", offset.toString()) }
            .build()
        return fetch(url)
    }

    /**
     * Derniers torrents publiés (films + séries), triés du plus récent au plus ancien. On interroge le
     * Torznab SANS mot-clé : par convention il renvoie alors le flux récent, comme le « today » du site.
     * Le filtre today / 7 jours se fait ensuite sur [Release.pubDate].
     */
    suspend fun recent(settings: AppSettings): List<Release> {
        val url = baseUrl(settings)
            .addQueryParameter("t", "search")
            .addQueryParameter("cat", "2000,5000")
            .addQueryParameter("limit", "100")
            .build()
        return fetch(url).sortedByDescending { it.pubEpochMs ?: 0L }
    }

    /**
     * Flux récent PAGINÉ : on remonte page par page (paramètre `offset`) jusqu'à dépasser [sinceMs]
     * (date la plus ancienne voulue) OU à atteindre [maxItems] torrents, selon ce qui vient en premier.
     * Nécessaire pour la fenêtre « 7 jours » : les 100 derniers torrents ne couvrent que quelques heures.
     * S'arrête aussi si l'indexeur ne pagine pas (une page n'ajoute plus rien de neuf).
     */
    suspend fun recentUntil(settings: AppSettings, sinceMs: Long, maxItems: Int): List<Release> {
        val page = 100
        val out = ArrayList<Release>()
        val seen = HashSet<String>()
        var offset = 0
        while (out.size < maxItems) {
            val url = baseUrl(settings)
                .addQueryParameter("t", "search")
                .addQueryParameter("cat", "2000,5000")
                .addQueryParameter("limit", page.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val batch = fetch(url)
            if (batch.isEmpty()) break
            var added = 0
            for (r in batch) if (seen.add(r.downloadUrl)) { out += r; added++ }
            if (added == 0) break // l'indexeur ne pagine pas (ou plus rien de neuf)
            // On s'arrête quand une page n'apporte PLUS AUCUNE sortie dans la fenêtre (on a dépassé la
            // période). On ne se fie pas au plus ancien de la page : un vieux ré-upload isolé parmi des
            // sorties récentes ne doit pas interrompre la pagination prématurément.
            val freshInWindow = batch.count { (it.pubEpochMs ?: 0L) >= sinceMs }
            if (freshInWindow == 0) break
            if (batch.size < page) break
            offset += page
        }
        return out.sortedByDescending { it.pubEpochMs ?: 0L }
    }

    private fun baseUrl(settings: AppSettings): HttpUrl.Builder {
        if (!settings.indexerReady) throw IndexerException("Clé API de l'indexeur manquante")
        val url = (settings.indexerUrl + "/api/torznab").toHttpUrlOrNull()
            ?: throw IndexerException("L'adresse de l'indexeur n'est pas valide : corrige-la dans Réglages > Comptes et services.")
        return url.newBuilder().addQueryParameter("apikey", settings.indexerApiKey)
    }

    /** Exécute [block] ; un échec du site [host] devient un message clair à son nom. */
    private inline fun <T> naming(host: String, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw indexerFailure(host, e)
    } catch (e: SAXException) {
        throw indexerFailure(host, e)
    }

    private suspend fun fetch(url: HttpUrl): List<Release> = naming(url.host) {
        val body = http.text(Request.Builder().url(url).build())
        withContext(Dispatchers.Default) { TorznabParser.parse(body) }
    }

    /** Télécharge le fichier .torrent ; c'est lui qui est transmis à Deluge, pas le lien. */
    suspend fun downloadTorrent(release: Release): ByteArray {
        val request = Request.Builder().url(release.downloadUrl).build()
        val bytes = naming(request.url.host) {
            http.call(request) { response ->
                if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code}")
                response.body?.bytes() ?: ByteArray(0)
            }
        }
        // Un fichier torrent est un dictionnaire bencodé : il commence toujours par « d ».
        if (bytes.isEmpty() || bytes[0] != 'd'.code.toByte()) {
            throw IndexerException("L'indexeur n'a pas renvoyé un fichier torrent valide")
        }
        return bytes
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val SHOW_PAGES = 3
    }
}
