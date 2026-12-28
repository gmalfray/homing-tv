package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.deluge.AlreadyInDelugeException
import io.github.gmalfray.homing.data.deluge.DelugeClient
import io.github.gmalfray.homing.data.deluge.DelugeException
import java.util.Base64
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DelugeClientTest {
    private fun result(json: String) = MockResponse().setBody("""{"result":$json,"error":null,"id":1}""")
    private fun RecordedRequest.rpc(): JsonObject = Json.parseToJsonElement(body.readUtf8()).jsonObject
    private fun JsonObject.method() = this["method"]!!.jsonPrimitive.content

    private fun client(server: MockWebServer, password: String = "pw") =
        DelugeClient(OkHttpClient()) { AppSettings(delugeUrl = server.url("/deluge").toString(), delugePassword = password) }

    @Test
    fun `ajoute un torrent apres ouverture de session`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("true").addHeader("Set-Cookie", "_session_id=abc; Path=/"))
            server.enqueue(result("true"))
            server.enqueue(result("\"0123abcd\""))
            val bytes = "d4:infod4:name1:xee".toByteArray()

            val id = client(server).addTorrent("film.torrent", bytes, "/data/films")
            assertEquals("0123abcd", id)

            val login = server.takeRequest()
            assertEquals("/deluge/json", login.path)
            val loginRpc = login.rpc()
            assertEquals("auth.login", loginRpc.method())
            assertEquals("pw", loginRpc["params"]!!.jsonArray[0].jsonPrimitive.content)
            assertEquals("web.connected", server.takeRequest().rpc().method())

            val add = server.takeRequest()
            // Le cookie de session posé à la connexion accompagne les appels suivants.
            assertEquals("_session_id=abc", add.getHeader("Cookie"))
            val addRpc = add.rpc()
            assertEquals("core.add_torrent_file", addRpc.method())
            val params = addRpc["params"]!!.jsonArray
            assertEquals("film.torrent", params[0].jsonPrimitive.content)
            assertTrue(bytes.contentEquals(Base64.getDecoder().decode(params[1].jsonPrimitive.content)))
            assertEquals("/data/films", params[2].jsonObject["download_location"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `sans dossier defini aucune destination n'est imposee`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("true"))
            server.enqueue(result("true"))
            server.enqueue(result("\"id\""))
            client(server).addTorrent("a.torrent", byteArrayOf(1), null)
            server.takeRequest(); server.takeRequest()
            assertTrue(server.takeRequest().rpc()["params"]!!.jsonArray[2].jsonObject.isEmpty())
        }
    }

    /** Refus de l'interface web de Deluge 2, tel qu'elle l'écrit. */
    private fun refused(error: String) = MockResponse().setBody(
        """{"result":null,"error":{"message":"Failure: [Failure instance: Traceback (failure with no frames): <class 'deluge.error.AddTorrentError'>: $error\n]","code":4},"id":3}""",
    )

    private suspend fun addRefused(error: String): Throwable? = MockWebServer().use { server ->
        server.enqueue(result("true"))
        server.enqueue(result("true"))
        server.enqueue(refused(error))
        runCatching { client(server).addTorrent("a.torrent", byteArrayOf(1), null) }.exceptionOrNull()
    }

    @Test
    fun `un torrent deja present est reconnu avec son identifiant`() = runTest {
        val e = addRefused("Torrent already in session (0123abcd).")
        assertEquals("0123abcd", (e as AlreadyInDelugeException).id)
        assertEquals("Ce torrent est déjà dans Deluge.", e.message)
        assertTrue(addRefused("Torrent already being added (0123abcd).") is AlreadyInDelugeException)
    }

    @Test
    fun `un autre refus de Deluge garde sa raison sans la trace`() = runTest {
        val e = addRefused("Unable to add torrent to session: disk full")
        assertTrue(e is DelugeException && e !is AlreadyInDelugeException)
        assertEquals("Deluge a refusé la demande : Unable to add torrent to session: disk full", e?.message)
    }

    @Test
    fun `un mot de passe refuse est signale`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("false"))
            val e = runCatching { client(server).torrents() }.exceptionOrNull()
            assertTrue(e is DelugeException)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `le test de connexion rend la version de Deluge 2`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("true"))
            server.enqueue(result("true"))
            server.enqueue(result("\"2.1.1\""))
            assertEquals("2.1.1", client(server).test())
            repeat(2) { server.takeRequest() }
            assertEquals("daemon.get_version", server.takeRequest().rpc().method())
        }
    }

    @Test
    fun `le test de connexion passe par l'ancien appel avec Deluge 1_3`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("true"))
            server.enqueue(result("true"))
            server.enqueue(MockResponse().setBody("""{"result":null,"error":{"message":"Unknown method","code":2},"id":3}"""))
            server.enqueue(result("\"1.3.15\""))
            assertEquals("1.3.15", client(server).test())
            repeat(3) { server.takeRequest() }
            assertEquals("daemon.info", server.takeRequest().rpc().method())
        }
    }

    @Test
    fun `branche l'interface web sur le demon si elle ne l'est pas`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("true"))
            server.enqueue(result("false"))
            server.enqueue(result("""[["host-1","127.0.0.1",58846,"localclient"]]"""))
            server.enqueue(result("null"))
            server.enqueue(result("{}"))
            assertTrue(client(server).torrents().isEmpty())
            repeat(3) { server.takeRequest() }
            val connect = server.takeRequest().rpc()
            assertEquals("web.connect", connect.method())
            assertEquals("host-1", connect["params"]!!.jsonArray[0].jsonPrimitive.content)
        }
    }

    @Test
    fun `rouvre la session quand elle a expire`() = runTest {
        MockWebServer().use { server ->
            val deluge = client(server)
            server.enqueue(result("true"))
            server.enqueue(result("true"))
            server.enqueue(result("{}"))
            deluge.torrents()
            server.enqueue(MockResponse().setBody("""{"result":null,"error":{"message":"Not authenticated","code":1},"id":4}"""))
            server.enqueue(result("true"))
            server.enqueue(result("true"))
            server.enqueue(result("""{"h1":{"name":"Film","progress":42.5,"state":"Downloading","download_payload_rate":1048576,"eta":600,"total_size":5000,"time_added":10.0},
                "h2":{"name":"Serie","progress":100.0,"state":"Seeding","download_payload_rate":0,"eta":0,"total_size":9000,"time_added":20.0}}"""))
            val torrents = deluge.torrents()
            assertEquals(7, server.requestCount)
            // Le plus récemment ajouté vient en premier.
            assertEquals(listOf("h2", "h1"), torrents.map { it.id })
            assertTrue(torrents[0].isComplete)
            assertEquals(42.5f, torrents[1].progress)
            assertEquals(1048576L, torrents[1].downloadRate)
            assertEquals(600L, torrents[1].etaSeconds)
        }
    }

    @Test
    fun `les identifiants de l'URL servent a l'authentification du reverse proxy`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(result("false"))
            val url = server.url("/").newBuilder().username("bob").password("s3cret").build().toString()
            val deluge = DelugeClient(OkHttpClient()) { AppSettings(delugeUrl = url.trimEnd('/'), delugePassword = "pw") }
            runCatching { deluge.torrents() }
            val request = server.takeRequest()
            assertEquals("Basic " + Base64.getEncoder().encodeToString("bob:s3cret".toByteArray()), request.getHeader("Authorization"))
            assertEquals("/json", request.path)
        }
    }
}
