package io.github.gmalfray.homing.data.playback

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaFormat
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import io.github.gmalfray.homing.data.reported
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Miniatures tirées du fichier vidéo lui-même, quand le serveur n'en prépare pas : l'image clé la plus proche est lue à
 * part de la vidéo en cours.
 */
@OptIn(UnstableApi::class)
class ScenePictures(http: OkHttpClient, url: String) {

    private val file = RemoteFile(http, url)
    private val worker = Executors.newSingleThreadExecutor()
    private val dispatcher = worker.asCoroutineDispatcher()
    private val kept = LruCache<Long, Bitmap>(PICTURES_KEPT)
    private var opened: Opened? = null
    private var last: Pair<Long, Bitmap>? = null
    private var misses = 0
    @Volatile private var closed = false

    /** Vrai une fois qu'une miniature a pu être faite. */
    @Volatile var works = false
        private set

    /** Vrai quand ce fichier ne donne pas de miniatures : inutile d'insister. */
    @Volatile var failed = false
        private set

    /** Image proche de [positionMs], ou null. Une seule à la fois. */
    suspend fun at(positionMs: Long): Bitmap? = kept[positionMs] ?: withContext(dispatcher) {
        if (failed || closed) return@withContext null
        val picture = runCatching { picture(positionMs * 1000) }
            .let { if (closed) it else it.reported("Lecteur · miniature") }.getOrNull()
        if (picture != null) {
            works = true
            misses = 0
            kept.put(positionMs, picture)
        } else if (++misses >= MAX_MISSES) {
            failed = true
        }
        picture
    }

    fun close() {
        closed = true
        file.cancel()
        worker.execute { opened?.run { runCatching { decoder.release() }; runCatching { extractor.release() } } }
        worker.shutdown()
    }

    private fun picture(positionUs: Long): Bitmap? {
        val (extractor, decoder) = opened ?: open().also { opened = it }
        extractor.seekTo(positionUs, MediaExtractorCompat.SEEK_TO_CLOSEST_SYNC)
        val time = extractor.sampleTime
        if (time < 0) return null
        // Sans index, le fichier revient toujours au début : mieux vaut pas d'image qu'une fausse, même si le début a marché.
        if (abs(time - positionUs) > MAX_DRIFT_US) {
            works = false
            failed = true
            return null
        }
        last?.let { (at, picture) -> if (at == time) return picture }
        return decoder.decode(extractor)?.also { last = time to it }
    }

    private fun open(): Opened {
        // Le fichier passe toujours par [RemoteFile] ; Media3 demande une autre source, qui ne sert pas.
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), DefaultHttpDataSource.Factory())
        try {
            extractor.setDataSource(Source(file))
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: throw UnsupportedOperationException("Pas d'image dans ce fichier")
            extractor.selectTrack(track)
            return Opened(extractor, SceneDecoder(extractor.getTrackFormat(track)))
        } catch (e: Exception) {
            extractor.release()
            throw e
        }
    }

    private data class Opened(val extractor: MediaExtractorCompat, val decoder: SceneDecoder)

    private class Source(private val file: RemoteFile) : MediaDataSource() {
        override fun getSize() = file.size()
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int) = file.readAt(position, buffer, offset, size)
        // Media3 ferme et rouvre la source à chaque saut.
        override fun close() = Unit
    }

    private companion object {
        const val PICTURES_KEPT = 40
        const val MAX_MISSES = 3
        const val MAX_DRIFT_US = 40_000_000L
    }
}
