package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.indexer.RecommendLanguage
import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.tracking.ShowProgress
import io.github.gmalfray.homing.data.tracking.recommendedForShow
import org.junit.Assert.assertEquals
import org.junit.Test

class ShowProgressTest {
    private fun release(title: String) = Release(title = title, downloadUrl = title, sizeBytes = 1, seeders = 5, leechers = 0, category = null, pubDate = null, freeleech = false)
    private fun ShowProgress.nextOf(vararg titles: String) = next(titles.map(::release)).map { it.title }

    @Test
    fun `un episode deja la n'est plus propose, le suivant l'est`() {
        val progress = ShowProgress(owned = mapOf(1 to setOf(1)), aired = mapOf(1 to setOf(1, 2, 3)))
        assertEquals(
            listOf("Serie.S01E02.FRENCH.1080p", "Serie.S01E02.MULTI.720p"),
            progress.nextOf("Serie.S01E01.FRENCH.1080p", "Serie.S01E03.FRENCH.1080p", "Serie.S01E02.FRENCH.1080p", "Serie.S01.FRENCH.1080p", "Serie.S01E02.MULTI.720p"),
        )
    }

    @Test
    fun `une serie au complet n'a rien a proposer`() {
        val full = mapOf(1 to setOf(1, 2), 8 to setOf(1, 2, 3))
        assertEquals(emptyList<String>(), ShowProgress(full, full).nextOf("Serie.S08.MULTI.2160p", "Serie.INTEGRALE.FRENCH", "Serie.S08E03.VFF", "Serie.S08E01-E03.VFF"))
    }

    @Test
    fun `une saison absente se prend d'un bloc`() {
        val progress = ShowProgress(owned = mapOf(1 to setOf(1, 2)), aired = mapOf(1 to setOf(1, 2), 2 to setOf(1, 2)))
        assertEquals(listOf("Serie.S02.FRENCH"), progress.nextOf("Serie.S01.FRENCH", "Serie.S02E01.FRENCH", "Serie.S02.FRENCH"))
    }

    @Test
    fun `sans rien dans la bibliotheque, tout reste propose`() {
        assertEquals(listOf("Serie.S01.FRENCH", "Serie.S02E01.FRENCH"), ShowProgress(emptyMap(), emptyMap()).nextOf("Serie.S01.FRENCH", "Serie.S02E01.FRENCH"))
    }

    @Test
    fun `diffusion inconnue, une saison entamee n'est pas reprise d'un bloc mais l'episode suivant reste propose`() {
        val progress = ShowProgress(owned = mapOf(1 to setOf(1)), aired = emptyMap())
        assertEquals(listOf("Serie.S01E02.FRENCH"), progress.nextOf("Serie.S01.FRENCH", "Serie.S01E02.FRENCH"))
    }

    private fun shared(title: String, seeders: Int) = release(title).copy(seeders = seeders)
    private val episodes = (1..8).map { shared("12-12-12.S01E0$it.MULTi.1080p.WEB.H264-AAA", if (it == 4) 90 else 40) }

    @Test
    fun `la saison entiere passe avant l'episode le plus partage`() {
        val season = shared("12-12-12.S01.MULTi.1080p.WEB.H264-AAA", 12)
        assertEquals(season, recommendedForShow(episodes + season, null))
        assertEquals(season, recommendedForShow(episodes + season, ShowProgress(emptyMap(), mapOf(1 to (1..8).toSet()))))
    }

    @Test
    fun `sans saison entiere, on commence par le premier episode`() {
        assertEquals(episodes[0], recommendedForShow(episodes, null))
    }

    @Test
    fun `une saison sans source ou dans une autre langue ne passe pas devant`() {
        val dead = shared("12-12-12.S01.MULTi.1080p.WEB.H264-AAA", 0)
        val original = shared("12-12-12.S01.1080p.WEB.H264-AAA", 200)
        assertEquals(episodes[0], recommendedForShow(episodes + dead + original, null))
        assertEquals(original, recommendedForShow(episodes + dead + original, null, RecommendPrefs(language = RecommendLanguage.ANY)))
        assertEquals(original, recommendedForShow(listOf(original), null))
    }

    private val aired = mapOf(1 to (1..8).toSet())
    private fun ownedUpTo(last: Int) = ShowProgress(owned = mapOf(1 to (1..last).toSet()), aired = aired)

    @Test
    fun `episodes 1 a 3 deja la, la saison entiere passe avant l'episode 4`() {
        val season = shared("12.12.12.S01.MULTi.1080p.WEB.H265-GL0P", 12)
        assertEquals(season, recommendedForShow(episodes + season, ownedUpTo(3)))
        assertEquals(season, recommendedForShow(episodes + season, ShowProgress(ownedUpTo(3).owned, emptyMap())))
        assertEquals(episodes[3], recommendedForShow(episodes, ownedUpTo(3)))
        assertEquals(episodes[3], recommendedForShow(episodes + season.copy(seeders = 0), ownedUpTo(3)))
        assertEquals(episodes[3], recommendedForShow(episodes + shared("12.12.12.S01.1080p.WEB", 200), ownedUpTo(3)))
    }

    @Test
    fun `s'il ne manque qu'un episode, on ne reprend pas la saison`() {
        val season = shared("12.12.12.S01.MULTi.1080p.WEB.H265-GL0P", 200)
        assertEquals(episodes[7], recommendedForShow(episodes + season, ownedUpTo(7)))
        assertEquals(season, recommendedForShow(listOf(season), ownedUpTo(7)))
        assertEquals(null, recommendedForShow(episodes + season, ownedUpTo(8)))
    }

    @Test
    fun `un lot dont une partie est deja la est signale`() {
        val progress = ownedUpTo(3)
        assertEquals(true, progress.hasPartOf(release("12.12.12.S01.MULTi")))
        assertEquals(true, progress.hasPartOf(release("12.12.12.S01E03-E05.MULTi")))
        assertEquals(false, progress.hasPartOf(release("12.12.12.S01E04-E05.MULTi")))
        assertEquals(false, progress.hasPartOf(release("12.12.12.S01E04.MULTi")))
    }

    @Test
    fun `plusieurs saisons, on commence par la premiere et les speciaux passent apres`() {
        val s1 = release("Serie.S01.FRENCH.1080p")
        val s2 = shared("Serie.S02.FRENCH.1080p", 200)
        val specials = shared("Serie.S00.FRENCH.1080p", 200)
        val whole = release("Serie.INTEGRALE.FRENCH.1080p")
        val s1e1 = release("Serie.S01E01.FRENCH.1080p")
        assertEquals(s1, recommendedForShow(listOf(specials, s2, whole, s1e1, s1), null))
        assertEquals(whole, recommendedForShow(listOf(specials, s2, whole, s1e1), null))
        assertEquals(s2, recommendedForShow(listOf(specials, s2), null))
    }

    @Test
    fun `serie commencee, les speciaux passent apres tout le reste`() {
        val progress = ShowProgress(owned = mapOf(1 to setOf(1, 2)), aired = mapOf(1 to setOf(1, 2), 2 to setOf(1, 2)))
        val s2 = release("Serie.S02.FRENCH.1080p")
        val special = shared("Serie.S00E10.FRENCH.1080p", 200)
        val specials = shared("Serie.S00.FRENCH.1080p", 200)
        val whole = release("Serie.INTEGRALE.FRENCH.1080p")
        assertEquals(s2, recommendedForShow(listOf(special, specials, whole, s2), progress))
        assertEquals(whole, recommendedForShow(listOf(special, specials, whole), progress))
        assertEquals(special, recommendedForShow(listOf(special), progress))
        assertEquals(null, recommendedForShow(listOf(special), progress.copy(owned = progress.owned + (0 to setOf(10)))))
    }
}
