package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.deluge.KnownDownloads
import io.github.gmalfray.homing.data.deluge.Torrent
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KnownDownloadsTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "downloads.json")
    private fun torrent(id: String, progress: Float) =
        Torrent(id, "Serie.S01E0$id", progress, "Downloading", 0, 0, 0, 100, 50, 1, 1, 0, 0, 0f, "", 0.0)

    @Test fun `la liste survit au redemarrage de l'app`() = runBlocking {
        KnownDownloads(file).save("http://a", listOf(torrent("1", 40f)))
        assertEquals(listOf("1"), KnownDownloads(file).of("http://a").map { it.id })
    }

    @Test fun `la liste d'un autre Deluge ne compte pas`() = runBlocking {
        KnownDownloads(file).save("http://a", listOf(torrent("1", 40f)))
        assertEquals(emptyList<Torrent>(), KnownDownloads(file).of("http://b"))
    }

    @Test fun `un torrent retire disparait aussi du disque`() = runBlocking {
        val known = KnownDownloads(file)
        known.save("http://a", listOf(torrent("1", 40f), torrent("2", 10f)))
        known.save("http://a", listOf(torrent("2", 11f)))
        assertEquals(listOf("2"), KnownDownloads(file).of("http://a").map { it.id })
    }

    @Test fun `un fichier abime vaut une liste vide`() = runBlocking {
        file.writeText("{")
        assertEquals(emptyList<Torrent>(), KnownDownloads(file).of("http://a"))
    }
}
