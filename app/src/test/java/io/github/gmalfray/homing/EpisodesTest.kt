package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.downloadsOf
import io.github.gmalfray.homing.data.tracking.allEpisodeKeys
import io.github.gmalfray.homing.data.tracking.bestFrenchRelease
import io.github.gmalfray.homing.data.tracking.episodeKey
import io.github.gmalfray.homing.data.tracking.isFrenchDub
import io.github.gmalfray.homing.data.tracking.missingSeasonEpisodes
import io.github.gmalfray.homing.data.tracking.contentLabel
import io.github.gmalfray.homing.data.tracking.newEpisodes
import io.github.gmalfray.homing.data.tracking.showReleases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodesTest {
    private fun rel(title: String, seeders: Int = 1) =
        Release(title, "https://x/${title.hashCode()}", 1L, seeders, 0, 5000, null, false)

    @Test
    fun `reconnait SxxEyy sous ses formes courantes`() {
        assertEquals("S01E04", episodeKey("La.Serie.S01E04.FRENCH.1080p.WEB"))
        assertEquals("S01E04", episodeKey("La Serie S1E4 MULTi"))
        assertEquals("S12E134", episodeKey("Truc.S12E134.VOSTFR"))
    }

    @Test
    fun `ignore ce qui n'est pas un episode numerote`() {
        assertNull(episodeKey("Un.Film.2020.1080p.MULTi"))
        assertNull(episodeKey("La.Serie.S01.COMPLETE.FRENCH"))
        // Une résolution ne doit pas passer pour un numéro d'épisode.
        assertNull(episodeKey("La.Serie.Integrale.1920x1080.x265"))
    }

    @Test
    fun `accepte le doublage francais et le multi`() {
        assertTrue(isFrenchDub("Serie.S01E01.FRENCH.1080p"))
        assertTrue(isFrenchDub("Serie.S01E01.TRUEFRENCH.WEB"))
        assertTrue(isFrenchDub("Serie.S01E01.MULTi.1080p"))
        assertTrue(isFrenchDub("Serie.S01E01.MULTI.VFF.x264"))
    }

    @Test
    fun `refuse le quebecois, la vostfr et le sous-titre seul`() {
        assertFalse(isFrenchDub("Serie.S01E01.VFQ.1080p"))
        // Un MULTi uniquement québécois est écarté lui aussi.
        assertFalse(isFrenchDub("Serie.S01E01.MULTI.VFQ.1080p"))
        assertFalse(isFrenchDub("Serie.S01E01.VOSTFR.1080p"))
        assertFalse(isFrenchDub("Serie.S01E01.SUBFRENCH.1080p"))
        assertFalse(isFrenchDub("Serie.S01E01.ENGLISH.1080p"))
    }

    @Test
    fun `la meilleure version francaise est celle qui a le plus de sources`() {
        val best = bestFrenchRelease(
            listOf(
                rel("Serie.S01E02.ENGLISH.1080p", seeders = 500),
                rel("Serie.S01E02.FRENCH.720p", seeders = 12),
                rel("Serie.S01E02.MULTi.1080p", seeders = 48),
            ),
        )
        assertEquals("Serie.S01E02.MULTi.1080p", best?.title)
    }

    @Test
    fun `aucune version francaise disponible`() {
        assertNull(bestFrenchRelease(listOf(rel("Serie.S01E05.VOSTFR"), rel("Serie.S01E05.ENGLISH"))))
    }

    @Test
    fun `les nouveaux episodes excluent ceux deja connus`() {
        val releases = listOf(
            rel("Serie.S01E01.FRENCH.1080p"),
            rel("Serie.S01E02.MULTi.1080p", seeders = 30),
            rel("Serie.S01E02.FRENCH.720p", seeders = 5),
            rel("Serie.S01E03.VOSTFR.1080p"),
            rel("Serie.S01.COMPLETE.FRENCH"),
        )
        val result = newEpisodes(releases, known = setOf("S01E01"))
        // S01E01 connu → absent ; S01E02 nouvel épisode avec sa meilleure VF ; S01E03 nouveau mais pas de VF.
        assertEquals(setOf("S01E02", "S01E03"), result.keys)
        assertEquals("Serie.S01E02.MULTi.1080p", result["S01E02"]?.title)
        assertNull(result["S01E03"])
    }

    @Test
    fun `la ligne de base reprend tous les episodes trouves`() {
        val keys = allEpisodeKeys(listOf(rel("S.S02E01.ENGLISH"), rel("S.S02E01.FRENCH"), rel("S.S02E02.VOSTFR"), rel("S.pack.S02")))
        assertEquals(setOf("S02E01", "S02E02"), keys)
    }

    @Test
    fun `episodes manquants d'une saison, possedes exclus, VF d'abord`() {
        val releases = listOf(
            rel("Serie.S01E01.FRENCH.1080p"),
            rel("Serie.S01E03.MULTi.1080p", seeders = 40),
            rel("Serie.S01E03.ENGLISH.2160p", seeders = 900),
            rel("Serie.S01E04.VOSTFR.1080p", seeders = 5),
            rel("Serie.S02E01.FRENCH.1080p"),
        )
        // On possède E01 et E02 de la saison 1.
        val result = missingSeasonEpisodes(season = 1, ownedEpisodes = setOf(1, 2), releases = releases)
        // E03 (nouveau, VF préférée à l'anglais mieux seedé) puis E04 (pas de VF → repli meilleur seeders).
        assertEquals(listOf(3, 4), result.map { it.first })
        assertEquals("Serie.S01E03.MULTi.1080p", result[0].second.title)
        assertEquals("Serie.S01E04.VOSTFR.1080p", result[1].second.title)
    }

    @Test
    fun `une saison complete ne propose rien et ignore les autres saisons`() {
        val releases = listOf(
            rel("Serie.S01E01.FRENCH.1080p"),
            rel("Serie.S01E02.FRENCH.1080p"),
            rel("Serie.S02E01.FRENCH.1080p"),
        )
        assertTrue(missingSeasonEpisodes(season = 1, ownedEpisodes = setOf(1, 2), releases = releases).isEmpty())
    }

    @Test
    fun `le suivi ecarte les episodes d'une serie au nom proche`() {
        fun release(title: String, tmdb: String?) = Release(title, "https://x/$title", 1L, 5, 0, 5000, null, false, tmdbId = tmdb)
        val found = listOf(
            release("Dexter.S01E09.FRENCH.1080p", "10"),
            release("Dexter.Resurrection.S01E09.FRENCH.1080p", "20"),
            release("Dexter.New.Blood.S01E10.FRENCH.1080p", null),
            release("Dexter.S01E11.FRENCH.1080p", null),
        )
        val expected = listOf("Dexter.S01E09.FRENCH.1080p", "Dexter.S01E11.FRENCH.1080p")
        assertEquals(expected, showReleases(found, 10, "tmdb:10", "Dexter").map { it.title })
        // Suivi enregistré sans identifiant à part : il est dans la clé.
        assertEquals(expected, showReleases(found, null, "tmdb:10", "Dexter").map { it.title })
    }

    @Test
    fun `dit ce que contient une release de serie`() {
        val labels = mapOf(
            "Tulsa.King.S03E04.MULTI.1080p.WEB" to "Saison 3 · Épisode 4",
            "Tulsa.King.S03E04-720p.FRENCH" to "Saison 3 · Épisode 4",
            "Tulsa.King.S03E01-E08.FRENCH.1080p" to "Saison 3 · Épisodes 1 à 8",
            "Tulsa.King.S03E01E02.FRENCH.1080p" to "Saison 3 · Épisodes 1 à 2",
            "Tulsa.King.S03.MULTI.1080p.x265-10bit" to "Saison 3",
            "Tulsa King Saison 2 FRENCH" to "Saison 2",
            "Tulsa.King.S01-S03.MULTI.1080p" to "Saisons 1 à 3",
            "Tulsa.King.INTEGRALE.MULTI.1080p" to "Intégrale",
            "Tulsa.King.MULTI.1080p.WEB.H264" to null,
        )
        assertEquals(labels, labels.keys.associateWith { contentLabel(it) })
    }

    @Test
    fun `seuls les torrents de la serie cachent ses episodes manquants`() {
        fun torrent(name: String) = Torrent(name, name, 40f, "Downloading", 0L, 0L, 0L, 0L, 0L, 0, 0, 0, 0, 0f, "", 1.0)
        fun release(title: String) = Release(title, "https://x/$title", 1L, 5, 0, 5000, null, false)
        val torrents = listOf(torrent("Silo.S03E01.MULTI.1080p"), torrent("Shrinking.S03E02.MULTI.1080p"), torrent("Frisco.King.S01E03.MULTI.1080p"))
        assertEquals(listOf("Shrinking.S03E02.MULTI.1080p"), downloadsOf(torrents, listOf("Shrinking"), emptyList()).map { it.name })
        // « NOLA King » dans Plex, « Frisco King » chez l'indexeur.
        assertEquals(
            listOf("Frisco.King.S01E03.MULTI.1080p"),
            downloadsOf(torrents, listOf("NOLA King"), listOf(release("Frisco.King.S01E02.MULTI.1080p"))).map { it.name },
        )
    }
}
