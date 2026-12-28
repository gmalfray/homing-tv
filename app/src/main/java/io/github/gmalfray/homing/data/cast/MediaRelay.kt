package io.github.gmalfray.homing.data.cast

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Sert la vidéo du serveur Plex à la télé, octet pour octet, sur le réseau local. Le DLNA ne prévoit que des adresses en
 * http simple, avec des en-têtes que Plex ne donne pas : la télé demande au téléphone, qui demande à Plex en https. Le
 * jeton Plex ne quitte donc pas le téléphone. Seule la télé [tv] est servie, à une adresse impossible à deviner.
 */
class MediaRelay(http: OkHttpClient, private val address: InetAddress, private val tv: InetAddress) : Closeable {
    /** [live] : flux préparé par Plex au fil de la lecture, sans taille connue et où l'on n'avance pas. */
    private class Source(val url: String, val mime: String, val live: Boolean, val subtitles: String?, val text: ByteArray? = null)

    private val client = http.newBuilder().cache(null).callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val sources = ConcurrentHashMap<String, Source>()
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val server = ServerSocket(0, 16, address)
    private val workers = Executors.newCachedThreadPool { Thread(it, "homing-relay").apply { isDaemon = true } }

    init {
        workers.execute {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: IOException) { break }
                if (socket.inetAddress != tv) { socket.close(); continue }
                sockets += socket
                workers.execute {
                    // La télé raccroche sans prévenir, à chaque saut : ce n'est pas une panne.
                    try { socket.use(::serve) } catch (_: IOException) { } finally { sockets -= socket }
                }
            }
        }
    }

    /** Adresse à donner à la télé pour [url]. [name] n'aide que les télés qui se fient à l'extension. */
    fun publish(url: String, mime: String, name: String, live: Boolean = false, subtitles: String? = null): String {
        val path = "/${UUID.randomUUID()}/$name"
        sources[path] = Source(url, mime, live, subtitles)
        return "http://${address.hostAddress}:${server.localPort}$path"
    }

    /** Adresse à donner à la télé pour des sous-titres SRT. */
    fun publishText(srt: String): String {
        val path = "/${UUID.randomUUID()}/sous-titres.srt"
        sources[path] = Source("", "application/x-subrip; charset=utf-8", live = false, subtitles = null, text = srt.toByteArray())
        return "http://${address.hostAddress}:${server.localPort}$path"
    }

    /** Oublie les vidéos précédentes et coupe leurs envois. */
    fun clear() {
        sources.clear()
        sockets.forEach { runCatching { it.close() } }
    }

    override fun close() {
        runCatching { server.close() }
        clear()
        workers.shutdown()
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 15_000
        val input = BufferedInputStream(socket.getInputStream())
        val request = input.line().split(' ')
        val headers = generateSequence { input.line().ifEmpty { null } }.take(MAX_HEADERS)
            .mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let { line.take(it).trim().lowercase() to line.drop(it + 1).trim() } }.toMap()
        val output = socket.getOutputStream()
        val source = request.getOrNull(1)?.let(sources::get)
        val head = request.firstOrNull() == "HEAD"
        if (!head && request.firstOrNull() != "GET") return output.head("405 Method Not Allowed", listOf("Content-Length" to "0"))
        if (source == null) return output.head("404 Not Found", listOf("Content-Length" to "0"))
        source.text?.let { text ->
            output.head("200 OK", listOf("Content-Type" to source.mime, "Content-Length" to text.size.toString()))
            if (!head) output.write(text)
            return
        }
        val about = buildList {
            add("Content-Type" to source.mime)
            add("transferMode.dlna.org" to (headers["transfermode.dlna.org"] ?: "Streaming"))
            add("contentFeatures.dlna.org" to dlnaFeatures(!source.live))
            add("Accept-Ranges" to if (source.live) "none" else "bytes")
            source.subtitles?.let { add("CaptionInfo.sec" to it) }
        }
        // Demander un flux à Plex le lance : une simple question sur la vidéo ne doit pas le faire.
        if (source.live && head) return output.head("200 OK", about)
        val ask = Request.Builder().url(source.url).header("Accept-Encoding", "identity")
        if (!source.live) headers["range"]?.let { ask.header("Range", it) }
        val call = client.newCall(ask.build())
        val response = try {
            call.execute()
        } catch (e: IOException) {
            output.head("502 Bad Gateway", listOf("Content-Length" to "0"))
            return
        }
        response.use {
            val size = listOfNotNull(
                response.header("Content-Length")?.let { "Content-Length" to it },
                response.header("Content-Range")?.let { "Content-Range" to it },
            )
            if (!response.isSuccessful) return output.head("${response.code} Error", size.filter { it.first == "Content-Range" } + ("Content-Length" to "0"))
            output.head(if (response.code == 206) "206 Partial Content" else "200 OK", about + if (source.live) emptyList() else size)
            if (!head) response.body?.byteStream()?.copyTo(output, BUFFER)
            // Refermée sans lire la suite, la réponse ferait sinon attendre la fin de la vidéo.
            call.cancel()
        }
    }

    private fun OutputStream.head(status: String, headers: List<Pair<String, String>>) {
        write(buildString {
            append("HTTP/1.1 $status\r\n")
            headers.forEach { (name, value) -> append("$name: ${value.filter { it >= ' ' }}\r\n") }
            append("Connection: close\r\n\r\n")
        }.toByteArray())
        flush()
    }

    private fun InputStream.line(): String {
        val line = StringBuilder()
        while (true) {
            val c = read()
            if (c < 0 || c == '\n'.code) return line.toString().trimEnd('\r')
            if (line.length >= MAX_LINE) throw IOException("Ligne trop longue")
            line.append(c.toChar())
        }
    }

    private companion object {
        const val BUFFER = 128 * 1024
        const val MAX_LINE = 8192
        const val MAX_HEADERS = 64
    }
}
