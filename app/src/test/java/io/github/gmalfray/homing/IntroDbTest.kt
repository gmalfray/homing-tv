package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.playback.IntroDb
import io.github.gmalfray.homing.data.playback.finalCreditsStart
import io.github.gmalfray.homing.data.playback.skippableAt
import io.github.gmalfray.homing.data.playback.withMarkers
import io.github.gmalfray.homing.data.plex.PlexChapter
import io.github.gmalfray.homing.data.plex.PlexGuid
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.plex.PlexMarker
import io.github.gmalfray.homing.ui.IntroMarking
import io.github.gmalfray.homing.ui.introRefusal
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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

    private suspend fun send(response: MockResponse, show: PlexItem = this.show, episode: PlexItem = this.episode): RecordedRequest =
        MockWebServer().use { server ->
            server.enqueue(response)
            IntroDb(OkHttpClient(), server.url("/v4").toString()).submit(" ma-cle ", episode, show, PlexMarker("intro", 0, 90_000), length)
            server.takeRequest()
        }

    @Test fun `envoi d'un générique manquant avec la clé du spectateur`() = runTest {
        val sent = send(MockResponse().setBody("{}"))
        assertEquals("POST /v4/submit HTTP/1.1", sent.requestLine)
        assertEquals("Bearer ma-cle", sent.getHeader("Authorization"))
        assertEquals(
            """{"tvdb_id":121361,"tvdb_episode_id":5469015,"season":6,"episode":1,"start_ms":0,"end_ms":90000,"video_duration_ms":3000000,"type":"tv","segment":"intro"}""",
            sent.body.readUtf8(),
        )
    }

    @Test fun `sans numéro TheTVDB de l'épisode, l'envoi passe par TMDb`() = runTest {
        val body = send(MockResponse().setBody("{}"), episode = episode.copy(guids = emptyList())).body.readUtf8()
        assertEquals("""{"tmdb_id":1399,"season":6,"episode":1,""", body.substringBefore(""""start_ms""""))
    }

    @Test fun `un envoi refusé se dit`() = runTest {
        val refused = runCatching { send(MockResponse().setResponseCode(401)) }.exceptionOrNull()!!
        assertEquals("TheIntroDB refuse ta clé : vérifie-la dans les Réglages.", introRefusal(refused))
        assertEquals("TheIntroDB refuse cette clé.", introRefusal(refused, inSettings = true))
    }

    @Test fun `la clé est vérifiée sans rien publier`() = runTest {
        suspend fun check(code: Int, key: String = "cle") = MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(code))
            val result = runCatching { IntroDb(OkHttpClient(), server.url("/v4").toString()).checkKey(key) }
            result.isSuccess to if (server.requestCount == 0) null else server.takeRequest().path
        }
        assertEquals(true to "/v4/map", check(200))
        assertEquals(true to "/v4/map", check(400))
        assertEquals(false to "/v4/map", check(401))
        assertEquals(false to null, check(200, key = "clé\ncollée"))
    }

    @Test fun `début puis fin du générique`() {
        val started = IntroMarking().at(40_000)
        assertNull(started.intro)
        assertNull(started.at(42_000).intro)
        assertEquals(40_000L, started.at(42_000).startMs)
        assertNull(started.at(300_000).intro)
        val done = started.at(42_000).at(100_000)
        assertNull(done.failure)
        assertEquals(PlexMarker("intro", 40_000, 100_000), done.intro)
    }
}
