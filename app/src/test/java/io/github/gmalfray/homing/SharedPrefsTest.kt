package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HomeRowPrefs
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.afterSync
import io.github.gmalfray.homing.data.joinSharedPrefs
import io.github.gmalfray.homing.data.mergePrefs
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.prefsChanged
import io.github.gmalfray.homing.data.sharedPrefs
import io.github.gmalfray.homing.data.tracking.TrackingApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SharedPrefsTest {
    private val empty = JsonObject(emptyMap())
    private val tv = AppSettings(plexAccountId = "42", plexAccountToken = "jeton", plexServerName = "Salon", plexServerUrl = "https://s", plexServerToken = "t")

    private fun base(s: AppSettings) = s.prefsBase.substringAfter('|', "").ifBlank { null }?.let { AppJson.decodeFromString<JsonObject>(it) } ?: empty

    /** Un accord complet entre une télé et le service : les réglages de la télé, puis ce que garde le service. */
    private fun sync(s: AppSettings, remote: JsonObject): Pair<AppSettings, JsonObject> {
        val local = sharedPrefs(s)
        val merged = mergePrefs(base(s), local, remote)
        return afterSync(s, local, merged) to merged
    }

    @Test
    fun `un changement suit sur l'autre tele`() {
        val rows = HomeRowPrefs(order = listOf("lib:2", "live"), hidden = listOf("trending"), noTrailer = listOf("live"))
        var (a, cloud) = sync(tv.copy(launcherRows = rows, themes = setOf(16, 28), weatherCity = "Lyon"), empty)
        var b = sync(tv, cloud).also { cloud = it.second }.first
        assertEquals(rows, b.launcherRows)
        assertEquals(setOf(16, 28), b.themes)
        assertEquals("Lyon", b.weatherCity)
        assertFalse(prefsChanged(a) || prefsChanged(b))

        b = b.copy(subtitleMode = SubtitleMode.entries.last(), launcherRows = null)
        assertTrue(prefsChanged(b))
        sync(b, cloud).let { b = it.first; cloud = it.second }
        a = sync(a, cloud).first
        assertEquals(SubtitleMode.entries.last(), a.subtitleMode)
        assertNull(a.launcherRows)
    }

    @Test
    fun `deux teles changent chacune une preference sans effacer l'autre`() {
        var (a, cloud) = sync(tv, empty)
        var b = sync(tv, cloud).first
        a = a.copy(weatherCity = "Lyon")
        b = b.copy(themes = setOf(35))
        cloud = sync(a, cloud).second
        sync(b, cloud).let { b = it.first; cloud = it.second }
        a = sync(a, cloud).first
        assertEquals("Lyon" to setOf(35), b.weatherCity to b.themes)
        assertEquals("Lyon" to setOf(35), a.weatherCity to a.themes)
    }

    @Test
    fun `une tele neuve n'efface rien, meme arrivee la premiere`() {
        val (_, cloud) = sync(tv, empty)
        val (old, after) = sync(tv.copy(weatherCity = "Lyon", frenchAudio = false), cloud)
        assertEquals("Lyon", old.weatherCity)
        assertFalse(sync(tv, after).first.frenchAudio)
        // Déjà réglée ailleurs : la valeur commune l'emporte à la première rencontre.
        assertEquals("Lyon", sync(tv.copy(weatherCity = "Nice"), after).first.weatherCity)
    }

    @Test
    fun `une tele qui rejoint le partage prend tout`() {
        val (_, cloud) = sync(tv, empty)
        val alone = tv.copy(prefsShared = false, weatherCity = "Nice", themes = setOf(35)).joinSharedPrefs()
        val (joined, after) = sync(alone, cloud)
        assertTrue(joined.prefsShared)
        assertEquals("", joined.weatherCity)
        assertTrue(joined.themes.isEmpty())
        assertEquals(cloud, after)
    }

    @Test
    fun `les accords d'un autre compte ne comptent pas`() {
        val (a, _) = sync(tv, empty)
        assertFalse(prefsChanged(a))
        assertTrue(prefsChanged(a.copy(plexAccountId = "7")))
    }

    @Test
    fun `les rangees d'un autre serveur Plex sont ignorees, sans etre effacees`() {
        val (_, cloud) = sync(tv.copy(homeRows = HomeRowPrefs(hidden = listOf("lib:2"))), empty)
        val (other, after) = sync(tv.copy(plexServerName = "Chalet"), cloud)
        assertNull(other.homeRows)
        assertEquals(cloud, after)
        assertFalse(prefsChanged(other))
    }

    @Test
    fun `une valeur inconnue est laissee aux versions qui la comprennent`() {
        val (a, cloud) = sync(tv, empty)
        val newer = JsonObject(cloud + mapOf("subtitleMode" to JsonPrimitive("KARAOKE"), "previewDelayMs" to JsonPrimitive(42), "futur" to JsonPrimitive(1)))
        val (after, kept) = sync(a, newer)
        assertEquals(a.subtitleMode, after.subtitleMode)
        assertEquals(a.previewDelayMs, after.previewDelayMs)
        assertEquals(newer, kept)
        assertEquals(newer, sync(after, newer).second)
    }

    @Test
    fun `une preference touchee pendant l'echange est gardee, et repart ensuite`() {
        val (a, _) = sync(tv, empty)
        val sent = sharedPrefs(a)
        val merged = mergePrefs(base(a), sent, JsonObject(sent + ("weatherCity" to JsonPrimitive("Lyon")) + ("frenchAudio" to JsonPrimitive(false))))
        val after = afterSync(a.copy(weatherCity = "Nice"), sent, merged)
        assertEquals("Nice", after.weatherCity)
        assertFalse(after.frenchAudio)
        assertTrue(prefsChanged(after))
        assertEquals(JsonPrimitive("Nice"), sync(after, merged).second["weatherCity"])
    }

    @Test
    fun `rien de sensible ni de propre a la tele ne part`() {
        val secret = tv.copy(
            clientId = "SECRET", plexAccountToken = "SECRET", plexServerName = "SECRET", plexServerUrl = "SECRET", plexServerToken = "SECRET",
            indexerUrl = "SECRET", indexerApiKey = "SECRET", delugeUrl = "SECRET", delugePassword = "SECRET", moviesPath = "SECRET", showsPath = "SECRET",
            tmdbApiKey = "SECRET", plexAccountName = "SECRET", trackingUrl = "SECRET", trackingSession = "SECRET", pinnedApps = listOf("SECRET"),
            hiddenApps = setOf("SECRET"), downloaderDevice = false, homeOverride = true, matchFrameRate = false, previewSound = true, autoUpdate = false,
        )
        assertEquals(sharedPrefs(AppSettings()), sharedPrefs(secret))
        assertFalse("SECRET" in sharedPrefs(secret.copy(homeRows = HomeRowPrefs())).toString())
    }

    @Test
    fun `les preferences passent par le service par defaut, avec leur version`() = runTest {
        MockWebServer().use { server ->
            val url = server.url("/").toString().trimEnd('/')
            val s = tv.copy(trackingUrl = "https://service-personnel.test", trackingSession = "$url|plex:42|s1")
            val api = TrackingApi(OkHttpClient(), common = { it.copy(trackingUrl = url) })
            server.enqueue(MockResponse().setBody("""{"value":{"weatherCity":"Lyon"},"rev":3}"""))
            server.enqueue(MockResponse().setResponseCode(409).setBody("{}"))
            assertEquals(3, api.preferences(s).rev)
            try {
                api.savePreferences(s, JsonObject(mapOf("weatherCity" to JsonPrimitive("Nice"))), 0)
                fail("409 attendu")
            } catch (e: HttpException) {
                assertEquals(409, e.code)
            }
            assertEquals("/v2/preferences", server.takeRequest().path)
            assertEquals("""{"value":{"weatherCity":"Nice"},"rev":0}""", server.takeRequest().body.readUtf8())
        }
    }
}
