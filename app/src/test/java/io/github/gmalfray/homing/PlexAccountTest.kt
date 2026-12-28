package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.plex.PlexAuth
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class PlexAccountTest {
    @Test
    fun `le compte Plex est lu avec son pseudo et son avatar`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"id":42,"uuid":"abc","username":"alice","title":"Alice","thumb":"https://plex/av.png","email":"x@y.z"}""",
                ),
            )
            val auth = PlexAuth(OkHttpClient(), baseUrl = server.url("/").toString().trimEnd('/'))
            val user = auth.account("token", "client-1")
            assertEquals(42L, user.id)
            assertEquals("Alice", user.displayName)
            assertEquals("https://plex/av.png", user.thumb)

            val request = server.takeRequest()
            assertEquals("/api/v2/user", request.path)
            assertEquals("token", request.getHeader("X-Plex-Token"))
        }
    }
}
