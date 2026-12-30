package io.github.gmalfray.homing.data.remote

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Télé qui a répondu, et ce qu'elle joue. */
data class RemoteTv(val link: RemoteLink, val status: RemoteStatus)

/**
 * Côté téléphone : interroge les télés reliées et leur envoie les ordres. [open] rend un port posé sur le Wi-Fi de la
 * maison ; [hosts] donne les adresses à essayer quand celle d'une télé n'est pas encore connue.
 */
class PhoneRemote(
    private val tvPort: Int = REMOTE_PORT,
    private val hosts: () -> List<InetAddress>,
    private val open: () -> DatagramSocket,
    now: Long = System.currentTimeMillis(),
) {
    // Part de l'heure : après un redémarrage de l'app, les numéros continuent de monter.
    private var seq = now
    private val addresses = ConcurrentHashMap<String, InetAddress>()
    private val lock = Mutex()

    /** Télé qui joue parmi [links], ou null si aucune ne répond. */
    suspend fun look(links: List<RemoteLink>): RemoteTv? = lock.withLock {
        withContext(Dispatchers.IO) {
            socket { socket ->
                val asked = ++seq
                val found = mutableMapOf<String, RemoteTv>()
                links.forEach { socket.ask(it, RemoteAsk(asked)) }
                socket.receive(LOOK_MS) { packet, from ->
                    val tv = links.read(packet, asked, from)
                    if (tv != null) found[tv.link.id] = tv
                    // Toutes ont répondu, ou l'une joue déjà : inutile d'attendre les autres.
                    found.size == links.size || tv?.status?.playing == true
                }
                found.values.firstOrNull { it.status.playing } ?: found.values.firstOrNull()
            }
        }
    }

    /** Envoie un ordre à la lecture [tv] et rend son nouvel état, ou null si elle ne répond plus. */
    suspend fun send(tv: RemoteTv, command: RemoteCommand, value: Long = 0): RemoteTv? = lock.withLock {
        withContext(Dispatchers.IO) {
            socket { socket ->
                val ask = RemoteAsk(++seq, tv.status.epoch, command, value)
                var answer: RemoteTv? = null
                for (attempt in 0 until SEND_TRIES) {
                    socket.ask(tv.link, ask)
                    socket.receive(SEND_MS) { packet, from ->
                        answer = listOf(tv.link).read(packet, ask.seq, from)
                        answer != null
                    }
                    if (answer != null) break
                }
                answer
            }
        }
    }

    /** Relie ce téléphone à la télé qui affiche [code]. Null si aucune ne le reconnaît. */
    suspend fun pair(code: String, phoneName: String): RemoteLink? = lock.withLock {
        withContext(Dispatchers.IO) {
            val salt = newSalt()
            val key = pairingKey(code, salt)
            val link = newLink("")
            val ask = sealPacket(RemoteKind.PAIR_ASK, salt, key, PairAsk(link.id, link.key, phoneName))
            socket { socket ->
                var name: String? = null
                for (attempt in 0 until PAIR_TRIES) {
                    hosts().forEach { socket.sendTo(ask, it) }
                    socket.receive(PAIR_MS) { packet, from ->
                        name = packet.takeIf { it.kind == RemoteKind.PAIR_ANSWER && it.id == salt }?.read<PairAnswer>(key)?.tv
                        if (name != null) addresses[link.id] = from
                        name != null
                    }
                    if (name != null) break
                }
                name?.let { link.copy(name = it) }
            }
        }
    }

    private fun List<RemoteLink>.read(packet: RemotePacket, asked: Long, from: InetAddress): RemoteTv? {
        val link = firstOrNull { it.id == packet.id && packet.kind == RemoteKind.STATUS } ?: return null
        val status = packet.read<RemoteStatus>(link.key.fromHex())?.takeIf { it.seq == asked } ?: return null
        addresses[link.id] = from
        return RemoteTv(link, status)
    }

    private fun DatagramSocket.ask(link: RemoteLink, ask: RemoteAsk) {
        val bytes = sealPacket(RemoteKind.ASK, link.id, link.key.fromHex(), ask)
        val known = addresses[link.id]
        if (known != null) sendTo(bytes, known)
        // Une télé peut changer d'adresse : la recherche continue tant que rien n'est commandé.
        if (known == null || ask.command == null) hosts().forEach { if (it != known) sendTo(bytes, it) }
    }

    private fun DatagramSocket.sendTo(bytes: ByteArray, host: InetAddress) {
        try {
            send(DatagramPacket(bytes, bytes.size, host, tvPort))
        } catch (_: IOException) {
            // Une adresse injoignable n'empêche pas d'essayer les autres.
        }
    }

    /** Lit les messages pendant [ms] au plus, ou jusqu'à ce que [onPacket] rende vrai. */
    private inline fun DatagramSocket.receive(ms: Long, onPacket: (RemotePacket, InetAddress) -> Boolean) {
        val until = System.nanoTime() + ms * 1_000_000
        val buffer = ByteArray(PACKET_MAX)
        while (true) {
            val left = (until - System.nanoTime()) / 1_000_000
            if (left <= 0) return
            soTimeout = left.toInt()
            val received = DatagramPacket(buffer, buffer.size)
            try {
                receive(received)
            } catch (_: SocketTimeoutException) {
                return
            }
            val packet = RemotePacket.parse(buffer, received.length) ?: continue
            if (onPacket(packet, received.address)) return
        }
    }

    /** Wi-Fi perdu en route : comme si aucune télé ne répondait. */
    private inline fun <T : Any> socket(block: (DatagramSocket) -> T?): T? = try {
        open().use { block(it) }
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val LOOK_MS = 700L
        const val SEND_MS = 500L
        const val SEND_TRIES = 3
        const val PAIR_MS = 1_500L
        const val PAIR_TRIES = 4
    }
}
