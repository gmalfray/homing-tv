package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.CleartextGuard
import io.github.gmalfray.homing.data.CleartextRefusedException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleartextGuardTest {
    @Test fun adressesLocalesAcceptees() {
        listOf(
            "192.168.1.20", "10.0.0.5", "172.16.3.4", "172.31.255.1", "127.0.0.1", "169.254.10.1",
            "100.101.102.103", "localhost", "mafreebox.freebox.fr", "nas.local", "seedbox.lan",
            "box.home.arpa", "seedbox", "::1", "fd12:3456::1", "fe80::1",
        ).forEach { assertTrue(it, CleartextGuard.isLocalHost(it)) }
    }

    @Test fun adressesPubliquesRefusees() {
        listOf(
            "seedbox.exemple.fr", "8.8.8.8", "172.32.0.1", "192.169.0.1", "100.128.0.1",
            "1-2-3-4.abc.plex.direct", "2001:db8::1", "local.exemple.com",
        ).forEach { assertFalse(it, CleartextGuard.isLocalHost(it)) }
    }

    @Test fun requeteLocaleEnHttpPasse() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            server.start()
            val client = OkHttpClient.Builder().addInterceptor(CleartextGuard()).build()
            val body = client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { it.body!!.string() }
            assertEquals("ok", body)
        }
    }

    @Test(expected = CleartextRefusedException::class)
    fun requetePubliqueEnHttpRefusee() {
        val client = OkHttpClient.Builder().addInterceptor(CleartextGuard()).build()
        client.newCall(Request.Builder().url("http://seedbox.exemple.fr/deluge/json").build()).execute()
    }
}
