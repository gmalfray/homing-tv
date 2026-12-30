package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gmalfray.homing.data.playback.SubtitleBackground
import io.github.gmalfray.homing.data.playback.SubtitleFont
import io.github.gmalfray.homing.data.playback.SubtitleLook

/** Exemple des sous-titres choisis, dessiné par l'app : dans le lecteur, mpv les écrit lui-même. */
@Composable
internal fun SubtitleSample(look: SubtitleLook) {
    Box(
        Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF5C6B7A), Color(0xFFB9A58C)))).padding(bottom = 14.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val veil = when (look.background) {
            SubtitleBackground.OUTLINE -> Color.Transparent
            SubtitleBackground.VEIL -> Color.Black.copy(alpha = 0.55f)
            SubtitleBackground.BLACK -> Color.Black
        }
        val family = when (look.font) {
            SubtitleFont.HOMING -> Body
            SubtitleFont.ANDROID -> FontFamily.SansSerif
            SubtitleFont.SERIF -> FontFamily.Serif
        }
        Text(
            "Voici un exemple\nde sous-titres.",
            Modifier.background(veil).padding(horizontal = 6.dp),
            color = Color(look.color.argb),
            fontSize = 26.sp * look.size.scale,
            lineHeight = 32.sp * look.size.scale,
            fontFamily = family,
            textAlign = TextAlign.Center,
            style = if (look.background == SubtitleBackground.OUTLINE) LocalTextStyle.current.copy(shadow = Shadow(Color.Black, blurRadius = 6f)) else LocalTextStyle.current,
        )
    }
}
