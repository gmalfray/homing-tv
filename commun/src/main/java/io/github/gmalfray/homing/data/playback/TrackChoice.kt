package io.github.gmalfray.homing.data.playback

import java.util.Locale
import kotlinx.serialization.Serializable

/** Sous-titres français affichés d'office. */
enum class SubtitleMode(val label: String) {
    /** Seulement les passages en langue étrangère ; en entier si la vidéo n'a pas de piste française. */
    FORCED("Forcés"),
    ALWAYS("Toujours"),
    NEVER("Jamais"),
}

/** Une piste audio ou de sous-titres, qu'elle soit décrite par le fichier ou par Plex. */
data class MediaTrack(
    val language: String?,
    val label: String?,
    val forced: Boolean = false,
    val selected: Boolean = false,
    val supported: Boolean = true,
) {
    /** « fr » pour « fr », « fr-CA », « fre » et « fra » : le lecteur et Plex n'écrivent pas la même chose. Null si inconnue. */
    private val baseLanguage: String?
        get() = language?.lowercase()?.substringBefore('-')?.takeIf { it.isNotBlank() && it != "und" }
            ?.let { SHORT_CODES[it] ?: it }

    /** Beaucoup de fichiers ne remplissent pas la langue mais nomment la piste « VFF » ou « Français ». */
    val isFrench: Boolean get() = baseLanguage?.let { it == "fr" } ?: (label != null && FRENCH_LABEL.containsMatchIn(label))

    val languageKnown: Boolean get() = baseLanguage != null || isFrench

    /** Le drapeau « forcé » manque souvent : le nom de la piste fait foi aussi. */
    val isForced: Boolean get() = forced || (label != null && FORCED_LABEL.containsMatchIn(label))

    /** Commentaires du réalisateur, audiodescription, sous-titres pour sourds : jamais choisis d'office s'il y a mieux. */
    val isSpecial: Boolean get() = label != null && SPECIAL_LABEL.containsMatchIn(label)

    /** Doublage ou sous-titres québécois : pris seulement sans version de France, comme pour les téléchargements. */
    val isQuebec: Boolean get() = language.equals("fr-CA", ignoreCase = true) || (label != null && QUEBEC_LABEL.containsMatchIn(label))

    fun toPref() = TrackPref(if (isFrench) "fr" else baseLanguage, label, isForced)

    fun sameLanguage(pref: TrackPref): Boolean =
        if (pref.language == null) label != null && label == pref.label
        else pref.language == (if (isFrench) "fr" else baseLanguage)

    private companion object {
        /** Codes à trois lettres vers deux, avec les variantes « bibliographiques » des fichiers MKV. */
        val SHORT_CODES: Map<String, String> = Locale.getISOLanguages().filter { it.length == 2 }.associateBy { Locale(it).isO3Language } +
            mapOf("fre" to "fr", "ger" to "de", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el", "rum" to "ro", "per" to "fa", "slo" to "sk", "ice" to "is")
        val FRENCH_LABEL = Regex("""\b(vff|vfq|vfi|vf2?|vostfr|truefrench|french|fran[cç]ais)\b""", RegexOption.IGNORE_CASE)
        val QUEBEC_LABEL = Regex("""\bvfq\b|qu[eé]b|canad""", RegexOption.IGNORE_CASE)
        val FORCED_LABEL = Regex("""\bforc(ed|é|e)""", RegexOption.IGNORE_CASE)
        val SPECIAL_LABEL = Regex("""comment|audio ?desc|descriptive|\bAD\b|\bSDH\b|\bCC\b|malentendant|sourds""", RegexOption.IGNORE_CASE)
    }
}

/** Piste choisie à la main : sa langue, et son nom pour départager deux pistes de même langue (VFF et VFQ). */
@Serializable
data class TrackPref(val language: String? = null, val label: String? = null, val forced: Boolean = false)

/** Choix faits pendant la lecture. Null : pas de choix, le réglage global s'applique. */
@Serializable
data class TrackChoice(
    val audio: TrackPref? = null,
    val text: TrackPref? = null,
    val textOff: Boolean = false,
) {
    val hasTextChoice: Boolean get() = textOff || text != null
}

/** Rang de la piste audio à lire, ou null pour laisser celle que le fichier met par défaut. */
fun pickAudio(tracks: List<MediaTrack>, frenchFirst: Boolean, choice: TrackChoice): Int? {
    choice.audio?.let { wanted -> best(tracks, wanted) { it.sameLanguage(wanted) }?.let { return it } }
    return if (frenchFirst) best(tracks, null) { it.isFrench } else null
}

/** Rang des sous-titres à afficher selon la piste audio lue, ou null pour ne rien afficher. */
fun pickText(tracks: List<MediaTrack>, audio: MediaTrack?, mode: SubtitleMode, choice: TrackChoice): Int? {
    if (choice.textOff) return null
    choice.text?.let { wanted ->
        best(tracks, wanted) { it.sameLanguage(wanted) && it.isForced == wanted.forced }?.let { return it }
    }
    if (mode == SubtitleMode.NEVER) return null
    val forced = best(tracks, null) { it.isFrench && it.isForced }
    // Langue de l'audio inconnue : on ne couvre pas l'image de sous-titres peut-être inutiles.
    val foreignAudio = audio != null && audio.languageKnown && !audio.isFrench
    if (mode == SubtitleMode.FORCED && !foreignAudio) return forced
    return best(tracks, null) { it.isFrench && !it.isForced } ?: forced
}

/** Parmi les pistes qui conviennent : celle du même nom, sinon une piste ordinaire, de France plutôt que du Québec, puis celle déjà lue. */
private fun best(tracks: List<MediaTrack>, wanted: TrackPref?, matches: (MediaTrack) -> Boolean): Int? =
    tracks.withIndex().filter { it.value.supported && matches(it.value) }.maxWithOrNull(
        compareBy<IndexedValue<MediaTrack>> { wanted?.label != null && it.value.label == wanted.label }
            .thenBy { !it.value.isSpecial }
            .thenBy { !it.value.isQuebec }
            .thenBy { it.value.selected }
            .thenByDescending { it.index },
    )?.index
