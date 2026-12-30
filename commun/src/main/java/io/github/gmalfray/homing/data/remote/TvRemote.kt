package io.github.gmalfray.homing.data.remote

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketAddress
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** La lecture en cours sur la télé, vue des téléphones. Appelée sur le fil principal. */
interface RemoteTarget {
    fun status(): RemoteStatus
    fun run(command: RemoteCommand, value: Long)
}

/**
 * Côté télé : répond aux téléphones reliés pendant une lecture. Un seul port UDP, aucun service permanent et rien à
 * garder en mémoire : la télé ne parle que si on l'interroge, et se tait devant un inconnu.
 */
class TvRemote(private val port: Int = REMOTE_PORT, private val main: CoroutineDispatcher = Dispatchers.Main) {

    /** Répond jusqu'à l'annulation. */
    suspend fun serve(links: List<RemoteLink>, target: RemoteTarget) {
        if (links.isEmpty()) return
        val epoch = Random.nextLong(1, Long.MAX_VALUE)
        val lastSeq = mutableMapOf<String, Long>()
        listen { socket, packet, from ->
            val link = links.firstOrNull { it.id == packet.id && packet.kind == RemoteKind.ASK } ?: return@listen false
            val key = link.key.fromHex()
            val ask = packet.read<RemoteAsk>(key) ?: return@listen false
            // Le même ordre répété parce que la réponse s'est perdue ne s'exécute qu'une fois.
            val fresh = ask.seq > (lastSeq[link.id] ?: 0)
            if (fresh) lastSeq[link.id] = ask.seq
            val command = ask.command.takeIf { fresh && ask.epoch == epoch }
            val status = withContext(main) {
                if (command != null && command != RemoteCommand.STOP) target.run(command, ask.value)
                target.status()
            }
            socket.reply(sealPacket(RemoteKind.STATUS, link.id, key, status.copy(seq = ask.seq, epoch = epoch)), from)
            // Après la réponse : la vidéo fermée, plus personne ne pourrait la donner.
            if (command == RemoteCommand.STOP) withContext(main) { target.run(command, ask.value) }
            false
        }
    }

    /** Attend qu'un téléphone envoie le [code] affiché, et rend sa liaison. Null après trop de codes faux. */
    suspend fun pair(code: String, tvName: String): RemoteLink? {
        var paired: RemoteLink? = null
        // Un téléphone répète sa demande avec le même sel : ce n'est pas un nouvel essai.
        val refused = mutableSetOf<String>()
        listen { socket, packet, from ->
            if (packet.kind != RemoteKind.PAIR_ASK || packet.id in refused) return@listen false
            val key = pairingKey(code, packet.id)
            val ask = packet.read<PairAsk>(key)
            if (ask == null) {
                refused += packet.id
                return@listen refused.size >= PAIR_TRIES
            }
            paired = RemoteLink(ask.id, ask.key, ask.phone.take(NAME_MAX))
            val answer = sealPacket(RemoteKind.PAIR_ANSWER, packet.id, key, PairAnswer(tvName))
            // Trois fois : une réponse perdue laisserait la télé seule à se croire reliée.
            repeat(3) {
                socket.reply(answer, from)
                delay(PAIR_REPEAT_MS)
            }
            true
        }
        return paired
    }

    /** Reçoit les messages jusqu'à l'annulation, ou jusqu'à ce que [onPacket] rende vrai. */
    private suspend fun listen(onPacket: suspend (DatagramSocket, RemotePacket, SocketAddress) -> Boolean) = coroutineScope {
        val socket = DatagramSocket(null)
        // Une lecture réseau ne s'annule pas : fermer le port l'interrompt.
        val closer = launch(Dispatchers.IO) {
            try {
                awaitCancellation()
            } finally {
                socket.close()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                val buffer = ByteArray(PACKET_MAX)
                while (true) {
                    val received = DatagramPacket(buffer, buffer.size)
                    socket.receive(received)
                    val packet = RemotePacket.parse(buffer, received.length) ?: continue
                    if (onPacket(socket, packet, received.socketAddress)) break
                }
            }
        } catch (e: IOException) {
            // Port fermé par l'annulation : ce n'est pas une panne.
            ensureActive()
            throw e
        } finally {
            closer.cancel()
        }
    }

    private fun DatagramSocket.reply(bytes: ByteArray, to: SocketAddress) {
        try {
            send(DatagramPacket(bytes, bytes.size, to))
        } catch (_: IOException) {
            // Wi-Fi coupé : le téléphone redemandera.
        }
    }

    private companion object {
        const val PAIR_TRIES = 10
        const val PAIR_REPEAT_MS = 100L
        const val NAME_MAX = 40
    }
}

internal const val PACKET_MAX = 2048
