package io.github.gmalfray.homing.data.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * « Voix plus claires » et « Mode nuit ». Modifiables pendant la lecture : lus par le fil du son.
 * Ils n'agissent que sur un son décodé ici. Voir [sink] pour celui que la télé décoderait elle-même.
 */
@OptIn(UnstableApi::class)
internal class SoundTweaks(@Volatile var clearVoices: Boolean, @Volatile var night: Boolean) {
    val active get() = clearVoices || night

    /** Canaux du son décodé, 0 s'il part tel quel vers la télé. */
    @Volatile var decodedChannels = 0
        private set

    /** Sortie du son. Tant qu'une option est active, un son que l'appareil sait décoder n'est plus envoyé tel quel à la télé. */
    fun sink(context: Context, floatOutput: Boolean, outputParameters: Boolean): AudioSink {
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(floatOutput)
            .setEnableAudioOutputPlaybackParameters(outputParameters)
            .setAudioProcessors(arrayOf(TweaksProcessor(this)))
            .build()
        return object : ForwardingAudioSink(sink) {
            override fun supportsFormat(format: Format) = !mustDecode(format) && super.supportsFormat(format)

            override fun getFormatSupport(format: Format) =
                if (mustDecode(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)

            override fun configure(config: AudioSink.AudioSinkConfig) {
                decodedChannels = config.format.takeIf { it.sampleMimeType == MimeTypes.AUDIO_RAW }?.channelCount ?: 0
                super.configure(config)
            }
        }
    }

    /** Sans décodeur sur l'appareil (DTS sur la Freebox), le son reste envoyé tel quel : mieux vaut sans l'effet que muet. */
    private fun mustDecode(format: Format) = active && format.sampleMimeType != MimeTypes.AUDIO_RAW &&
        runCatching { MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, format, false, false).isNotEmpty() }.getOrDefault(false)
}

@OptIn(UnstableApi::class)
internal class TweaksProcessor(private val tweaks: SoundTweaks) : BaseAudioProcessor() {
    private var filter: SoundFilter? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        // Le lecteur vide aussi un traitement jamais réglé, ou déjà fermé.
        filter = inputAudioFormat.takeIf { it != AudioProcessor.AudioFormat.NOT_SET }?.let { SoundFilter(it.sampleRate, it.channelCount) }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining())
        val filter = filter
        if (tweaks.active && filter != null) filter.process(inputBuffer, output, tweaks.clearVoices, tweaks.night) else output.put(inputBuffer)
        output.flip()
    }

    override fun onReset() { filter = null }
}

/**
 * Traitement du son décodé, sur des échantillons de 16 bits entrelacés, dans l'ordre d'Android : gauche, droite, centre, graves, arrière.
 * Les voix sont au centre : dans son canal à partir de 5 canaux, sinon dans ce que gauche et droite ont en commun.
 */
internal class SoundFilter(rate: Int, private val channels: Int) {
    private val center = if (channels == 3 || channels >= 5) 2 else -1
    private val bass = if (channels >= 6) 3 else -1
    private val presence = Presence(rate)
    private val frame = FloatArray(channels)

    private val attack = 1 - exp(-STEP / (rate * ATTACK_S))
    private val release = 1 - exp(-STEP / (rate * RELEASE_S))
    private val limitRelease = 1 - exp(-1f / (rate * LIMIT_RELEASE_S))
    private var sum = 0f
    private var counted = 0
    private var energy = 0f
    private var gain = 1f
    private var gainStep = 0f
    private var limit = 1f

    fun process(input: ByteBuffer, output: ByteBuffer, clearVoices: Boolean, night: Boolean) {
        while (input.remaining() >= channels * 2) {
            for (c in 0 until channels) frame[c] = input.getShort() / FULL
            if (clearVoices) liftVoices()
            if (night) evenOut()
            hold()
            for (c in 0 until channels) output.putShort((frame[c] * FULL).toInt().coerceIn(-32768, 32767).toShort())
        }
    }

    private fun liftVoices() {
        when {
            center >= 0 -> for (c in 0 until channels) frame[c] = if (c == center) presence.filter(frame[c]) * VOICE_GAIN else frame[c] * AROUND_GAIN
            channels == 1 -> frame[0] = presence.filter(frame[0])
            else -> {
                val side = (frame[0] - frame[1]) / 2 * AROUND_GAIN
                val voice = presence.filter((frame[0] + frame[1]) / 2)
                frame[0] = voice + side
                frame[1] = voice - side
            }
        }
    }

    /** Les passages forts baissent, les passages faibles montent. */
    private fun evenOut() {
        if (bass >= 0) frame[bass] *= NIGHT_BASS_GAIN
        for (c in 0 until channels) if (c != bass) sum += frame[c] * frame[c]
        if (++counted == STEP) {
            val now = sum / STEP / if (channels == 1) 1 else 2
            energy += (now - energy) * if (now > energy) attack else release
            val over = 10 * log10(energy + 1e-9f) - NIGHT_THRESHOLD_DB
            val target = 10f.pow((NIGHT_LIFT_DB - over.coerceAtLeast(0f) * (1 - 1 / NIGHT_RATIO)) / 20)
            gainStep = (target - gain) / STEP
            sum = 0f
            counted = 0
        }
        gain += gainStep
        for (c in 0 until channels) frame[c] *= gain
    }

    /** Ce que les gains feraient saturer est retenu aussitôt, puis relâché doucement. */
    private fun hold() {
        var peak = 0f
        for (sample in frame) peak = maxOf(peak, abs(sample))
        limit += (1 - limit) * limitRelease
        if (peak * limit > CEILING) limit = min(limit, CEILING / peak)
        if (limit < 1f) for (c in 0 until channels) frame[c] *= limit
    }

    /** Relève la bande qui rend les mots compréhensibles, autour de 2,2 kHz. */
    private class Presence(rate: Int) {
        private val b0: Float
        private val b1: Float
        private val b2: Float
        private val a2: Float
        private var z1 = 0f
        private var z2 = 0f

        init {
            val w = 2 * PI * PRESENCE_HZ.coerceAtMost(rate / 4.0) / rate
            val alpha = sin(w) / (2 * PRESENCE_Q)
            val a = 10.0.pow(PRESENCE_DB / 40)
            val a0 = 1 + alpha / a
            b0 = ((1 + alpha * a) / a0).toFloat()
            b1 = (-2 * cos(w) / a0).toFloat()
            b2 = ((1 - alpha * a) / a0).toFloat()
            a2 = ((1 - alpha / a) / a0).toFloat()
        }

        fun filter(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - b1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private companion object {
        const val FULL = 32768f
        const val VOICE_GAIN = 1.4f
        const val AROUND_GAIN = 0.7f
        const val PRESENCE_HZ = 2200.0
        const val PRESENCE_Q = 0.7
        const val PRESENCE_DB = 5.0
        const val NIGHT_THRESHOLD_DB = -30f
        const val NIGHT_RATIO = 3f
        const val NIGHT_LIFT_DB = 7f
        const val NIGHT_BASS_GAIN = 0.5f
        const val STEP = 32
        const val ATTACK_S = 0.01f
        const val RELEASE_S = 0.4f
        const val LIMIT_RELEASE_S = 0.1f
        const val CEILING = 0.97f
    }
}
