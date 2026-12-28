package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.tmdb.BrandCache
import io.github.gmalfray.homing.data.tmdb.TmdbNetwork
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrandCacheTest {
    @get:Rule val folder = TemporaryFolder()

    private val apple = TmdbNetwork(name = "Apple TV+", logoPath = "/a.png")
    private val key = "tv:254630"
    private var now = 1_000_000_000_000L

    @Test
    fun `une vignette quittee pendant la recherche ne fige pas l'absence de logo`() = runTest {
        val cache = BrandCache(folder.root, backgroundScope) { now }
        val card = launch { cache.resolve(key) { awaitCancellation() } }
        runCurrent()
        card.cancel()
        runCurrent()
        assertEquals("Apple TV+", cache.resolve(key) { apple }?.name)
    }

    @Test
    fun `une panne est retentee au bout d'une minute, pas avant`() = runTest {
        val cache = BrandCache(folder.root, backgroundScope) { now }
        assertNull(cache.resolve(key) { throw IOException("panne") })
        assertNull(cache.resolve(key) { apple })
        now += 61_000
        assertEquals("Apple TV+", cache.resolve(key) { apple }?.name)
    }

    @Test
    fun `une absence de marque est reverifiee en ligne le lendemain, une marque trouvee est gardee`() = runTest {
        val cache = BrandCache(folder.root, backgroundScope) { now }
        assertNull(cache.resolve(key) { null })
        assertNull(cache.resolve(key) { apple })
        now += 25L * 60 * 60 * 1000
        assertEquals("Apple TV+", cache.resolve(key) { fresh -> apple.takeIf { fresh } }?.name)
        now += 25L * 60 * 60 * 1000
        assertEquals("Apple TV+", cache.resolve(key) { null }?.name)
    }
}
