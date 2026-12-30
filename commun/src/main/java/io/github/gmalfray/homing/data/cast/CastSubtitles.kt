package io.github.gmalfray.homing.data.cast

/** Une réplique, du début à la fin de son affichage. */
internal data class Cue(val startMs: Long, val endMs: Long, val text: String)

/**
 * Sous-titres prêts pour une télé, en SRT, que [source] soit en SRT ou en ASS (le format où Plex sort ceux d'un MKV).
 * [fromMs] : instant du film où commence la vidéo envoyée ; les répliques d'avant n'ont plus lieu d'être.
 */
internal fun tvSubtitles(source: String, fromMs: Long): String? {
    val cues = (if (source.contains("[Events]")) readAss(source) else readSrt(source))
        .filter { it.endMs > fromMs && it.text.isNotBlank() }.sortedBy { it.startMs }
    if (cues.isEmpty()) return null
    return cues.withIndex().joinToString("\n") { (i, cue) ->
        "${i + 1}\n${srtClock((cue.startMs - fromMs).coerceAtLeast(0))} --> ${srtClock(cue.endMs - fromMs)}\n${cue.text}\n"
    }
}

private val SRT_TIMES = Regex("""(\d+):(\d+):(\d+)[,.](\d+)\s*-->\s*(\d+):(\d+):(\d+)[,.](\d+)""")

private fun readSrt(source: String): List<Cue> = source.replace("\r\n", "\n").trimStart('\uFEFF').split(Regex("\n{2,}")).mapNotNull { block ->
    val lines = block.trim('\n').lines()
    val at = lines.indexOfFirst { SRT_TIMES.containsMatchIn(it) }.takeIf { it >= 0 } ?: return@mapNotNull null
    val t = SRT_TIMES.find(lines[at])!!.groupValues
    Cue(millis(t[1], t[2], t[3], t[4]), millis(t[5], t[6], t[7], t[8]), lines.drop(at + 1).joinToString("\n").trim())
}

private val ASS_TIME = Regex("""(\d+):(\d+):(\d+)[.](\d+)""")

private fun readAss(source: String): List<Cue> = source.lineSequence().filter { it.startsWith("Dialogue:") }.mapNotNull { line ->
    // Le texte vient en dernier et peut contenir des virgules.
    val fields = line.removePrefix("Dialogue:").split(",", limit = 10).takeIf { it.size == 10 } ?: return@mapNotNull null
    val start = ASS_TIME.find(fields[1])?.groupValues ?: return@mapNotNull null
    val end = ASS_TIME.find(fields[2])?.groupValues ?: return@mapNotNull null
    // Un dessin, pas une réplique.
    if (Regex("""\{[^}]*\\p[1-9]""").containsMatchIn(fields[9])) return@mapNotNull null
    val text = fields[9].replace(Regex("""\{[^}]*\}"""), "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()
    Cue(millis(start[1], start[2], start[3], start[4]), millis(end[1], end[2], end[3], end[4]), text)
}.toList()

private fun millis(h: String, m: String, s: String, fraction: String) =
    ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + fraction.padEnd(3, '0').take(3).toLong()

private fun srtClock(ms: Long) = clock(ms) + ",%03d".format(java.util.Locale.ROOT, ms % 1000)
