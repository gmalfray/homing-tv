package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.IntroDb
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.skippableAt
import io.github.gmalfray.homing.data.playback.withMarkers
import io.github.gmalfray.homing.data.plex.PlexChapter
import io.github.gmalfray.homing.data.plex.PlexGuid
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class IntroDbTest {
    private val length = 3_000_000L
    private val show = PlexItem(ratingKey = "1", type = "show", guids = listOf(PlexGuid("imdb://tt0944947"), PlexGuid("tmdb://1399"), PlexGuid("tvdb://121361")))
    private val episode = PlexItem(ratingKey = "2", type = "episode", index = 1, parentIndex = 6, duration = length, guids = listOf(PlexGuid("tvdb://5469015")))
    private val answer = """{"tvdb_id":121361,"group_duration_ms":2998000,"intro":[{"start_ms":null,"end_ms":113326}],"credits":[{"start_ms":2919495,"end_ms":null}]}"""

    private suspend fun ask(response: MockResponse, show: PlexItem = this.show, durationMs: Long = length): Pair<List<PlexMarker>, String?> =
        MockWebServer().use { server ->
            server.enqueue(response)
            val found = IntroDb(OkHttpClient(), server.url("/v4").toString()).markers(episode, show, durationMs)
            found to if (server.requestCount == 0) null else server.takeRequest().path
        }

    @Test fun `génériques de début et de fin`() = runTest {
        val (found, path) = ask(MockResponse().setBody(answer))
        assertEquals("/v4/media?tvdb_id=121361&tvdb_episode_id=5469015&season=6&episode=1&duration_ms=3000000", path)
        val full = episode.withMarkers(found, length)
        assertEquals(113_326L, full.skippableAt(0, length)?.end)
        assertEquals(2_919_495L, full.finalCreditsStart(length))
    }

    @Test fun `par TMDb quand la série n'a pas de numéro TheTVDB`() = runTest {
        val (_, path) = ask(MockResponse().setBody(answer), show.copy(guids = show.guids.take(2)))
        assertEquals("/v4/media?tmdb_id=1399&season=6&episode=1&duration_ms=3000000", path)
    }

    @Test fun `rien n'est demandé pour une série que Plex n'a pas reconnue`() = runTest {
        assertNull(ask(MockResponse(), show.copy(guids = emptyList())).second)
    }

    @Test fun `un autre montage est ignoré`() = runTest {
        assertEquals(emptyList<PlexMarker>(), ask(MockResponse().setBody(answer), durationMs = 2_880_000).first)
    }

    @Test fun `un montage plus long est ignoré même quand la base ne donne pas sa durée`() = runTest {
        val undated = answer.replace(""""group_duration_ms":2998000,""", "")
        assertEquals(2, ask(MockResponse().setBody(undated)).first.size)
        assertEquals(emptyList<PlexMarker>(), ask(MockResponse().setBody(undated), durationMs = 600_000).first)
    }

    @Test fun `épisode inconnu`() = runTest {
        assertEquals(emptyList<PlexMarker>(), ask(MockResponse().setResponseCode(404).setBody("{}")).first)
    }

    @Test fun `ce que donnent Plex et le fichier passe avant`() {
        val known = episode.copy(markers = listOf(PlexMarker("intro", 5_000, 60_000)), chapters = listOf(PlexChapter("Générique", 2_900_000, length)))
        assertSame(known, known.withMarkers(listOf(PlexMarker("intro", 0, 113_326), PlexMarker("credits", 2_919_495, length)), length))
    }
}
