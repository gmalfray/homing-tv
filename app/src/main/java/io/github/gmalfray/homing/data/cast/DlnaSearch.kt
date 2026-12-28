package io.github.gmalfray.homing.data.cast

import io.github.gmalfray.homing.data.text
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * Une télé qui lit des vidéos par DLNA, le standard commun à Samsung, LG, Sony et d'autres. [transport] est l'adresse où
 * lui envoyer les commandes de lecture. [formats] : types de fichiers qu'elle dit lire, vide si elle n'en dit rien.
 */
data class DlnaTv(
    val id: String,
    val name: String,
    val model: String?,
    val host: String,
    val transport: HttpUrl,
    val connections: HttpUrl?,
    val formats: Set<String> = emptySet(),
) {
    /** Une enceinte se présente comme une télé, mais ne lit que du son. */
    val hasScreen get() = formats.isEmpty() || formats.any { it.startsWith("video/") }
}

/** Cherche les télés DLNA du réseau. Une télé déjà décrite n'est pas interrogée à nouveau. */
class DlnaSearch(private val http: OkHttpClient) {
    private val known = ConcurrentHashMap<HttpUrl, DlnaTv>()

    /** Adresse de la description de [tv], à garder pour la retrouver sans recherche. */
    fun locationOf(tv: DlnaTv): HttpUrl? = known.entries.firstOrNull { it.value.id == tv.id }?.key

    /** Télés déjà vues un autre jour, à [locations] : celles qui répondent encore sont annoncées à [onFound]. */
    suspend fun revisit(locations: Collection<HttpUrl>, onFound: (DlnaTv) -> Unit) = coroutineScope {
        locations.forEach { launch { meet(it.host, it, onFound) } }
    }

    /**
     * Une question posée à tout le réseau. Chaque télé est annoncée à [onFound] dès qu'elle répond, sans attendre les
     * autres. [bind] attache la question au Wi-Fi.
     */
    suspend fun look(bind: (DatagramSocket) -> Unit, onFound: (DlnaTv) -> Unit) = coroutineScope {
        val met = mutableSetOf<HttpUrl>()
        ask(bind).collect { (host, location) -> if (met.add(location)) launch { meet(host, location, onFound) } }
    }

    private suspend fun meet(host: String, location: HttpUrl, onFound: (DlnaTv) -> Unit) {
        val tv = known[location] ?: try {
            describe(host, location)?.also { known[location] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Un appareil du réseau qui se décrit mal, ou éteint depuis, n'est pas une panne de Homing.
            null
        }
        if (tv?.hasScreen == true) onFound(tv)
    }

    private fun ask(bind: (DatagramSocket) -> Unit): Flow<Pair<String, HttpUrl>> = flow {
        DatagramSocket().use { socket ->
            bind(socket)
            val group = InetAddress.getByName(SSDP_HOST)
            val question = searchMessage().toByteArray()
            val buffer = ByteArray(8192)
            val start = System.nanoTime()
            var sent = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val elapsed = (System.nanoTime() - start) / 1_000_000
                if (elapsed >= LISTEN_MS) break
                // Répétée : le Wi-Fi perd volontiers ces messages.
                if (sent < ASKS && elapsed >= sent * ASK_EVERY_MS) {
                    socket.send(DatagramPacket(question, question.size, group, SSDP_PORT))
                    sent++
                }
                // Court, pour rendre la main quand la liste se ferme.
                socket.soTimeout = 200
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val host = packet.address.hostAddress ?: continue
                rendererLocation(String(packet.data, 0, packet.length), host)?.let { emit(host to it) }
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun describe(host: String, location: HttpUrl): DlnaTv? {
        val tv = parseTv(http.text(Request.Builder().url(location).build()), location, host) ?: return null
        val formats = tv.connections?.let { url ->
            runCatching { parseFormats(http.soap(url, CONNECTIONS, "GetProtocolInfo")["Sink"].orEmpty()) }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        return tv.copy(formats = formats.orEmpty())
    }

    private companion object {
        const val LISTEN_MS = 3_000L
        const val ASKS = 3
        const val ASK_EVERY_MS = 500L
    }
}

private const val SSDP_HOST = "239.255.255.250"
private const val SSDP_PORT = 1900
private const val RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:"
internal const val TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
internal const val CONNECTIONS = "urn:schemas-upnp-org:service:ConnectionManager:1"

internal fun searchMessage() =
    "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_HOST:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: ${RENDERER}1\r\n\r\n"

/**
 * Adresse de la description d'une télé, lue dans sa réponse. Null pour un autre genre d'appareil, ou une adresse qui
 * n'est pas la sienne : un appareil du réseau ne doit pas nous envoyer ailleurs.
 */
internal fun rendererLocation(answer: String, from: String): HttpUrl? {
    val headers = answer.lineSequence().drop(1).mapNotNull { line ->
        line.indexOf(':').takeIf { it > 0 }?.let { line.take(it).trim().lowercase() to line.drop(it + 1).trim() }
    }.toMap()
    if (headers["st"]?.startsWith(RENDERER) != true) return null
    return headers["location"]?.toHttpUrlOrNull()?.takeIf { it.host == from }
}

internal fun parseTv(xml: String, location: HttpUrl, host: String): DlnaTv? {
    val root = xmlRoot(xml)
    val base = root.child("URLBase")?.toHttpUrlOrNull() ?: location
    // Une télé peut ranger son lecteur dans un appareil plus large.
    val device = root.all("device").firstOrNull { it.child("deviceType")?.startsWith(RENDERER) == true } ?: return null
    val services = device.all("service")
    fun control(type: String) = services.firstOrNull { it.child("serviceType")?.startsWith(type.dropLast(1)) == true }
        ?.child("controlURL")?.let(base::resolve)?.takeIf { it.host == host }
    val transport = control(TRANSPORT) ?: return null
    val name = device.child("friendlyName")?.ifBlank { null } ?: device.child("modelName")?.ifBlank { null } ?: "Télé"
    return DlnaTv(
        id = "dlna:" + (device.child("UDN")?.ifBlank { null } ?: location.toString()),
        // Samsung écrit « [TV] » devant le nom : la liste ne montre déjà que des télés.
        name = name.removePrefix("[TV]").trim().ifBlank { name },
        model = device.child("modelName")?.ifBlank { null },
        host = host, transport = transport, connections = control(CONNECTIONS),
    )
}

/** Types de fichiers d'une liste DLNA : « http-get:*:video/mp4:DLNA.ORG_PN=... » donne « video/mp4 ». */
internal fun parseFormats(sink: String): Set<String> =
    sink.split(',').mapNotNull { entry -> entry.trim().split(':').takeIf { it.size >= 3 }?.get(2)?.substringBefore(';')?.trim()?.lowercase()?.ifBlank { null } }.toSet()

internal fun xmlRoot(xml: String): Element {
    // Aucun message DLNA n'en a besoin, et une entité externe ferait lire autre chose que la réponse.
    require(!xml.contains("<!DOCTYPE", ignoreCase = true)) { "Réponse DLNA inattendue" }
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    return factory.newDocumentBuilder().parse(InputSource(StringReader(xml.trim().trimStart('\uFEFF')))).documentElement
}

internal fun Element.all(name: String): List<Element> =
    getElementsByTagNameNS("*", name).let { list -> (0 until list.length).map { list.item(it) as Element } }

/** Texte de l'enfant direct [name]. */
internal fun Element.child(name: String): String? =
    childNodes.let { list -> (0 until list.length).map { list.item(it) } }.filterIsInstance<Element>().firstOrNull { it.localName == name }?.textContent?.trim()
