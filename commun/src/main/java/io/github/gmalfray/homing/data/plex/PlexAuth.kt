package io.github.gmalfray.homing.data.plex

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.text
import java.util.concurrent.TimeUnit
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

const val PLEX_PRODUCT = "Homing"

fun Request.Builder.plexHeaders(clientId: String, token: String? = null): Request.Builder = apply {
    header("Accept", "application/json")
    header("X-Plex-Client-Identifier", clientId)
    header("X-Plex-Product", PLEX_PRODUCT)
    header("X-Plex-Version", "0.1.0")
    header("X-Plex-Platform", PlexDevice.PLATFORM)
    header("X-Plex-Device", PlexDevice.DEVICE)
    header("X-Plex-Device-Name", PLEX_PRODUCT)
    if (!token.isNullOrBlank()) header("X-Plex-Token", token)
}

/** Liaison du compte par code à saisir sur plex.tv/link, puis découverte des serveurs. */
class PlexAuth(private val http: OkHttpClient, private val baseUrl: String = "https://plex.tv") {

    suspend fun createPin(clientId: String): PlexPin {
        val request = Request.Builder().url("$baseUrl/api/v2/pins")
            .post(FormBody.Builder().add("strong", "false").build())
            .plexHeaders(clientId).build()
        return AppJson.decodeFromString(http.text(request))
    }

    /** Rend le jeton du compte une fois le code validé, sinon null. */
    suspend fun pollPin(pinId: Long, clientId: String): String? {
        val request = Request.Builder().url("$baseUrl/api/v2/pins/$pinId").plexHeaders(clientId).build()
        return AppJson.decodeFromString<PlexPin>(http.text(request)).authToken?.takeIf { it.isNotBlank() }
    }

    /** Identité du compte Plex (id, pseudo, avatar) : désigne le propriétaire d'une série suivie. */
    suspend fun account(accountToken: String, clientId: String): PlexUser {
        val request = Request.Builder().url("$baseUrl/api/v2/user")
            .plexHeaders(clientId, accountToken).build()
        return AppJson.decodeFromString(http.text(request))
    }

    suspend fun servers(accountToken: String, clientId: String): List<PlexResource> {
        val request = Request.Builder()
            .url("$baseUrl/api/v2/resources?includeHttps=1&includeRelay=1")
            .plexHeaders(clientId, accountToken).build()
        return AppJson.decodeFromString<List<PlexResource>>(http.text(request))
            .filter { "server" in it.provides.split(",") && !it.accessToken.isNullOrBlank() }
    }

    /**
     * Teste les adresses annoncées par le serveur et rend la première qui répond.
     * Une seedbox est distante : on essaie l'adresse publique avant l'adresse locale, le relais en dernier.
     */
    suspend fun reachableUrl(server: PlexResource, clientId: String): String? {
        val probe = http.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build()
        val ordered = server.connections.sortedBy { if (it.relay) 2 else if (it.local) 1 else 0 }
        for (connection in ordered) {
            val request = Request.Builder().url("${connection.uri.trimEnd('/')}/identity")
                .plexHeaders(clientId, server.accessToken).build()
            if (runCatching { probe.text(request) }.isSuccess) return connection.uri.trimEnd('/')
        }
        return null
    }
}
