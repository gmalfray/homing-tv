package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.DownloadIndex
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.RecommendLanguage
import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.RecommendQuality
import io.github.gmalfray.homing.data.indexer.matchingDownload
import io.github.gmalfray.homing.data.indexer.recommendedRelease
import io.github.gmalfray.homing.data.indexer.releasesAlreadySent
import io.github.gmalfray.homing.data.indexer.sentVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendTest {
    private fun rel(title: String, seeders: Int = 10) =
        Release(title, "https://x/${title.hashCode()}", 1L, seeders, 0, 2000, null, false)

    private fun tor(name: String, progress: Float = 40f, added: Double = 1.0) =
        Torrent(
            id = name,
            name = name,
            progress = progress,
            state = if (progress >= 100f) "Seeding" else "Downloading",
            downloadRate = 0L,
            uploadRate = 0L,
            etaSeconds = 0L,
            totalSize = 0L,
            downloadedBytes = 0L,
            seeds = 0,
            totalSeeds = 0,
            peers = 0,
            totalPeers = 0,
            ratio = 0f,
            trackerHost = "",
            timeAdded = added,
        )

    @Test
    fun `rien a recommander sur une liste vide`() {
        assertNull(recommendedRelease(emptyList()))
    }

    @Test
    fun `prefere une version francaise a une version originale`() {
        val vo = rel("Film.2024.1080p.WEB.H264", seeders = 200)
        val vf = rel("Film.2024.FRENCH.1080p.WEB.H264", seeders = 20)
        assertEquals(vf, recommendedRelease(listOf(vo, vf)))
    }

    @Test
    fun `privilegie le 1080p au 720p et au 4k`() {
        val p720 = rel("Film.FRENCH.720p.WEB")
        val p1080 = rel("Film.FRENCH.1080p.WEB")
        val p2160 = rel("Film.FRENCH.2160p.UHD.REMUX")
        assertEquals(p1080, recommendedRelease(listOf(p720, p2160, p1080)))
    }

    @Test
    fun `evite une capture cinema meme tres sourcee`() {
        val cam = rel("Film.2024.FRENCH.CAM.x264", seeders = 500)
        val clean = rel("Film.2024.FRENCH.1080p.WEB", seeders = 5)
        assertEquals(clean, recommendedRelease(listOf(cam, clean)))
    }

    @Test
    fun `departage par sources a qualite egale`() {
        val faible = rel("Film.FRENCH.1080p.WEB.GRP1", seeders = 3)
        val fort = rel("Film.FRENCH.1080p.WEB.GRP2", seeders = 150)
        assertEquals(fort, recommendedRelease(listOf(faible, fort)))
    }

    @Test
    fun `suit la qualite choisie, puis la plus proche quand elle manque`() {
        val p720 = rel("Film.FRENCH.720p.WEB")
        val p1080 = rel("Film.FRENCH.1080p.WEB")
        val p2160 = rel("Film.FRENCH.2160p.WEB")
        val uhd = RecommendPrefs(quality = RecommendQuality.UHD)
        val hd = RecommendPrefs(quality = RecommendQuality.HD)
        assertEquals(p2160, recommendedRelease(listOf(p720, p1080, p2160), uhd))
        assertEquals(p1080, recommendedRelease(listOf(p720, p1080), uhd))
        assertEquals(p720, recommendedRelease(listOf(p2160, p1080, p720), hd))
        assertEquals(p1080, recommendedRelease(listOf(p2160, p1080), hd))
    }

    @Test
    fun `la langue passe avant la qualite choisie`() {
        val vf720 = rel("Film.FRENCH.720p.WEB", seeders = 1)
        val vo4k = rel("Film.2160p.WEB", seeders = 200)
        assertEquals(vf720, recommendedRelease(listOf(vo4k, vf720), RecommendPrefs(quality = RecommendQuality.UHD)))
    }

    @Test
    fun `vo sous-titree d'abord, sinon un multi, sinon le reste`() {
        val prefs = RecommendPrefs(language = RecommendLanguage.SUBTITLED)
        val vostfr = rel("Film.VOSTFR.720p.WEB", seeders = 1)
        val multi = rel("Film.MULTi.1080p.WEB", seeders = 200)
        val vf = rel("Film.FRENCH.1080p.WEB", seeders = 200)
        assertEquals(vostfr, recommendedRelease(listOf(vf, multi, vostfr), prefs))
        assertEquals(multi, recommendedRelease(listOf(vf, multi), prefs))
        assertEquals(vf, recommendedRelease(listOf(vf), prefs))
    }

    @Test
    fun `sans preference de langue, seule la qualite compte`() {
        val vf720 = rel("Film.FRENCH.720p.WEB")
        val vo1080 = rel("Film.1080p.WEB")
        assertEquals(vo1080, recommendedRelease(listOf(vf720, vo1080), RecommendPrefs(language = RecommendLanguage.ANY)))
    }

    @Test
    fun `un remux n'est mis en avant que si on l'accepte`() {
        val remux = rel("Film.FRENCH.1080p.BluRay.REMUX", seeders = 60)
        val leger = rel("Film.FRENCH.1080p.BluRay", seeders = 5)
        assertEquals(leger, recommendedRelease(listOf(remux, leger)))
        assertEquals(remux, recommendedRelease(listOf(remux, leger), RecommendPrefs(avoidRemux = false)))
    }

    @Test
    fun `retrouve le torrent de la fiche par son titre`() {
        val t = tor("Les.4.Fantastiques.2015.MULTI.VFF.1080p.BluRay.x265-NOTAG")
        val autre = tor("Mon.Voisin.Totoro.1988.MULTI.VFF.1080p.BluRay")
        val match = matchingDownload(listOf(autre, t), listOf("Les 4 Fantastiques", "Fantastic Four"))
        assertEquals(t, match)
    }

    @Test
    fun `aucun torrent correspondant rend null`() {
        val autre = tor("Mon.Voisin.Totoro.1988.MULTI.VFF.1080p.BluRay")
        assertNull(matchingDownload(listOf(autre), listOf("Les 4 Fantastiques")))
    }

    @Test
    fun `un titre court ne s'associe pas a un autre film qui le contient`() {
        val bladeRunner = tor("Blade.Runner.S01.MULTi.1080p.AMZN.WEB-DL.DDP5.1.H.264", progress = 100f)
        assertNull(matchingDownload(listOf(bladeRunner), listOf("Runner")))
    }

    @Test
    fun `reconnait le titre meme avec la langue avant l'annee`() {
        val t = tor("Les.4.Fantastiques.TRUEFRENCH.2015.1080p.BluRay.x265")
        assertEquals(t, matchingDownload(listOf(t), listOf("Les 4 Fantastiques", "Fantastic Four")))
    }

    @Test
    fun `privilegie le telechargement en cours au termine`() {
        val fini = tor("Avatar.2009.MULTI.1080p.BluRay", progress = 100f, added = 5.0)
        val enCours = tor("Avatar.2009.MULTI.2160p.WEB", progress = 30f, added = 1.0)
        val match = matchingDownload(listOf(fini, enCours), listOf("Avatar"))
        assertEquals(enCours, match)
    }

    @Test
    fun `une version deja envoyee est reconnue malgre un nom de torrent different`() {
        val same = rel("Ray Gunn 2026 MULTi VFF 1080p WEB EAC3 5.1 H265-GL0P").copy(sizeBytes = 2_500_000_000)
        val sameName = rel("Ray.Gunn.2026.FRENCH.720p.WEB.H264-AAA").copy(sizeBytes = 1_000_000_000)
        val sameGroup = rel("Ray.Gunn.2026.MULTi.2160p.WEB.H265-GL0P").copy(sizeBytes = 9_000_000_000)
        val sameSize = rel("Ray.Gunn.2026.MULTi.1080p.WEB.H265-BBB").copy(sizeBytes = 2_500_000_000)
        val torrents = listOf(
            tor("Ray.Gunn.2026.MULTi.1080p.WEB.H265-GL0P.mkv", 100f).copy(totalSize = 2_499_000_000),
            tor("ray gunn 2026 french 720p web h264-aaa", 100f),
        )
        assertEquals(setOf(same, sameName), releasesAlreadySent(listOf(same, sameName, sameGroup, sameSize), torrents))
    }

    @Test
    fun `retrouve le titre au possessif colle`() {
        val t = tor("Blueys.Big.Play.2025.MULTi.VFF.2160p.WEB.H264-d4kid")
        assertEquals(t, matchingDownload(listOf(t), listOf("Bluey's Big Play"), 2025))
        assertEquals(t, DownloadIndex(listOf(t)).match(listOf("Bluey’s Big Play"), 2025))
    }

    @Test
    fun `suit un torrent connu dont le nom et l'annee different de la fiche`() {
        val t = tor("Bluey.Le.Grand.Jeu.2020.MULTi.VFF.2160p.WEB.H264-d4kid")
        val autre = tor("Ray.Gunn.2026.MULTi.1080p.WEB.H265-GL0P")
        val titles = listOf("Bluey's Big Play")
        assertNull(matchingDownload(listOf(autre, t), titles, 2025))
        assertEquals(t, matchingDownload(listOf(autre, t), titles, 2025, known = setOf(t.id)))
        val release = rel("Bluey Le Grand Jeu 2020 MULTi VFF 2160p WEB H264-d4kid")
        assertEquals(mapOf(release to setOf(t.id)), sentVersions(listOf(release), listOf(autre, t)))
    }

    @Test
    fun `un autre film du meme groupe et de meme taille n est pas la version deja envoyee`() {
        val release = rel("Demon.Slayer.Infinity.Castle.2025.MULTi.1080p.WEB.H265-GL0P").copy(sizeBytes = 2_500_000_000)
        val otherFilm = tor("Ray.Gunn.2026.MULTi.1080p.WEB.H265-GL0P", 100f).copy(totalSize = 2_499_000_000)
        val otherYear = tor("Demon.Slayer.Infinity.Castle.2020.MULTi.1080p.WEB.H265-GL0P", 100f).copy(totalSize = 2_499_000_000)
        assertTrue(releasesAlreadySent(listOf(release), listOf(otherFilm, otherYear)).isEmpty())
    }

    @Test
    fun `sans torrent aucune version n est deja envoyee`() {
        assertTrue(releasesAlreadySent(listOf(rel("Film.2026.1080p-AAA")), emptyList()).isEmpty())
    }
}
