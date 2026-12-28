package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.indexer.IndexerException
import io.github.gmalfray.homing.data.indexer.indexerFailure
import io.github.gmalfray.homing.ui.readable
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.TorznabClient
import io.github.gmalfray.homing.data.indexer.TorznabParser
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TorznabTest {
    private val feed = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
  <channel>
    <title>Indexeur</title>
    <item>
      <title>Un.Film.2024.MULTi.1080p.WEB.x264</title>
      <link>https://indexer.test/torrents/1</link>
      <pubDate>Sun, 18 Jan 2026 04:05:41 +0000</pubDate>
      <size>4294967296</size>
      <enclosure url="https://indexer.test/dl/1?apikey=k&amp;x=1" length="4294967296" type="application/x-bittorrent"/>
      <torznab:attr name="category" value="2000"/>
      <torznab:attr name="category" value="2030"/>
      <torznab:attr name="seeders" value="12"/>
      <torznab:attr name="peers" value="3"/>
      <torznab:attr name="downloadvolumefactor" value="0"/>
    </item>
    <item>
      <title>Une.Serie.S01.FRENCH.720p</title>
      <link>https://indexer.test/torrents/2</link>
      <enclosure url="https://indexer.test/dl/2" length="1000" type="application/x-bittorrent"/>
      <torznab:attr name="category" value="5000"/>
      <torznab:attr name="seeders" value="40"/>
      <torznab:attr name="downloadvolumefactor" value="1"/>
    </item>
    <item><link>https://indexer.test/torrents/3</link></item>
  </channel>
</rss>"""

    @Test
    fun `lit les champs utiles d'un flux`() {
        val releases = TorznabParser.parse(feed)
        // Le troisième élément n'a pas de titre : il est écarté.
        assertEquals(2, releases.size)
        val film = releases[0]
        assertEquals("Un.Film.2024.MULTi.1080p.WEB.x264", film.title)
        assertEquals("https://indexer.test/dl/1?apikey=k&x=1", film.downloadUrl)
        assertEquals(4294967296L, film.sizeBytes)
        assertEquals(12, film.seeders)
        assertEquals(3, film.leechers)
        assertEquals(2000, film.category)
        assertTrue(film.freeleech)
        assertFalse(film.isShow)
        val serie = releases[1]
        // Sans balise size, la taille vient de l'attribut length.
        assertEquals(1000L, serie.sizeBytes)
        assertTrue(serie.isShow)
        assertFalse(serie.freeleech)
    }

    @Test
    fun `une reponse d'erreur leve une exception avec sa description`() {
        val e = assertThrows(IndexerException::class.java) {
            TorznabParser.parse("""<?xml version="1.0"?><error code="100" description="Invalid API Key"/>""")
        }
        assertEquals("Invalid API Key", e.message)
    }

    @Test
    fun `la recherche envoie la cle et trie par nombre de sources`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(feed))
            val settings = AppSettings(indexerUrl = server.url("/").toString().trimEnd('/'), indexerApiKey = "secret")
            val releases = TorznabClient(OkHttpClient()).search(settings, "une série")
            assertEquals(listOf(40, 12), releases.map { it.seeders })
            val url = server.takeRequest().requestUrl!!
            assertEquals("/api/torznab", url.encodedPath)
            assertEquals("secret", url.queryParameter("apikey"))
            assertEquals("search", url.queryParameter("t"))
            assertEquals("une série", url.queryParameter("q"))
            assertEquals("2000,5000", url.queryParameter("cat"))
        }
    }

    @Test
    fun `une cle refusee donne un message clair`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401))
            val settings = AppSettings(indexerUrl = server.url("/").toString().trimEnd('/'), indexerApiKey = "bad")
            val e = runCatching { TorznabClient(OkHttpClient()).search(settings, "film") }.exceptionOrNull()
            assertTrue(e is IndexerException)
        }
    }

    @Test
    fun `une panne nomme l'indexeur et dit quoi faire`() {
        fun text(error: Exception, host: String = "c411.org") = indexerFailure(host, error).readable()
        assertTrue(text(UnknownHostException("c411.org")).startsWith("C411 est introuvable."))
        assertTrue(text(SocketTimeoutException()).startsWith("C411 ne répond pas"))
        assertTrue(text(SSLHandshakeException("certificat")).startsWith("C411 ne répond pas"))
        assertTrue(text(HttpException(522, "HTTP 522")).startsWith("C411 est en panne"))
        assertTrue("clé API" in text(HttpException(403, "HTTP 403")))
        assertTrue(text(SocketTimeoutException(), "192.168.0.4").startsWith("L'indexeur ne répond pas"))
        assertFalse("522" in text(HttpException(522, "HTTP 522")))
        assertTrue("le journal garde la cause", "522" in indexerFailure("c411.org", HttpException(522, "HTTP 522")).toString())
    }

    @Test
    fun `une page web n'est pas une recherche sans resultat`() = runTest {
        MockWebServer().use { server ->
            val settings = AppSettings(indexerUrl = server.url("/").toString().trimEnd('/'), indexerApiKey = "secret")
            for (page in listOf("<html><body>Domaine à vendre</body></html>", "<!DOCTYPE html><html><br></html>", "")) {
                server.enqueue(MockResponse().setBody(page))
                val e = runCatching { TorznabClient(OkHttpClient()).search(settings, "film") }.exceptionOrNull()
                assertTrue(page, e is IndexerException && "n'a pas répondu comme prévu" in e.message!!)
            }
            server.enqueue(MockResponse().setBody("<rss><channel></channel></rss>"))
            assertEquals(emptyList<Release>(), TorznabClient(OkHttpClient()).search(settings, "film"))
        }
    }

    @Test
    fun `une adresse invalide donne un message clair`() = runTest {
        val e = runCatching { TorznabClient(OkHttpClient()).search(AppSettings(indexerUrl = "c411", indexerApiKey = "k"), "film") }.exceptionOrNull()
        assertTrue(e is IndexerException)
    }

    @Test
    fun `un telechargement qui n'est pas un torrent est refuse`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<html>Connexion requise</html>"))
            server.enqueue(MockResponse().setBody(Buffer().writeUtf8("d8:announce3:urle")))
            val client = TorznabClient(OkHttpClient())
            val release = Release("x", server.url("/dl/1").toString(), 0, 0, 0, null, null, false)
            assertTrue(runCatching { client.downloadTorrent(release) }.exceptionOrNull() is IndexerException)
            assertEquals("d8:announce3:urle", String(client.downloadTorrent(release)))
        }
    }
}
