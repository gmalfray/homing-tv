package io.github.gmalfray.homing.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import io.github.gmalfray.homing.R
import io.github.gmalfray.homing.data.playback.SoundTweaks
import io.github.gmalfray.homing.data.playback.SubtitleBackground
import io.github.gmalfray.homing.data.playback.SubtitleFont
import io.github.gmalfray.homing.data.playback.SubtitleLook

/** Applique l'apparence choisie dans les Réglages. */
@OptIn(UnstableApi::class)
internal fun SubtitleView.applyLook(look: SubtitleLook) {
    val typeface = when (look.font) {
        SubtitleFont.HOMING -> ResourcesCompat.getFont(context, R.font.dm_sans)
        SubtitleFont.ANDROID -> Typeface.SANS_SERIF
        SubtitleFont.SERIF -> Typeface.SERIF
    }
    val background = when (look.background) {
        SubtitleBackground.OUTLINE -> AndroidColor.TRANSPARENT
        SubtitleBackground.VEIL -> AndroidColor.argb(150, 0, 0, 0)
        SubtitleBackground.BLACK -> AndroidColor.BLACK
    }
    val edge = if (look.background == SubtitleBackground.OUTLINE) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE
    setStyle(CaptionStyleCompat(look.color.argb, background, AndroidColor.TRANSPARENT, edge, AndroidColor.BLACK, typeface))
    // L'italique du fichier reste, pas ses tailles : c'est le réglage qui décide.
    setApplyEmbeddedFontSizes(false)
}

/** Exemple à la taille réelle, tel qu'il apparaîtra sur une vidéo en plein écran. */
@OptIn(UnstableApi::class)
@Composable
internal fun SubtitleSample(look: SubtitleLook) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF5C6B7A), Color(0xFFB9A58C)))),
        factory = { SubtitleView(it).apply { setCues(listOf(Cue.Builder().setText("Voici un exemple\nde sous-titres.").build())) } },
        update = {
            it.applyLook(look)
            val screen = it.resources.displayMetrics.run { minOf(widthPixels, heightPixels) }
            it.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, screen * SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * look.size.scale)
        },
    )
}

/** Lecteur dont les sous-titres peuvent être avancés ou retardés, quand le fichier est mal synchronisé, et le son retouché par [sound]. */
@OptIn(UnstableApi::class)
internal class PlayerRenderers(context: Context, private val sound: SoundTweaks) : DefaultRenderersFactory(context) {
    /** Positif : les sous-titres viennent plus tard. Lu par le fil de lecture. */
    @Volatile var delayMs = 0L

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
        sound.sink(context, enableFloatOutput, enableAudioOutputPlaybackParams)

    override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
        val built = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, built)
        built.mapTo(out) { renderer ->
            object : ForwardingRenderer(renderer) {
                private fun shifted(positionUs: Long) = positionUs - delayMs * 1000

                override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(shifted(positionUs), elapsedRealtimeUs)

                override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) =
                    super.resetPosition(shifted(positionUs), sampleStreamIsResetToKeyFrame)
            }
        }
    }
}
