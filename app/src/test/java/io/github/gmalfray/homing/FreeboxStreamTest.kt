package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.freebox.FbxStream
import io.github.gmalfray.homing.data.freebox.FreeboxStream
import io.github.gmalfray.homing.data.freebox.pickStream
import io.github.gmalfray.homing.data.freebox.programKind
import io.github.gmalfray.homing.data.tmdb.MediaKind
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeboxStreamTest {
    /** Fausse Freebox : répond en RTSP comme la vraie, et envoie [packets] en UDP à la commande PLAY. */
    private class FakeBox(private val packets: List<ByteArray>, private val setupStatus: String = "200 OK") : AutoCloseable {
        private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val requests = CopyOnWriteArrayList<String>()
        val url = "rtsp://127.0.0.1:${server.localPort}/fbxtv_pub/stream?namespace=1&service=201"
        private val worker = thread {
            runCatching {
                server.accept().use { client ->
                    val input = client.getInputStream().bufferedReader()
                    var port = 0
                    while (true) {
                        val lines = generateSequence { input.readLine()?.ifEmpty { null } }.toList()
                        if (lines.isEmpty()) break
                        requests += lines.joinToString("\n")
                        val method = lines.first().substringBefore(' ')
                        lines.firstOrNull { it.startsWith("Transport") }?.let { port = it.substringAfter("client_port=").substringBefore('-').toInt() }
                        val answer = when (method) {
                            "DESCRIBE" -> "RTSP/1.0 200 OK\r\nContent-Length: 5\r\n\r\nv=0\r\n"
                            "SETUP" -> "RTSP/1.0 $setupStatus\r\nSession: abc;timeout=30\r\n\r\n"
                            else -> "RTSP/1.0 200 OK\r\n\r\n"
                        }
                        client.getOutputStream().write(answer.toByteArray())
                        if (method == "PLAY") DatagramSocket().use { udp ->
                            packets.forEach { udp.send(DatagramPacket(it, it.size, InetAddress.getLoopbackAddress(), port)) }
                        }
                    }
                }
            }
        }

        fun awaitEnd() = worker.join(5_000)
        override fun close() = server.close()
    }

    private fun rtp(sequence: Int, payload: ByteArray, type: Int = 33, flags: Int = 0x80, extra: ByteArray = ByteArray(0)) =
        byteArrayOf(flags.toByte(), type.toByte(), (sequence shr 8).toByte(), sequence.toByte()) + ByteArray(8) + extra + payload

    private fun ts(value: Int) = ByteArray(188) { value.toByte() }

    @Test
    fun `le MPEG-TS sort des paquets, sans en-tete, bourrage ni paquet en retard`() {
        val packets = listOf(
            rtp(65_534, ts(1)),
            // Extension d'en-tête d'un mot, puis trois octets de bourrage.
            rtp(65_535, ts(2) + byteArrayOf(0, 0, 3), flags = 0x80 or 0x10 or 0x20, extra = byteArrayOf(0, 0, 0, 1, 9, 9, 9, 9)),
            rtp(65_534, ts(7)),
            rtp(0, ts(8), type = 96),
            byteArrayOf(1, 2, 3),
            rtp(2, ts(3)),
        )
        FakeBox(packets).use { box ->
            val read = ByteArrayOutputStream()
            FreeboxStream(box.url).use { stream ->
                stream.open()
                val buffer = ByteArray(100)
                while (read.size() < 3 * 188) read.write(buffer, 0, stream.read(buffer, 0, buffer.size))
                assertEquals(3L to 2L, stream.received to stream.lost)
            }
            assertArrayEquals(ts(1) + ts(2) + ts(3), read.toByteArray())
            box.awaitEnd()
            assertEquals(listOf("DESCRIBE", "SETUP", "PLAY", "TEARDOWN"), box.requests.map { it.substringBefore(' ') })
            assertTrue(box.requests.takeLast(2).all { "Session: abc" in it.lines() })
        }
    }

    @Test
    fun `une chaine refusee est une erreur`() {
        FakeBox(emptyList(), setupStatus = "461 Unsupported Transport").use { box ->
            FreeboxStream(box.url).use { stream -> assertThrows(IOException::class.java) { stream.open() } }
        }
    }

    @Test
    fun `interrompre le thread arrete la lecture`() {
        FakeBox(emptyList()).use { box ->
            var failure: Throwable? = null
            val reader = thread {
                FreeboxStream(box.url).use { stream ->
                    failure = runCatching { stream.open(); stream.read(ByteArray(10), 0, 10) }.exceptionOrNull()
                }
            }
            Thread.sleep(500)
            reader.interrupt()
            reader.join(1_500)
            assertTrue(!reader.isAlive && failure is IOException)
        }
    }

    @Test
    fun `la HD est preferee, et une chaine sans flux n'en a pas`() {
        fun stream(quality: String) = FbxStream(quality, "rtsp://box/$quality")
        assertEquals("rtsp://box/hd", pickStream(listOf(stream("auto"), stream("hd"), stream("sd"))))
        assertEquals("rtsp://box/ld", pickStream(listOf(stream("ld"))))
        assertNull(pickStream(emptyList()))
        assertNull(pickStream(listOf(FbxStream("hd", null))))
    }

    @Test
    fun `seuls les films et les series ont une bande-annonce`() {
        assertEquals(MediaKind.MOVIE, programKind("Téléfilm"))
        assertEquals(MediaKind.MOVIE, programKind("Film"))
        assertEquals(MediaKind.TV, programKind("Série/Feuilleton"))
        listOf("Jeu", "Magazine", "Documentaire", null).forEach { assertNull(programKind(it)) }
    }
}
