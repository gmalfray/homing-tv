package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.RemoteFile
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RemoteFileTest {
    private val content = ByteArray(600_000) { (it * 31 % 251).toByte() }
    private var ranges = true
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!ranges) return MockResponse().setBody("tout le film")
                val (from, to) = request.getHeader("Range")!!.removePrefix("bytes=").split('-').map { it.toInt() }
                val end = minOf(to, content.size - 1)
                return MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $from-$end/${content.size}")
                    .setBody(Buffer().write(content, from, end - from + 1))
            }
        }
        start()
    }
    private val file = RemoteFile(OkHttpClient(), server.url("/film").toString())

    @After fun stop() = server.shutdown()

    @Test fun readsAcrossPieces() {
        val out = ByteArray(300_010)
        assertEquals(300_000, file.readAt(250_000, out, 10, 300_000))
        assertArrayEquals(content.copyOfRange(250_000, 550_000), out.copyOfRange(10, 300_010))
        assertEquals(content.size.toLong(), file.size())
    }

    @Test fun stopsAtTheEnd() {
        assertEquals(1_000, file.readAt(599_000, ByteArray(5_000), 0, 5_000))
        assertEquals(-1, file.readAt(600_000, ByteArray(10), 0, 10))
    }

    @Test fun asksOncePerPiece() {
        repeat(5) { file.readAt(1_000L * it, ByteArray(500), 0, 500) }
        assertEquals(1, server.requestCount)
    }

    @Test fun refusesAServerThatSendsEverything() {
        ranges = false
        assertThrows(IOException::class.java) { file.size() }
    }

    @Test fun readsNothingOnceCancelled() {
        file.cancel()
        assertThrows(IOException::class.java) { file.size() }
        assertEquals(0, server.requestCount)
    }
}
