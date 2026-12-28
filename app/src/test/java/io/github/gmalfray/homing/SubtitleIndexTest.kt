package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.SubtitleTimes
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.speechEnd
import io.github.gmalfray.homing.data.playback.subtitleTimes
import io.github.gmalfray.homing.data.plex.PlexChapter
import io.github.gmalfray.homing.data.plex.PlexItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleIndexTest {
    private val length = 3_690_000L

    private fun hex(id: Long) = generateSequence(id) { it shr 8 }.takeWhile { it > 0 }.map { it.toByte() }.toList().reversed().toByteArray()
    private fun number(n: Long) = ByteArray(8) { (n shr (56 - 8 * it)).toByte() }
    private fun element(id: Long, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { a, b -> a + b }
        return hex(id) + byteArrayOf(0x08, 0, 0, 0, 0).also { size -> for (i in 0..3) size[1 + i] = (body.size shr (24 - 8 * i)).toByte() } + body
    }

    private fun track(number: Long, type: Long, forced: Long = 0) =
        element(0xAE, element(0xD7, number(number)), element(0x83, number(type)), element(0x55AA, number(forced)))

    /** Un MKV dont l'index, à la fin, suit [padding] octets de vidéo. */
    private fun mkv(padding: Int = 100_000): ByteArray {
        val info = element(0x1549A966, element(0x2AD7B1, number(1_000_000)))
        val tracks = element(0x1654AE6B, track(1, 1), track(2, 0x11), track(3, 0x11, forced = 1))
        val video = element(0x1F43B675, ByteArray(padding))
        fun head(at: Long) = element(0x114D9B74, element(0x4DBB, element(0x53AB, hex(0x1C53BB6B)), element(0x53AC, number(at))))
        val at = (head(0).size + info.size + tracks.size + video.size).toLong()
        fun point(time: Long, vararg on: Long) =
            element(0xBB, element(0xB3, number(time)), *on.map { element(0xB7, element(0xF7, number(it))) }.toTypedArray())
        val cues = element(0x1C53BB6B, point(0, 1), point(4_000, 1, 2), point(9_000, 2), point(12_000, 3))
        return element(0x1A45DFA3, number(1)) + element(0x18538067, head(at), info, tracks, video, cues)
    }

    private fun reader(data: ByteArray, asked: MutableList<Int> = mutableListOf()) = { at: Long, count: Int ->
        asked += count
        data.copyOfRange(at.toInt().coerceAtMost(data.size), (at + count).coerceAtMost(data.size.toLong()).toInt())
    }

    @Test fun `l'index donne l'instant de chaque réplique, sans lire la vidéo`() {
        val asked = mutableListOf<Int>()
        val tracks = subtitleTimes(reader(mkv(), asked))
        assertEquals(listOf(listOf(4_000L, 9_000L), listOf(12_000L)), tracks.map { it.starts })
        assertEquals(listOf(false, true), tracks.map { it.forced })
        assertTrue("${asked.sum()}", asked.sum() < 5_000)
    }

    @Test fun `un autre format ou un fichier coupé ne donne rien`() {
        assertTrue(subtitleTimes(reader(ByteArray(5_000) { it.toByte() })).isEmpty())
        assertTrue(subtitleTimes(reader(ByteArray(0))).isEmpty())
        assertTrue(subtitleTimes(reader(mkv().copyOf(3_000))).isEmpty())
    }

    /** Une réplique toutes les 10 s jusqu'à [last], puis des lignes isolées. */
    private fun lines(last: Long, vararg after: Long) = SubtitleTimes(false, (last - 99 * 10_000..last step 10_000).toList() + after.toList())

    @Test fun `la signature du traducteur ne compte pas`() {
        assertEquals(3_548_000L, speechEnd(listOf(lines(3_540_000, 3_662_000)), length))
        assertEquals(3_548_000L, speechEnd(listOf(lines(3_540_000, 3_640_000, 3_642_000)), length))
    }

    @Test fun `des répliques après un silence comptent`() {
        assertEquals(3_594_000L, speechEnd(listOf(lines(3_550_000, 3_582_000, 3_584_000, 3_586_000)), length))
    }

    @Test fun `entre deux pistes, la première qui finit, sauf si elle est incomplète`() {
        assertEquals(3_526_000L, speechEnd(listOf(lines(3_540_000, 3_662_000), lines(3_518_000)), length))
        assertEquals(3_548_000L, speechEnd(listOf(lines(3_540_000), lines(3_000_000)), length))
    }

    @Test fun `sans sous-titres complets, on n'estime rien`() {
        assertNull(speechEnd(emptyList(), length))
        assertNull(speechEnd(listOf(SubtitleTimes(true, lines(3_540_000).starts)), length))
        assertNull(speechEnd(listOf(SubtitleTimes(false, listOf(3_540_000))), length))
        assertNull("trop tôt pour être la fin", speechEnd(listOf(lines(2_000_000)), length))
        assertNull("trop tard pour servir", speechEnd(listOf(lines(3_680_000)), length))
    }

    @Test fun `un chapitre nommé donne le générique`() {
        fun item(vararg chapters: PlexChapter) = PlexItem(ratingKey = "1", chapters = chapters.toList())
        assertEquals(3_600_000L, item(PlexChapter("Générique de fin", 3_600_000, 3_689_000)).finalCreditsStart(length))
        assertEquals(3_600_000L, item(PlexChapter("End Credits", 3_600_000, 3_689_000)).finalCreditsStart(length))
        assertNull(item(PlexChapter("Générique", 60_000, 120_000), PlexChapter("Chapitre 6", 3_600_000, 3_689_000)).finalCreditsStart(length))
    }
}
