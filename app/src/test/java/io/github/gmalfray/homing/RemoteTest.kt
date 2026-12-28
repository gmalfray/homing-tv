package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.cast.broadcastOf
import io.github.gmalfray.homing.data.remote.PhoneRemote
import io.github.gmalfray.homing.data.remote.RemoteAsk
import io.github.gmalfray.homing.data.remote.RemoteCommand
import io.github.gmalfray.homing.data.remote.RemoteKind
import io.github.gmalfray.homing.data.remote.RemoteLink
import io.github.gmalfray.homing.data.remote.RemotePacket
import io.github.gmalfray.homing.data.remote.RemoteStatus
import io.github.gmalfray.homing.data.remote.RemoteTarget
import io.github.gmalfray.homing.data.remote.TvRemote
import io.github.gmalfray.homing.data.remote.cleanPairingCode
import io.github.gmalfray.homing.data.remote.fromHex
import io.github.gmalfray.homing.data.remote.newLink
import io.github.gmalfray.homing.data.remote.newPairingCode
import io.github.gmalfray.homing.data.remote.sealPacket
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteTest {
    private val home = InetAddress.getLoopbackAddress()
    private val port = DatagramSocket(0).use { it.localPort }
    private val link = newLink("Pixel")

    private class FakePlayer : RemoteTarget {
        val orders = mutableListOf<Pair<RemoteCommand, Long>>()
        var playing = true
        override fun status() = RemoteStatus(title = "L'Homme à la hotte", playing = playing, positionMs = 60_000, durationMs = 5_400_000)
        override fun run(command: RemoteCommand, value: Long) {
            orders += command to value
            if (command == RemoteCommand.PAUSE) playing = false
        }
    }

    private fun phone() = PhoneRemote(port, { listOf(home) }, { DatagramSocket() })

    private fun withTv(player: FakePlayer, links: List<RemoteLink> = listOf(link), block: suspend () -> Unit) = runBlocking {
        val tv = launch { TvRemote(port, Dispatchers.Default).serve(links, player) }
        delay(200)
        block()
        tv.cancelAndJoin()
    }

    @Test fun leTelephoneVoitLaLectureEtLaMetEnPause() {
        val player = FakePlayer()
        withTv(player) {
            val phone = phone()
            val seen = phone.look(listOf(link))!!
            assertEquals("L'Homme à la hotte", seen.status.title)
            assertEquals(false, phone.send(seen, RemoteCommand.PAUSE)!!.status.playing)
            phone.send(seen, RemoteCommand.SEEK_TO, 90_000)
        }
        assertEquals(listOf(RemoteCommand.PAUSE to 0L, RemoteCommand.SEEK_TO to 90_000L), player.orders)
    }

    @Test fun unTelephoneNonRelieNeVoitRien() {
        val player = FakePlayer()
        withTv(player) {
            assertNull(phone().look(listOf(newLink("Inconnu"))))
            // Identifiant connu, mais pas la clé.
            assertNull(phone().look(listOf(link.copy(key = newLink("").key))))
        }
        assertEquals(emptyList<Any>(), player.orders)
    }

    @Test fun unOrdreCapteEtRenvoyeNeSExecutePasDeuxFois() {
        val player = FakePlayer()
        withTv(player) {
            val seen = phone().look(listOf(link))!!
            val order = sealPacket(RemoteKind.ASK, link.id, link.key.fromHex(), RemoteAsk(seen.status.seq + 1, seen.status.epoch, RemoteCommand.SEEK_BY, 10_000))
            // Et l'ordre d'une lecture précédente n'en touche pas une autre.
            val old = sealPacket(RemoteKind.ASK, link.id, link.key.fromHex(), RemoteAsk(seen.status.seq + 2, seen.status.epoch + 1, RemoteCommand.STOP))
            DatagramSocket().use { socket -> listOf(order, order, old).forEach { socket.send(DatagramPacket(it, it.size, home, port)) } }
            delay(300)
        }
        assertEquals(listOf(RemoteCommand.SEEK_BY to 10_000L), player.orders)
    }

    @Test fun laTeleRepondAvantDArreterLaVideo() = runBlocking {
        lateinit var tv: Job
        val player = object : RemoteTarget {
            override fun status() = RemoteStatus(title = "Film", playing = true)
            // La vidéo fermée, l'écoute s'arrête avec elle.
            override fun run(command: RemoteCommand, value: Long) = tv.cancel()
        }
        tv = launch { TvRemote(port, Dispatchers.Default).serve(listOf(link), player) }
        delay(200)
        val phone = phone()
        assertNotNull(phone.send(phone.look(listOf(link))!!, RemoteCommand.STOP))
        tv.join()
    }

    @Test fun lectureFinieLaTeleNeRepondPlus() {
        withTv(FakePlayer()) { assertNotNull(phone().look(listOf(link))) }
        runBlocking { assertNull(phone().look(listOf(link))) }
    }

    @Test fun liaisonParCode() = runBlocking {
        val code = newPairingCode()
        val tv = async { TvRemote(port, Dispatchers.Default).pair(code, "Freebox") }
        delay(200)
        val onPhone = phone().pair(code, "Pixel")!!
        val onTv = tv.await()!!
        assertEquals("Freebox", onPhone.name)
        assertEquals("Pixel", onTv.name)
        assertEquals(onPhone.id to onPhone.key, onTv.id to onTv.key)
    }

    @Test fun tropDeCodesFauxFermentLaLiaison() = runBlocking {
        val tv = async { TvRemote(port, Dispatchers.Default).pair("ABCDEFGH", "Freebox") }
        delay(200)
        DatagramSocket().use { socket ->
            repeat(10) {
                val bad = sealPacket(RemoteKind.PAIR_ASK, newLink("").id, newLink("").key.fromHex(), RemoteAsk(1))
                socket.send(DatagramPacket(bad, bad.size, home, port))
            }
        }
        assertNull(tv.await())
    }

    @Test fun messageModifieRefuse() {
        val bytes = sealPacket(RemoteKind.STATUS, link.id, link.key.fromHex(), RemoteStatus(title = "Film"))
        assertEquals("Film", RemotePacket.parse(bytes, bytes.size)!!.read<RemoteStatus>(link.key.fromHex())!!.title)
        // Une réponse de la télé ne passe pas pour une question.
        bytes[4] = RemoteKind.ASK.ordinal.toByte()
        assertNull(RemotePacket.parse(bytes, bytes.size)!!.open(link.key.fromHex()))
        assertNull(RemotePacket.parse(ByteArray(5), 5))
    }

    @Test fun codeSaisi() {
        assertEquals("ABCD2345", cleanPairingCode(" abcd-2345 "))
        assertNull(cleanPairingCode("ABCD234"))
        assertNull(cleanPairingCode("ABCD2340"))
        assertNotEquals(newPairingCode(), newPairingCode())
    }

    @Test fun adresseDeTousLesAppareils() {
        assertEquals("192.168.0.255", broadcastOf(InetAddress.getByName("192.168.0.18"), 24)!!.hostAddress)
        assertEquals("10.1.3.255", broadcastOf(InetAddress.getByName("10.1.2.3"), 23)!!.hostAddress)
        assertNull(broadcastOf(InetAddress.getByName("10.1.2.3"), 32))
    }
}
