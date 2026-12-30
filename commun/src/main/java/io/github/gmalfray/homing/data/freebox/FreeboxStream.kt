package io.github.gmalfray.homing.data.freebox

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Une chaîne du service Multiposte de Free, lue sur le réseau local : commande en RTSP, puis MPEG-TS dans du RTP sur
 * UDP. La Freebox refuse le transport par TCP, et le module RTSP de Media3 ne connaît pas le MPEG-TS : d'où ce client
 * réduit au nécessaire. Appels bloquants, à faire d'un seul thread ; l'interrompre arrête la lecture. La réception a le
 * sien, prioritaire : le système ne garde qu'une fraction de seconde de vidéo, et la jette si personne ne la lit.
 */
class FreeboxStream(private val url: String) : Closeable {
    private val uri = URI(url)
    private var control: Socket? = null
    private var input: InputStream? = null
    private var media: DatagramSocket? = null
    /** Port voisin, que RTP réserve à ses rapports : rien n'y est lu. */
    private var reports: DatagramSocket? = null
    private var session: String? = null
    private var cseq = 0
    private var lastCommandAt = 0L

    private val free = ArrayBlockingQueue<DatagramPacket>(QUEUE_PACKETS)
    private val arrived = ArrayBlockingQueue<DatagramPacket>(QUEUE_PACKETS)
    private var packet: DatagramPacket? = null
    private var position = 0
    private var limit = 0
    private var lastSequence = -1

    /** Paquets lus, et paquets manquants d'après leurs numéros. */
    var received = 0L
        private set
    var lost = 0L
        private set

    fun open() {
        val socket = Socket().also { control = it }
        socket.connect(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else RTSP_PORT), COMMAND_TIMEOUT_MS)
        socket.soTimeout = COMMAND_TIMEOUT_MS
        input = BufferedInputStream(socket.getInputStream())
        val port = bindMedia()
        command("DESCRIBE", "Accept: application/sdp")
        val setup = command("SETUP", "Transport: RTP/AVP;unicast;client_port=$port-${port + 1}")
        session = setup["session"]?.substringBefore(';')?.trim() ?: throw IOException("Réponse sans session")
        startReceiving()
        command("PLAY", "Range: npt=0.000-")
    }

    /** Lit au moins un octet de MPEG-TS dans [target]. */
    fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (position >= limit) receive()
        val data = packet?.data ?: throw IOException("Flux fermé")
        val count = minOf(length, limit - position)
        System.arraycopy(data, position, target, offset, count)
        position += count
        return count
    }

    override fun close() {
        if (session != null) runCatching { send("TEARDOWN") }
        session = null
        runCatching { control?.close() }
        media?.close()
        reports?.close()
        control = null
        media = null
        reports = null
    }

    /** RTP veut un port pair, et le suivant pour ses rapports. */
    private fun bindMedia(): Int {
        repeat(PORT_ATTEMPTS) {
            val first = DatagramSocket()
            val next = if (first.localPort % 2 == 0) runCatching { DatagramSocket(first.localPort + 1) }.getOrNull() else null
            if (next != null) {
                first.receiveBufferSize = RECEIVE_BUFFER
                first.soTimeout = POLL_MS
                media = first
                reports = next
                return first.localPort
            }
            first.close()
        }
        throw IOException("Aucun port libre")
    }

    private fun startReceiving() {
        val socket = media ?: throw IOException("Flux fermé")
        repeat(QUEUE_PACKETS) { free.add(DatagramPacket(ByteArray(MAX_PACKET), MAX_PACKET)) }
        thread(isDaemon = true, name = "FreeboxStream", priority = Thread.MAX_PRIORITY) {
            // Lecture en retard de toute la file : les paquets passent dans celui-ci, perdus.
            val spare = DatagramPacket(ByteArray(MAX_PACKET), MAX_PACKET)
            while (!socket.isClosed) {
                val next = free.poll() ?: spare
                next.length = MAX_PACKET
                val filled = try {
                    socket.receive(next)
                    true
                } catch (_: IOException) {
                    false
                }
                if (next !== spare) (if (filled) arrived else free).add(next)
            }
        }
    }

    private fun receive() {
        packet?.let { free.add(it) }
        packet = null
        val giveUpAt = System.nanoTime() + SILENCE_MS * 1_000_000
        while (true) {
            keepAlive()
            val next = try {
                arrived.poll(POLL_MS.toLong(), TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                throw InterruptedIOException()
            }
            if (next == null) {
                if (System.nanoTime() > giveUpAt) throw SocketTimeoutException("Plus rien ne vient de la Freebox")
                continue
            }
            // L'expéditeur n'est pas vérifié : la Freebox peut envoyer depuis une autre adresse que celle des commandes.
            if (readHeader(next)) {
                packet = next
                return
            }
            free.add(next)
        }
    }

    /** Délimite le MPEG-TS du paquet reçu ; faux s'il est illisible, vide ou arrivé après son suivant. */
    private fun readHeader(packet: DatagramPacket): Boolean {
        val data = packet.data
        fun byte(at: Int) = data[at].toInt() and 0xFF
        fun short(at: Int) = (byte(at) shl 8) or byte(at + 1)
        var end = packet.length
        if (end < RTP_HEADER || byte(0) shr 6 != 2 || byte(1) and 0x7F != MPEG_TS) return false
        val sequence = short(2)
        if (lastSequence >= 0 && (sequence - lastSequence) and 0xFFFF !in 1..0x7FFF) return false
        var start = RTP_HEADER + 4 * (byte(0) and 0x0F)
        if (byte(0) and 0x10 != 0) {
            if (start + 4 > end) return false
            start += 4 + 4 * short(start + 2)
        }
        if (byte(0) and 0x20 != 0) end -= byte(end - 1)
        if (start >= end) return false
        if (lastSequence >= 0) lost += ((sequence - lastSequence) and 0xFFFF) - 1
        received++
        lastSequence = sequence
        position = start
        limit = end
        return true
    }

    /** Sans nouvelles, la Freebox arrête l'envoi au bout de 30 s. */
    private fun keepAlive() {
        if (System.nanoTime() - lastCommandAt > KEEP_ALIVE_MS * 1_000_000) command("OPTIONS")
    }

    private fun command(method: String, vararg headers: String): Map<String, String> {
        send(method, *headers)
        val status = readLine()
        val answer = buildMap {
            while (true) {
                val line = readLine().ifEmpty { break }
                put(line.substringBefore(':').trim().lowercase(), line.substringAfter(':').trim())
            }
        }
        repeat(answer["content-length"]?.toIntOrNull() ?: 0) { readByte() }
        if (status.split(' ').getOrNull(1) != "200") throw IOException("$method refusé : $status")
        return answer
    }

    private fun send(method: String, vararg headers: String) {
        val request = buildString {
            append("$method $url RTSP/1.0\r\nCSeq: ${++cseq}\r\n")
            session?.let { append("Session: $it\r\n") }
            headers.forEach { append("$it\r\n") }
            append("\r\n")
        }
        val output = control?.getOutputStream() ?: throw IOException("Flux fermé")
        output.write(request.toByteArray())
        output.flush()
        lastCommandAt = System.nanoTime()
    }

    private fun readLine(): String = buildString {
        while (true) {
            val c = readByte().toChar()
            if (c == '\n') break
            if (c != '\r') append(c)
            if (length > MAX_LINE) throw IOException("Réponse illisible")
        }
    }

    private fun readByte(): Int {
        val value = input?.read() ?: -1
        if (value < 0) throw IOException("Connexion fermée par la Freebox")
        return value
    }

    private companion object {
        const val RTSP_PORT = 554
        const val COMMAND_TIMEOUT_MS = 3_000
        const val SILENCE_MS = 4_000L
        const val KEEP_ALIVE_MS = 12_000L
        /** Environ deux secondes de HD. */
        const val QUEUE_PACKETS = 1_024
        /** Attente maximale d'un paquet avant de regarder si la lecture a été arrêtée. */
        const val POLL_MS = 200
        const val PORT_ATTEMPTS = 20
        const val RECEIVE_BUFFER = 1024 * 1024
        const val MAX_PACKET = 2_048
        const val MAX_LINE = 4_096
        const val RTP_HEADER = 12
        const val MPEG_TS = 33
    }
}
