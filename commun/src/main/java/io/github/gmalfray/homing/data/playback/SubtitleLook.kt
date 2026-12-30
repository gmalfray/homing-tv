package io.github.gmalfray.homing.data.playback

/** Apparence des sous-titres dans le lecteur. Les sous-titres en images (Blu-ray, DVD) gardent la leur. */
data class SubtitleLook(
    val font: SubtitleFont = SubtitleFont.HOMING,
    val size: SubtitleSize = SubtitleSize.NORMAL,
    val color: SubtitleColor = SubtitleColor.WHITE,
    val background: SubtitleBackground = SubtitleBackground.OUTLINE,
)

enum class SubtitleFont(val label: String) { HOMING("Homing"), ANDROID("Android"), SERIF("Classique") }

enum class SubtitleSize(val label: String, val scale: Float) {
    SMALL("Petite", 0.8f), NORMAL("Normale", 1f), LARGE("Grande", 1.25f), HUGE("Très grande", 1.5f)
}

enum class SubtitleColor(val label: String, val argb: Int) {
    WHITE("Blanc", 0xFFFFFFFF.toInt()), YELLOW("Jaune", 0xFFFFE14D.toInt())
}

enum class SubtitleBackground(val label: String) { OUTLINE("Contour"), VEIL("Voile sombre"), BLACK("Fond noir") }
