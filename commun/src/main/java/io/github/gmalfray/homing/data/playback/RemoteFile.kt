package io.github.gmalfray.homing.data.playback

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Fichier distant lu par morceaux, là où on en a besoin. Les derniers morceaux restent en mémoire : un lecteur de
 * vidéo revient souvent au même endroit. Un seul fil à la fois, sauf [cancel].
 */
class RemoteFile(private val http: OkHttpClient, private val url: String) {

    private val blocks = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = size > BLOCKS_KEPT
    }
    private var length = -1L
    @Volatile private var call: Call? = null
    @Volatile private var cancelled = false

    fun size(): Long {
        if (length < 0) block(0)
        return length
    }

    /** Nombre d'octets lus, -1 à la fin du fichier. */
    fun readAt(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (position >= size()) return -1
        var done = 0
        while (done < count && position + done < length) {
            val at = position + done
            val data = block(at / BLOCK)
            val from = (at % BLOCK).toInt()
            val n = minOf(count - done, data.size - from)
            if (n <= 0) throw IOException("Morceau incomplet")
            data.copyInto(buffer, offset + done, from, from + n)
            done += n
        }
        return done
    }

    /** Au plus [count] octets : moins à la fin du fichier. */
    fun bytes(position: Long, count: Int): ByteArray {
        val out = ByteArray(count)
        return out.copyOf(readAt(position, out, 0, count).coerceAtLeast(0))
    }

    /** Coupe la lecture en cours et refuse les suivantes. Depuis n'importe quel fil. */
    fun cancel() {
        cancelled = true
        call?.cancel()
    }

    private fun block(index: Long): ByteArray {
        blocks[index]?.let { return it }
        val start = index * BLOCK
        // Ni cache ni compression : ce sont des bouts de vidéo.
        val request = Request.Builder().url(url).header("Range", "bytes=$start-${start + BLOCK - 1}")
            .header("Accept-Encoding", "identity").cacheControl(NO_STORE).build()
        val next = http.newCall(request).also { call = it }
        if (cancelled) throw IOException("Lecture arrêtée")
        val data = next.execute().use { r ->
            // Sans lecture par morceaux, le serveur enverrait tout le film.
            if (r.code != 206) throw IOException("Lecture par morceaux refusée (${r.code})")
            length = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: throw IOException("Taille inconnue")
            r.body!!.bytes()
        }
        blocks[index] = data
        return data
    }

    private companion object {
        const val BLOCK = 256 * 1024
        const val BLOCKS_KEPT = 24
        val NO_STORE = okhttp3.CacheControl.Builder().noStore().build()
    }
}
