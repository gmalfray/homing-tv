package io.github.gmalfray.homing.data.deluge

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.call
import java.io.IOException
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class Torrent(
    val id: String,
    val name: String,
    val progress: Float,
    val state: String,
    val downloadRate: Long,
    val uploadRate: Long,
    val etaSeconds: Long,
    val totalSize: Long,
    val downloadedBytes: Long,
    val seeds: Int,
    val totalSeeds: Int,
    val peers: Int,
    val totalPeers: Int,
    val ratio: Float,
    val trackerHost: String,
    val timeAdded: Double,
    /** Raison de l'état « Error », « OK » sinon. */
    val message: String = "",
    /** Dernière réponse du tracker. */
    val trackerStatus: String = "",
    /** Temps passé en marche, hors pauses. */
    val activeSeconds: Long = 0,
    /** Temps écoulé depuis les dernières données reçues, -1 si rien n'est jamais arrivé. */
    val idleSeconds: Long = -1,
    /** Dossier de téléchargement sur la seedbox. */
    val folder: String = "",
    /** Reçu en entier un jour, même si ses fichiers ont été effacés depuis. */
    val wasComplete: Boolean = false,
) {
    val isComplete get() = progress >= 100f

    /** En train de bouger : téléchargement, vérification ou déplacement des fichiers. */
    val isMoving get() = !isComplete && state in MOVING_STATES
}

private val MOVING_STATES = setOf("Downloading", "Checking", "Allocating", "Moving")

open class DelugeException(message: String) : IOException(message)

/** Deluge refuse un torrent qu'il a déjà. [id] : l'identifiant de celui en place. */
class AlreadyInDelugeException(val id: String) : DelugeException("Ce torrent est déjà dans Deluge.")

private val ALREADY_THERE = Regex("Torrent already (?:in session|being added) \\((\\w+)\\)", RegexOption.IGNORE_CASE)
private val PYTHON_FAILURE = Regex("<class '[^']+'>: (.+?)\\s*]?\\s*$", RegexOption.DOT_MATCHES_ALL)

/** Refus de Deluge en clair : son interface web le noie dans une trace Python. */
private fun refusal(message: String): DelugeException {
    ALREADY_THERE.find(message)?.let { return AlreadyInDelugeException(it.groupValues[1]) }
    val reason = PYTHON_FAILURE.find(message) ?: return DelugeException(message)
    return DelugeException("Deluge a refusé la demande : ${reason.groupValues[1]}")
}

/** Client de l'API JSON-RPC de l'interface web de Deluge (point d'entrée /json). */
class DelugeClient(baseHttp: OkHttpClient, private val settings: suspend () -> AppSettings) {

    /** Augmente à chaque ajout, pause, reprise ou retrait : l'état partagé des téléchargements se relit aussitôt. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
    private fun changed() = changes.update { it + 1 }

    private val cookies = mutableMapOf<String, List<Cookie>>()
    private val nextId = AtomicInteger(1)
    private var loggedInFor: String? = null

    private val http = baseHttp.newBuilder()
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(this@DelugeClient.cookies) { this@DelugeClient.cookies[url.host] = cookies }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                synchronized(cookies) { cookies[url.host].orEmpty() }
        })
        .build()

    private suspend fun rpc(s: AppSettings, method: String, params: JsonArray): JsonElement {
        if (!s.delugeReady) throw DelugeException("Adresse de Deluge manquante")
        val base = s.delugeUrl.toHttpUrl()
        val payload = buildJsonObject {
            put("method", method)
            put("params", params)
            put("id", nextId.getAndIncrement())
        }
        val request = Request.Builder()
            // Les identifiants éventuels de l'URL servent à l'authentification HTTP d'un reverse proxy.
            .url(base.newBuilder().username("").password("").addPathSegment("json").build())
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .apply {
                if (base.username.isNotEmpty()) header("Authorization", Credentials.basic(base.username, base.password))
            }
            .build()
        val body = http.call(request) { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "Deluge a répondu HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
        val json = runCatching { AppJson.parseToJsonElement(body).jsonObject }
            .getOrElse { throw DelugeException("Réponse inattendue : l'adresse pointe-t-elle bien vers l'interface web de Deluge ?") }
        val error = json["error"]
        if (error != null && error !is JsonNull) {
            val message = (error as? JsonObject)?.get("message")?.jsonPrimitive?.content ?: error.toString()
            throw refusal(message)
        }
        return json["result"] ?: JsonNull
    }

    private suspend fun login(s: AppSettings) {
        val ok = rpc(s, "auth.login", buildJsonArray { add(JsonPrimitive(s.delugePassword)) })
        if ((ok as? JsonPrimitive)?.booleanOrNull != true) throw DelugeException("Mot de passe Deluge refusé")
        val connected = rpc(s, "web.connected", JsonArray(emptyList()))
        if ((connected as? JsonPrimitive)?.booleanOrNull != true) {
            // L'interface web n'est pas encore reliée au démon : on la branche sur le premier hôte connu.
            val hosts = rpc(s, "web.get_hosts", JsonArray(emptyList())) as? JsonArray
            val hostId = hosts?.firstOrNull()?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
                ?: throw DelugeException("Aucun démon Deluge n'est déclaré dans l'interface web")
            rpc(s, "web.connect", buildJsonArray { add(JsonPrimitive(hostId)) })
        }
        loggedInFor = s.delugeUrl + "\n" + s.delugePassword
    }

    /** Appelle une méthode en ouvrant la session si besoin, et la rouvre une fois si elle a expiré. */
    private suspend fun authed(method: String, params: JsonArray): JsonElement {
        val s = settings()
        if (loggedInFor != s.delugeUrl + "\n" + s.delugePassword) login(s)
        return try {
            rpc(s, method, params)
        } catch (e: DelugeException) {
            if (e.message?.contains("Not authenticated", ignoreCase = true) != true) throw e
            login(s)
            rpc(s, method, params)
        }
    }

    /** Vérifie l'adresse et le mot de passe. Rend la version du démon. */
    suspend fun test(): String {
        loggedInFor = null
        val none = JsonArray(emptyList())
        val version = try {
            authed("daemon.get_version", none)
        } catch (e: DelugeException) {
            // Deluge 1.3 nomme cet appel autrement, et Deluge 2 ne connaît plus l'ancien nom.
            if (e.message?.contains("Unknown method", ignoreCase = true) != true) throw e
            authed("daemon.info", none)
        }
        return (version as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    /** Ajoute un torrent à partir de son fichier. Rend son identifiant, ou lève [AlreadyInDelugeException] s'il y est déjà. */
    suspend fun addTorrent(fileName: String, torrent: ByteArray, downloadPath: String?): String {
        val options = buildJsonObject {
            if (!downloadPath.isNullOrBlank()) put("download_location", downloadPath)
        }
        val result = authed(
            "core.add_torrent_file",
            buildJsonArray {
                add(JsonPrimitive(fileName))
                add(JsonPrimitive(Base64.getEncoder().encodeToString(torrent)))
                add(options)
            },
        )
        changed()
        return (result as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw DelugeException("Deluge n'a pas ajouté le torrent (déjà présent ?)")
    }

    suspend fun torrents(): List<Torrent> {
        val keys = listOf(
            "name", "progress", "state", "download_payload_rate", "upload_payload_rate", "eta",
            "total_size", "total_done", "num_seeds", "total_seeds", "num_peers", "total_peers",
            "ratio", "tracker_host", "time_added", "message", "tracker_status", "active_time",
            "time_since_download", "download_location", "all_time_download", "completed_time",
        )
        val result = authed(
            "core.get_torrents_status",
            buildJsonArray {
                add(JsonObject(emptyMap()))
                add(JsonArray(keys.map(::JsonPrimitive)))
            },
        ) as? JsonObject ?: return emptyList()
        fun JsonObject.num(key: String) = this[key]?.jsonPrimitive?.doubleOrNull
        return result.map { (id, value) ->
            val t = value.jsonObject
            Torrent(
                id = id,
                name = t["name"]?.jsonPrimitive?.content.orEmpty(),
                progress = t.num("progress")?.toFloat() ?: 0f,
                state = t["state"]?.jsonPrimitive?.content.orEmpty(),
                downloadRate = t.num("download_payload_rate")?.toLong() ?: 0,
                uploadRate = t.num("upload_payload_rate")?.toLong() ?: 0,
                etaSeconds = t.num("eta")?.toLong() ?: 0,
                totalSize = t["total_size"]?.jsonPrimitive?.longOrNull ?: 0,
                downloadedBytes = t["total_done"]?.jsonPrimitive?.longOrNull ?: 0,
                seeds = t.num("num_seeds")?.toInt() ?: 0,
                totalSeeds = t.num("total_seeds")?.toInt() ?: 0,
                peers = t.num("num_peers")?.toInt() ?: 0,
                totalPeers = t.num("total_peers")?.toInt() ?: 0,
                ratio = t.num("ratio")?.toFloat()?.coerceAtLeast(0f) ?: 0f,
                trackerHost = t["tracker_host"]?.jsonPrimitive?.content.orEmpty(),
                timeAdded = t.num("time_added") ?: 0.0,
                message = t["message"]?.jsonPrimitive?.content.orEmpty(),
                trackerStatus = t["tracker_status"]?.jsonPrimitive?.content.orEmpty(),
                activeSeconds = t.num("active_time")?.toLong() ?: 0,
                idleSeconds = t.num("time_since_download")?.toLong() ?: -1,
                folder = t["download_location"]?.jsonPrimitive?.content.orEmpty(),
                wasComplete = (t.num("completed_time") ?: 0.0) > 0 ||
                    (t.num("total_size") ?: 0.0).let { it > 0 && (t.num("all_time_download") ?: 0.0) >= it },
            )
        }.sortedByDescending { it.timeAdded }
    }

    /** Met en pause un torrent. */
    suspend fun pause(id: String) {
        authed("core.pause_torrent", buildJsonArray { add(buildJsonArray { add(JsonPrimitive(id)) }) })
        changed()
    }

    /** Relance un torrent en pause. */
    suspend fun resume(id: String) {
        authed("core.resume_torrent", buildJsonArray { add(buildJsonArray { add(JsonPrimitive(id)) }) })
        changed()
    }

    /** Force une revérification des données déjà téléchargées. */
    suspend fun recheck(id: String) {
        authed("core.force_recheck", buildJsonArray { add(buildJsonArray { add(JsonPrimitive(id)) }) })
        changed()
    }

    /** Retire un torrent de Deluge. [withData] efface aussi les fichiers sur la seedbox. */
    suspend fun remove(id: String, withData: Boolean) {
        authed("core.remove_torrent", buildJsonArray { add(JsonPrimitive(id)); add(JsonPrimitive(withData)) })
        changed()
    }
}
