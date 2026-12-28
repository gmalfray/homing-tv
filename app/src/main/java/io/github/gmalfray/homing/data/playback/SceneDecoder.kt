package io.github.gmalfray.homing.data.playback

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat

/**
 * Décode une image clé à la fois, par logiciel : le décodeur matériel reste tout entier à la vidéo en cours.
 */
@OptIn(UnstableApi::class)
internal class SceneDecoder(private val track: MediaFormat) {

    private val mime = track.getString(MediaFormat.KEY_MIME).orEmpty().let { if (it == DOLBY_VISION) hevcBase(track) else it }
    private var codec: MediaCodec? = null
    private var inputSize = 0

    /** Image clé sur laquelle [file] est posé, ou null si le décodeur n'en tire rien. */
    fun decode(file: MediaExtractorCompat): Bitmap? {
        val size = file.sampleSize.toInt()
        if (size <= 0) return null
        if (codec != null && size > inputSize) release()
        val decoder = codec ?: open(size).also { codec = it }
        return try {
            picture(decoder, file).also { decoder.flush() }
        } catch (e: RuntimeException) {
            release()
            throw e
        }
    }

    fun release() {
        codec?.release()
        codec = null
    }

    private fun open(size: Int): MediaCodec {
        val info = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { !it.isEncoder && it.isSoftware() && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
            ?: throw UnsupportedOperationException("Pas de décodeur logiciel pour $mime")
        inputSize = maxOf(size * 3 / 2, MIN_INPUT)
        track.setString(MediaFormat.KEY_MIME, mime)
        track.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, inputSize)
        track.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val decoder = MediaCodec.createByCodecName(info.name)
        try {
            decoder.configure(track, null, null, 0)
            decoder.start()
        } catch (e: RuntimeException) {
            decoder.release()
            throw e
        }
        return decoder
    }

    private fun picture(decoder: MediaCodec, file: MediaExtractorCompat): Bitmap? {
        val deadline = SystemClock.elapsedRealtime() + DECODE_LIMIT_MS
        var step = 0
        val info = MediaCodec.BufferInfo()
        while (SystemClock.elapsedRealtime() < deadline) {
            // L'image, puis la fin du flux : sans elle, le décodeur attendrait les images suivantes.
            if (step < 2) {
                val i = decoder.dequeueInputBuffer(WAIT_US)
                if (i >= 0) {
                    if (step == 0) {
                        val n = file.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        decoder.queueInputBuffer(i, 0, n.coerceAtLeast(0), file.sampleTime.coerceAtLeast(0), 0)
                    } else decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    step++
                }
            }
            val o = decoder.dequeueOutputBuffer(info, WAIT_US)
            if (o < 0) continue
            val image = if (info.size > 0) decoder.getOutputImage(o) else null
            val result = image?.use { it.toBitmap(decoder.getOutputFormat(o)) }
            decoder.releaseOutputBuffer(o, false)
            if (result != null) return result
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return null
        }
        throw IllegalStateException("Décodage trop long")
    }

    private fun Image.toBitmap(format: MediaFormat): Bitmap {
        val crop = cropRect
        val width = minOf(WIDTH, crop.width())
        val height = (width.toLong() * crop.height() / crop.width()).toInt().coerceAtLeast(1)
        fun plane(i: Int) = planes[i].run { YuvPlane(buffer, rowStride, pixelStride) }
        val standard = if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) format.getInteger(MediaFormat.KEY_COLOR_STANDARD) else 0
        val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
        val old = if (standard == 0) crop.height() < 720 else standard == MediaFormat.COLOR_STANDARD_BT601_PAL || standard == MediaFormat.COLOR_STANDARD_BT601_NTSC
        val picture = YuvPicture(plane(0), plane(1), plane(2), crop.left, crop.top, crop.width(), crop.height())
        val pixels = picture.scaledTo(width, height, bt601 = old, hdr = transfer == MediaFormat.COLOR_TRANSFER_ST2084)
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private companion object {
        const val DOLBY_VISION = "video/dolby-vision"
        const val WIDTH = 480
        const val MIN_INPUT = 1024 * 1024
        const val WAIT_US = 10_000L
        const val DECODE_LIMIT_MS = 4_000L

        /** Presque tous les Dolby Vision contiennent une image HEVC ordinaire. Pas le profil 5, dont les couleurs seraient fausses. */
        fun hevcBase(track: MediaFormat): String {
            val profile = if (track.containsKey(MediaFormat.KEY_PROFILE)) track.getInteger(MediaFormat.KEY_PROFILE) else 0
            return if (profile == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn) DOLBY_VISION else MediaFormat.MIMETYPE_VIDEO_HEVC
        }

        fun MediaCodecInfo.isSoftware() =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isSoftwareOnly && !isAlias
            else name.startsWith("OMX.google.") || name.startsWith("c2.android.")
    }
}
