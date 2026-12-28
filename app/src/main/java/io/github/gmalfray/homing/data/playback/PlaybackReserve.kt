package io.github.gmalfray.homing.data.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Réserve de vidéo sur le stockage du téléphone, au-delà de celle que le lecteur garde en mémoire, pour passer les
 * coupures. Elle se remplit à part, sans que le lecteur l'attende jamais : ce qu'elle n'a pas, il le lit sur le réseau.
 * Elle disparaît avec la lecture.
 */
@OptIn(UnstableApi::class)
class PlaybackReserve(private val context: Context, private val minutes: Int) {

    /** Où en est le lecteur dans le fichier [key], de [length] octets. */
    private class Head(val key: String, @Volatile var position: Long, val length: Long)

    /** Par fichier : le lecteur peut aussi ouvrir des sous-titres à part. */
    private val heads = ConcurrentHashMap<String, Head>()
    @Volatile private var cache: SimpleCache? = null
    @Volatile private var writer: CacheWriter? = null
    @Volatile private var closed = false

    /** Fichier que [fill] télécharge devant le lecteur, qui le laisse alors faire au lieu de lire la même chose que lui. */
    @Volatile private var leading: String? = null
    private val folder = File(root(context), UUID.randomUUID().toString())
    private val network = DefaultDataSource.Factory(context)

    /** Source à donner au lecteur. */
    val sources = DataSource.Factory { ReadThrough() }

    /** Faux tant que le lecteur a besoin de toute la connexion. */
    @Volatile var allowed = false
        set(value) {
            field = value
            if (!value) writer?.cancel()
        }

    /** Part du fichier en réserve devant ce que le lecteur a déjà en mémoire, de 0 à 1. */
    fun aheadPart(url: String): Float {
        val at = heads[keyOf(Uri.parse(url))]?.takeIf { it.length > 0 } ?: return 0f
        return (ahead(at).toFloat() / at.length).coerceIn(0f, 1f)
    }

    /** Remplit la réserve de [url] devant le lecteur, jusqu'à l'annulation. */
    suspend fun fill(url: String, durationMs: Long) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(url)
        val key = keyOf(uri)
        try {
            while (isActive && !closed) {
                val at = heads[key]?.takeIf { it.length > 0 }
                if (!allowed || at == null) { leading = null; delay(300); continue }
                try {
                    val store = cache ?: open()
                    val target = reserveBytes(at.length, durationMs, minutes, spaceLeft(store), metered())
                    trim(store, at, target)
                    // La taille du fichier, pour que le lecteur puisse rouvrir la réserve sans réseau.
                    store.applyContentMetadataMutations(key, ContentMetadataMutations().also { ContentMetadataMutations.setContentLength(it, at.length) })
                    val from = at.position + ahead(at)
                    val enough = from >= at.length || from - at.position >= target
                    leading = key.takeIf { !enough || from > at.position }
                    if (enough) { delay(if (from >= at.length) 1_000 else 200); continue }
                    val source = CacheDataSource.Factory().setCache(store).setUpstreamDataSourceFactory(network).setCacheKeyFactory(KEYS)
                        .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(store).setFragmentSize(PIECE))
                        .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE).createDataSource()
                    val piece = DataSpec.Builder().setUri(uri).setPosition(from).setLength(minOf(BATCH, at.length - from))
                        // Sans quoi rien n'est lisible avant la fin de la demande.
                        .setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build()
                    val next = CacheWriter(source, piece, null, null).also { writer = it }
                    if (allowed) next.cache()
                } catch (e: IOException) {
                    // Connexion coupée, ou arrêt demandé : on reprendra où on en était.
                    leading = null
                    if (allowed) delay(RETRY_MS)
                } catch (e: IllegalStateException) {
                    // Réserve fermée entre-temps.
                    if (!closed) throw e
                } finally {
                    writer = null
                }
            }
        } finally {
            leading = null
        }
    }

    /** Une fois le lecteur libéré. */
    fun close() {
        closed = true
        allowed = false
        thread(name = "reserve") { synchronized(this) { erase() } }
    }

    @Synchronized
    private fun open(): SimpleCache {
        if (closed) throw IOException("Réserve fermée")
        // Index dans un fichier du dossier et non dans une base : tout part avec lui.
        @Suppress("DEPRECATION")
        return SimpleCache(folder, NoOpCacheEvictor()).also { cache = it }
    }

    private fun erase() {
        cache?.let { runCatching { it.release() } }
        cache = null
        folder.deleteRecursively()
    }

    private fun ahead(at: Head): Long =
        cache?.let { runCatching { it.getCachedLength(at.key, at.position, C.LENGTH_UNSET.toLong()) }.getOrNull() }?.coerceAtLeast(0) ?: 0

    /** Efface ce que le lecteur a dépassé, et ce qui reste d'un endroit qu'il a quitté. */
    private fun trim(store: SimpleCache, at: Head, target: Long) {
        for (key in store.keys) for (span in store.getCachedSpans(key)) {
            val useful = key == at.key && span.position + span.length > at.position - BEHIND && span.position < at.position + target + BATCH
            if (!useful) store.removeSpan(span)
        }
    }

    private fun spaceLeft(store: SimpleCache) = context.cacheDir.usableSpace + store.cacheSpace

    private fun metered() = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    /** Lit la réserve quand elle a la suite, sinon le réseau, et retient où en est le lecteur. */
    private inner class ReadThrough : DataSource {
        private val direct = network.createDataSource()
        private var stored: DataSource? = null
        private var current: DataSource = direct
        private var spec: DataSpec? = null
        private var at: Head? = null
        private var checkAt = 0L
        private var storedUntil = 0L
        private val listeners = mutableListOf<TransferListener>()

        override fun addTransferListener(listener: TransferListener) {
            listeners += listener
            direct.addTransferListener(listener)
            stored?.addTransferListener(listener)
        }

        override fun open(dataSpec: DataSpec): Long {
            spec = dataSpec
            current = through() ?: direct
            val length = current.open(dataSpec)
            val key = keyOf(dataSpec.uri)
            val total = if (length == C.LENGTH_UNSET.toLong()) heads[key]?.length ?: -1 else dataSpec.position + length
            at = Head(key, dataSpec.position, total).also { heads[key] = it }
            checkAt = dataSpec.position + CHECK_EVERY
            storedUntil = 0
            // Saut hors de la réserve : le lecteur passe d'abord, sans attendre personne.
            if (ahead(at!!) == 0L) allowed = false
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val here = at
            var most = length
            if (here != null && here.position >= storedUntil) {
                val ready = awaitLead(here)
                if (ready > 0) storedUntil = here.position + ready
                // Ouvert avant que la réserve existe : passe dessus dès qu'elle a la suite.
                if (ready > 0 && current === direct) through()?.let { next ->
                    direct.close()
                    current = next
                    next.open(spec!!.subrange(here.position - spec!!.position))
                }
            }
            // Sans dépasser la réserve : au-delà, c'est peut-être à elle de télécharger.
            if (here != null && here.position < storedUntil) most = minOf(length.toLong(), storedUntil - here.position).toInt()
            val n = current.read(buffer, offset, most)
            if (n > 0) here?.let { it.position += n }
            return n
        }

        /**
         * Octets en réserve à la position du lecteur. À zéro, attend que [fill] prenne de l'avance : à deux sur les mêmes
         * octets, ils se partageraient la connexion pour rien. Jamais quand le lecteur a besoin de données, voir [allowed].
         */
        private fun awaitLead(here: Head): Long {
            if (cache == null || here.position < checkAt && leading != here.key) return 0
            checkAt = here.position + CHECK_EVERY
            while (true) {
                val ready = ahead(here)
                if (ready > 0 || !allowed || leading != here.key || here.position >= here.length) return ready
                try { Thread.sleep(50) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
            }
        }

        override fun getUri() = current.uri
        override fun getResponseHeaders(): Map<String, List<String>> = current.responseHeaders
        override fun close() = current.close()

        private fun through(): DataSource? = stored ?: cache?.let { store ->
            CacheDataSource.Factory().setCache(store).setUpstreamDataSourceFactory(network).setCacheKeyFactory(KEYS)
                // Lecture seule : c'est [fill] qui remplit.
                .setCacheWriteDataSinkFactory(null).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
                .also { s -> listeners.forEach(s::addTransferListener); stored = s }
        }
    }

    companion object {
        private const val PIECE = 1024L * 1024
        private const val BATCH = 16L * 1024 * 1024
        private const val BEHIND = 32L * 1024 * 1024
        private const val CHECK_EVERY = 256L * 1024
        private const val RETRY_MS = 3_000L

        private fun root(context: Context) = File(context.cacheDir, "reserve")

        /** Sans les paramètres : l'adresse porte le jeton Plex, que l'index garderait en clair. */
        private fun keyOf(uri: Uri) = uri.path.orEmpty()
        private val KEYS = CacheKeyFactory { keyOf(it.uri) }

        /** Les réserves de lectures interrompues, à effacer au démarrage de l'app. */
        fun leftovers(context: Context): List<File> = root(context).listFiles().orEmpty().toList()
    }
}

/** Octets à garder d'avance : [minutes] de vidéo, moins sur une connexion payante ou un téléphone presque plein. */
fun reserveBytes(length: Long, durationMs: Long, minutes: Int, freeSpace: Long, metered: Boolean): Long {
    if (durationMs <= 0) return 0
    val wanted = (length.toDouble() / durationMs * minutes * 60_000).toLong()
    return minOf(wanted, if (metered) METERED_BYTES else Long.MAX_VALUE, freeSpace / 4)
}

private const val METERED_BYTES = 400L * 1024 * 1024
