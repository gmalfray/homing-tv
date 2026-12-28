package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.RecommendQuality
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.indexer.releasesOf
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tracking.ShowProgress
import io.github.gmalfray.homing.data.tracking.showEpisodes
import io.github.gmalfray.homing.data.tracking.showPacks
import io.github.gmalfray.homing.ui.showOffers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class ShowPacksTest {
    private fun release(title: String, seeders: Int = 5) = Release(title, title, 1L, seeders, 0, 5000, null, false)
    private fun torrent(name: String) = Torrent(name, name, 40f, "Downloading", 0L, 0L, 0L, 0L, 0L, 0, 0, 0, 0, 0f, "", 1.0)
    private fun labels(seasonCount: Int?, vararg titles: String) = showPacks(titles.map { release(it) }, seasonCount).map { it.label }

    @Test
    fun `la serie entiere d'abord, puis les groupes, puis chaque saison`() {
        assertEquals(
            listOf("Série entière", "Saisons 1 à 2", "Saison 1", "Saison 3"),
            labels(3, "Serie.S03.MULTI.1080p", "Serie.S01.FRENCH", "Serie.S01-S02.FRENCH", "Serie.INTEGRALE.MULTI.1080p", "Serie.S01.MULTI.720p"),
        )
    }

    @Test
    fun `un groupe qui couvre toutes les saisons est la serie entiere`() {
        assertEquals(listOf("Série entière"), labels(3, "Serie.S01-S03.MULTI", "Serie.INTEGRALE.FRENCH"))
        assertEquals(listOf("Saisons 1 à 3"), labels(4, "Serie.INTEGRALE.S01-S03.MULTI"))
        assertEquals(listOf("Saisons 1 à 3"), labels(null, "Serie.S01-S03.MULTI"))
    }

    @Test
    fun `les saisons en toutes lettres ou listees sont comprises`() {
        assertEquals(listOf("Saisons 1 à 3"), labels(5, "Serie Saisons 1 à 3 FRENCH", "Serie.S01.S02.S03.MULTI", "Serie.S01-S03.x265"))
        assertEquals(listOf("Saison 2"), labels(5, "Serie.Saison.2.COMPLETE.FRENCH", "Serie.S02.Saison.2.MULTI"))
    }

    @Test
    fun `la saison 0 est celle des episodes speciaux`() {
        assertEquals(listOf("Spéciaux", "Saison 1"), labels(2, "Serie.S00.MULTI", "Serie.S01.MULTI"))
        assertEquals("Spécial · Épisode 3", showEpisodes(listOf(release("Serie.S00E03.MULTI"))).single().label)
    }

    @Test
    fun `ni les episodes ni un contenu inconnu ne passent pour une saison entiere`() {
        assertEquals(emptyList<String>(), labels(2, "Serie.S01E01.FRENCH", "Serie.S01E01-E08.FRENCH", "Serie.MULTI.1080p.WEB"))
    }

    @Test
    fun `une saison en toutes lettres est bien rattachee a sa serie`() {
        val found = listOf("Serie.Saison.1.FRENCH", "Serie.Complete.MULTI.1080p", "Autre.Serie.Saison.1.FRENCH", "Serie.S02.MULTI").map { release(it) }
        val kept = releasesOf(found, null, MediaKind.TV, listOf("Serie"), null).map { it.title }
        assertEquals(listOf("Serie.Saison.1.FRENCH", "Serie.Complete.MULTI.1080p", "Serie.S02.MULTI"), kept)
        val film = Release("A.Complete.Unknown.2024.MULTI", "x", 1L, 5, 0, 2000, null, false)
        assertEquals(1, releasesOf(listOf(film), null, MediaKind.MOVIE, listOf("A Complete Unknown"), 2024).size)
    }

    @Test
    fun `ce qui est au complet disparait, ce qui est entame ou envoye est signale`() {
        val found = listOf("Serie.S01.FRENCH", "Serie.S02.FRENCH", "Serie.S03.FRENCH", "Serie.INTEGRALE.FRENCH").map { release(it) }
        val episodes = (1..3).associateWith { setOf(1, 2) }
        val progress = ShowProgress(owned = mapOf(1 to setOf(1, 2), 2 to setOf(1)), aired = episodes + (4 to emptySet()))
        val offers = showOffers(found, 4, progress, listOf(torrent("Serie.S03.MULTI.720p")))
        assertEquals(
            listOf("Série entière" to "En partie dans ta biblio", "Saison 2" to "En partie dans ta biblio", "Saison 3" to "Déjà sur la seedbox"),
            offers.all.map { it.pack.label to it.note },
        )
        // Une saison 4 annoncée, sans épisode diffusé, ne fait pas reproposer une série au complet.
        assertEquals(listOf("Saison 9"), showOffers(found + release("Serie.S09.FRENCH"), 4, ShowProgress(episodes, episodes + (4 to emptySet())), emptyList()).all.map { it.pack.label })
    }

    @Test
    fun `la meilleure version francaise represente la saison`() {
        val offers = showOffers(listOf(release("Serie.S01.VOSTFR.1080p", 90), release("Serie.S01.MULTI.1080p", 8), release("Serie.S01.MULTI.2160p.REMUX", 50)), 1, null, emptyList())
        assertEquals(listOf("Serie.S01.MULTI.1080p"), offers.all.map { it.release.title })
    }

    @Test
    fun `le reglage de la version recommandee vaut aussi pour les saisons`() {
        val found = listOf(release("Serie.S01.MULTI.1080p"), release("Serie.S01.MULTI.2160p"))
        val offers = showOffers(found, 1, null, emptyList(), RecommendPrefs(quality = RecommendQuality.UHD))
        assertEquals(listOf("Serie.S01.MULTI.2160p"), offers.all.map { it.release.title })
    }

    @Test
    fun `les episodes a l'unite sont ranges, sans ceux de la bibliotheque`() {
        val found = listOf("Serie.S02E01.MULTI", "Serie.S01E02.VOSTFR", "Serie.S01E02.FRENCH", "Serie.S01E01.FRENCH", "Serie.S01E03-E04.FRENCH", "Serie.S03E01.FRENCH").map { release(it) }
        val progress = ShowProgress(owned = mapOf(1 to setOf(1, 3)), aired = emptyMap())
        val offers = showOffers(found, 3, progress, listOf(torrent("Serie.S02E01.FRENCH"), torrent("Serie.S03.FRENCH")))
        assertEquals(
            listOf("Saison 1 · Épisode 2" to null, "Saison 1 · Épisodes 3 à 4" to null, "Saison 2 · Épisode 1" to "Déjà sur la seedbox", "Saison 3 · Épisode 1" to "Déjà sur la seedbox"),
            offers.episodes.map { it.pack.label to it.note },
        )
        assertEquals("Serie.S01E02.FRENCH", offers.episodes.first().release.title)
    }

    @Test
    fun `une premiere page pleine d'episodes ne cache pas les saisons entieres`() = runTest {
        val offsets = mutableListOf<String?>()
        withServer({ offset ->
            offsets += offset
            if (offset == null) feed((1..100).map { "Serie.S01E%03d.FRENCH".format(it) }) else feed(listOf("Serie.S01.FRENCH"))
        }) { client, settings ->
            assertEquals(listOf("Saison 1"), showPacks(client.searchShow(settings, "Serie"), 1).map { it.label })
            assertEquals(listOf(null, "100"), offsets)
        }
    }

    @Test
    fun `sans pagination ou apres un refus, on garde ce qui est lu`() = runTest {
        val page = feed((1..100).map { "Serie.S01E%03d.FRENCH".format(it) })
        var calls = 0
        withServer({ calls++; page }) { client, settings ->
            assertEquals(100, client.searchShow(settings, "Serie").size)
            assertEquals(2, calls)
        }
        withServer({ if (it == null) page else MockResponse().setResponseCode(429) }) { client, settings ->
            assertEquals(100, client.searchShow(settings, "Serie").size)
        }
    }

    private fun feed(titles: List<String>) = MockResponse().setBody(
        titles.joinToString("", "<rss><channel>", "</channel></rss>") { "<item><title>$it</title><link>https://x/$it</link><size>1</size></item>" },
    )

    private suspend fun withServer(answer: (String?) -> MockResponse, block: suspend (TorznabClient, AppSettings) -> Unit) {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request.requestUrl!!.queryParameter("offset"))
        }
        server.start()
        try {
            block(TorznabClient(OkHttpClient()), AppSettings(indexerUrl = server.url("/").toString().trimEnd('/'), indexerApiKey = "cle"))
        } finally {
            server.shutdown()
        }
    }
}
