package io.github.gmalfray.homing.data.playback

import java.io.IOException

/** Une piste de sous-titres : l'instant de chaque réplique, dans l'ordre, en millisecondes. */
class SubtitleTimes(val forced: Boolean, val starts: List<Long>)

/**
 * Instants des sous-titres d'un fichier MKV, lus dans son index : quelques centaines de Ko, sans parcourir la vidéo.
 * Vide si le fichier est d'un autre format, ou si son index ne parle pas des sous-titres.
 */
fun subtitleTimes(read: (position: Long, count: Int) -> ByteArray): List<SubtitleTimes> {
    val file = Mkv(read)
    val header = file.element(0) ?: return emptyList()
    if (header.id != EBML) return emptyList()
    val segment = file.element(header.end)?.takeIf { it.id == SEGMENT } ?: return emptyList()

    var scaleNs = 1_000_000L
    var forcedByTrack = emptyMap<Long, Boolean>()
    var cues: Mkv.Element? = null
    // L'index est souvent à la fin : le début du fichier dit où.
    var cuesAt: Long? = null
    var at = segment.body
    while (at < segment.end) {
        val e = file.element(at) ?: break
        when (e.id) {
            SEEK_HEAD -> cuesAt = cuesAt ?: file.children(e).filter { it.id == SEEK }.map { seek -> file.children(seek).associateBy { it.id } }
                .firstOrNull { it[SEEK_ID]?.number() == CUES }?.get(SEEK_POSITION)?.number()
            INFO -> file.children(e).firstOrNull { it.id == TIMESTAMP_SCALE }?.let { scaleNs = it.number() }
            TRACKS -> forcedByTrack = file.children(e).filter { it.id == TRACK_ENTRY }.map { t -> file.children(t).associateBy { it.id } }
                .filter { it[TRACK_TYPE]?.number() == SUBTITLE_TYPE && it[TRACK_NUMBER] != null }
                .associate { it.getValue(TRACK_NUMBER).number() to (it[FLAG_FORCED]?.number() == 1L) }
            CUES -> cues = e
            CLUSTER -> break
        }
        at = e.end
    }
    if (forcedByTrack.isEmpty()) return emptyList()
    val index = cues ?: cuesAt?.let { file.element(segment.body + it) }?.takeIf { it.id == CUES } ?: return emptyList()

    val starts = forcedByTrack.keys.associateWith { mutableListOf<Long>() }
    for (point in file.children(index)) {
        if (point.id != CUE_POINT) continue
        val parts = file.children(point)
        val time = parts.firstOrNull { it.id == CUE_TIME }?.number() ?: continue
        for (p in parts) {
            if (p.id != CUE_TRACK_POSITIONS) continue
            val track = file.children(p).firstOrNull { it.id == CUE_TRACK }?.number() ?: continue
            starts[track]?.add(time * scaleNs / 1_000_000)
        }
    }
    return starts.filterValues { it.isNotEmpty() }.map { (track, times) -> SubtitleTimes(forcedByTrack.getValue(track), times.sorted()) }
}

/** Lecture des éléments d'un MKV : un identifiant, une taille, un contenu. */
private class Mkv(private val read: (Long, Int) -> ByteArray) {

    class Element(val id: Long, val body: Long, val end: Long, private val data: ByteArray?, private val from: Int) {
        fun number(): Long {
            var n = 0L
            for (i in 0 until (end - body).toInt().coerceAtMost(8)) n = (n shl 8) or (data!![from + i].toLong() and 0xFF)
            return n
        }

        fun bytes() = data
        fun offset() = from
    }

    /** Élément à cette place dans le fichier, sans son contenu. */
    fun element(at: Long): Element? {
        val head = read(at, 12)
        return parse(head, 0, head.size, at, null)
    }

    fun children(parent: Element): List<Element> {
        val size = parent.end - parent.body
        if (size > MAX_ELEMENT) throw IOException("Index trop gros")
        val data = parent.bytes() ?: read(parent.body, size.toInt())
        val start = if (parent.bytes() != null) parent.offset() else 0
        val stop = minOf(start + size.toInt(), data.size)
        val out = mutableListOf<Element>()
        var at = start
        while (at < stop) {
            val e = parse(data, at, stop, parent.body + (at - start), data) ?: break
            val next = at + (e.end - (parent.body + (at - start)))
            if (next > stop) break
            out += e
            at = next.toInt()
        }
        return out
    }

    private fun parse(data: ByteArray, at: Int, stop: Int, position: Long, keep: ByteArray?): Element? {
        if (at >= stop) return null
        val idSize = Integer.numberOfLeadingZeros(data[at].toInt() and 0xFF) - 23
        if (idSize > 4 || at + idSize >= stop) return null
        var id = 0L
        for (i in 0 until idSize) id = (id shl 8) or (data[at + i].toLong() and 0xFF)
        val sizeAt = at + idSize
        val first = data[sizeAt].toInt() and 0xFF
        val sizeSize = Integer.numberOfLeadingZeros(first) - 23
        if (sizeSize > 8 || sizeAt + sizeSize > stop) return null
        var size = (first and ((1 shl (8 - sizeSize)) - 1)).toLong()
        var unknown = size == (1L shl (8 - sizeSize)) - 1
        for (i in 1 until sizeSize) {
            val b = data[sizeAt + i].toLong() and 0xFF
            unknown = unknown && b == 0xFFL
            size = (size shl 8) or b
        }
        val body = position + idSize + sizeSize
        return Element(id, body, if (unknown) Long.MAX_VALUE else body + size, keep, sizeAt + sizeSize)
    }

    private companion object {
        const val MAX_ELEMENT = 8L * 1024 * 1024
    }
}

private const val EBML = 0x1A45DFA3L
private const val SEGMENT = 0x18538067L
private const val SEEK_HEAD = 0x114D9B74L
private const val SEEK = 0x4DBBL
private const val SEEK_ID = 0x53ABL
private const val SEEK_POSITION = 0x53ACL
private const val INFO = 0x1549A966L
private const val TIMESTAMP_SCALE = 0x2AD7B1L
private const val TRACKS = 0x1654AE6BL
private const val TRACK_ENTRY = 0xAEL
private const val TRACK_NUMBER = 0xD7L
private const val TRACK_TYPE = 0x83L
private const val SUBTITLE_TYPE = 0x11L
private const val FLAG_FORCED = 0x55AAL
private const val CLUSTER = 0x1F43B675L
private const val CUES = 0x1C53BB6BL
private const val CUE_POINT = 0xBBL
private const val CUE_TIME = 0xB3L
private const val CUE_TRACK_POSITIONS = 0xB7L
private const val CUE_TRACK = 0xF7L
