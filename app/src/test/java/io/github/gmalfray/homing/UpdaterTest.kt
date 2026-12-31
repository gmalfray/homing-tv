package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.update.UpdateInstaller
import io.github.gmalfray.homing.data.update.AppVersion
import io.github.gmalfray.homing.data.update.GithubAsset
import io.github.gmalfray.homing.data.update.GithubRelease
import io.github.gmalfray.homing.data.update.Updater
import io.github.gmalfray.homing.data.update.newerRelease
import io.github.gmalfray.homing.data.update.releaseNotes
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdaterTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private class FakeInstaller(val refuse: String? = null) : UpdateInstaller {
        override val fileType = ".apk"
        val installed = mutableListOf<File>()
        override fun refusal(file: File) = refuse
        override suspend fun install(file: File, onFailure: (String) -> Unit) { installed += file }
    }

    private fun newest(releases: List<GithubRelease>, current: AppVersion) = newerRelease(releases, current, ".apk")

    private fun v(name: String) = AppVersion.parse(name)!!

    private fun release(tag: String, prerelease: Boolean = "-rc" in tag, draft: Boolean = false, apk: Boolean = true) = GithubRelease(
        tag = tag, prerelease = prerelease, draft = draft,
        assets = if (apk) listOf(GithubAsset("homing.apk", 3, "", "https://example.org/$tag.apk")) else emptyList(),
    )

    private fun updater(installer: UpdateInstaller, now: () -> Long = { 0L }) =
        Updater(OkHttpClient(), tmp.root, "0.1.0-rc6", installer, server.url("/releases").toString(), now)

    @Test fun versionsAreOrdered() {
        val names = listOf("0.1.0-rc2", "0.1.0-rc10", "0.1.0", "0.1.1-rc1", "0.2.0", "1.0.0-beta1", "1.0.0-beta9", "1.0.0-beta10", "1.0.0-rc1", "1.0.0", "1.0.1-beta1")
        assertEquals(names, names.shuffled().sortedBy { v(it) })
        assertEquals(v("v0.1.0-rc7"), v("0.1.0-rc7"))
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse("0.1.0-rc6-essai"))
        assertNull(AppVersion.parse("1.0.0-beta"))
    }

    @Test fun picksTheMostRecentWhateverTheOrder() {
        val list = listOf(release("v0.1.0-rc7"), release("v0.1.0-rc10"), release("v0.1.0-rc1", prerelease = false))
        assertEquals("0.1.0-rc10", newest(list, v("0.1.0-rc6"))?.name)
        assertNull(newest(list, v("0.1.0-rc10")))
    }

    @Test fun aFinalVersionIsNotOfferedTestVersions() {
        val list = listOf(release("v0.2.0-rc1"), release("v0.1.1"))
        assertEquals("0.1.1", newest(list, v("0.1.0"))?.name)
        assertEquals("0.2.0-rc1", newest(list, v("0.1.0-rc6"))?.name)
    }

    @Test fun betasFollowTheReleaseCandidatesThenTheFinalVersion() {
        val beta10 = release("v1.0.0-beta10")
        val beta9 = release("v1.0.0-beta9")
        assertEquals("1.0.0-beta10", newest(listOf(beta9, beta10), v("0.1.0-rc35"))?.name)
        assertEquals("1.0.0-beta10", newest(listOf(beta10, beta9), v("1.0.0-beta9"))?.name)
        assertEquals("1.0.0", newest(listOf(beta10, release("v1.0.0")), v("1.0.0-beta10"))?.name)
        assertNull(newest(listOf(release("v1.0.0"), release("v1.1.0-beta1")), v("1.0.0")))
    }

    @Test fun draftsAndReleasesWithoutApkAreIgnored() {
        assertNull(newest(listOf(release("v0.1.0-rc8", draft = true), release("v0.1.0-rc7", apk = false)), v("0.1.0-rc6")))
    }

    @Test fun eachSystemGetsItsOwnFile() {
        val names = listOf("homing-windows.msi", "homing-linux.AppImage", "homing.apk")
        val full = release("v0.1.0-rc8").copy(assets = names.map { GithubAsset(it, 3, "", "https://example.org/$it") })
        // La rc9 n'a que l'APK : un ordinateur reste sur la rc8.
        val list = listOf(release("v0.1.0-rc9"), full)
        assertEquals("https://example.org/homing-windows.msi", newerRelease(list, v("0.1.0-rc6"), ".msi")?.url)
        assertEquals("https://example.org/homing-linux.AppImage", newerRelease(list, v("0.1.0-rc6"), ".AppImage")?.url)
        assertEquals("0.1.0-rc9", newest(list, v("0.1.0-rc6"))?.name)
        assertNull(newerRelease(list, v("0.1.0-rc6"), ".dmg"))
    }

    @Test fun notesKeepOnlyTheTitles() {
        val body = "## What's Changed\n* Launcher : la musique continue by @gmalfray in https://github.com/x/y/pull/43\n" +
            "* Touche Accueil by @gmalfray in https://github.com/x/y/pull/44\n\n**Full Changelog**: https://github.com/x/y"
        assertEquals(listOf("Launcher : la musique continue", "Touche Accueil"), releaseNotes(body))
    }

    @Test fun unreachableRepositoryIsSilentUnlessAsked() = runBlocking {
        repeat(2) { server.enqueue(MockResponse().setResponseCode(404)) }
        val updater = updater(FakeInstaller())
        updater.check()
        assertNull(updater.state.value.error)
        updater.check(byUser = true)
        assertNotNull(updater.state.value.error)
        assertFalse(updater.state.value.busy)
    }

    @Test fun backgroundChecksAreSpaced() = runBlocking {
        repeat(3) { server.enqueue(MockResponse().setBody("[]")) }
        var time = 0L
        val updater = updater(FakeInstaller()) { time }
        updater.check()
        updater.check()
        assertEquals(1, server.requestCount)
        updater.check(byUser = true)
        time += 61 * 60_000L
        updater.check()
        assertEquals(3, server.requestCount)
        assertTrue(updater.state.value.checked)
    }

    /** Répond à la place de GitHub : la liste des versions, puis l'APK [bytes]. */
    private fun updaterServing(installer: UpdateInstaller, digest: String, bytes: ByteArray = "apk".toByteArray()): Updater {
        server.enqueue(MockResponse().setBody("""[{"tag_name":"v0.1.0-rc7","prerelease":true,"assets":[{"name":"homing-0.1.0-rc7.apk","size":3,"digest":"$digest","browser_download_url":"https://github.com/a.apk"}]}]"""))
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        val http = OkHttpClient.Builder().addInterceptor { it.proceed(it.request().newBuilder().url(server.url("/")).build()) }.build()
        return Updater(http, tmp.root, "0.1.0-rc6", installer)
    }

    private val goodDigest = "sha256:" + MessageDigest.getInstance("SHA-256").digest("apk".toByteArray()).joinToString("") { "%02x".format(it) }

    @Test fun downloadsChecksThenInstalls() = runBlocking {
        val installer = FakeInstaller()
        val updater = updaterServing(installer, goodDigest)
        updater.check()
        updater.install()
        assertEquals(listOf("homing-0.1.0-rc7.apk"), installer.installed.map { it.name })
        assertEquals("apk", installer.installed.single().readText())
        assertTrue(updater.state.value.ready)
        assertNull(updater.state.value.error)
        // Déjà sur l'appareil : pas de second téléchargement.
        updater.install()
        assertEquals(2, server.requestCount)
    }

    @Test fun aDamagedFileIsNeverInstalled() = runBlocking {
        val installer = FakeInstaller()
        val updater = updaterServing(installer, goodDigest, "apX".toByteArray())
        updater.check()
        updater.install()
        assertTrue(installer.installed.isEmpty())
        assertNotNull(updater.state.value.error)
        assertEquals(0, tmp.root.listFiles()!!.size)
    }

    @Test fun anApkThatCannotReplaceHomingIsRefused() = runBlocking {
        val installer = FakeInstaller(refuse = "Autre signature")
        val updater = updaterServing(installer, goodDigest)
        updater.check()
        updater.install()
        assertTrue(installer.installed.isEmpty())
        assertEquals("Autre signature", updater.state.value.error)
        assertFalse(updater.state.value.ready)
    }

    @Test fun anOldDownloadIsRemovedOnceInstalled() = runBlocking {
        File(tmp.root, "homing-0.1.0-rc6.apk").writeText("vieux")
        server.enqueue(MockResponse().setBody("[]"))
        updater(FakeInstaller()).check()
        assertEquals(0, tmp.root.listFiles()!!.size)
    }
}
