package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.text
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Une série suivie telle que la renvoie le service central d'état. */
@Serializable
data class RemoteShow(
    val key: String,
    val title: String,
    val tmdbId: Int? = null,
    val owner: String = "",
    val poster: String? = null,
    val thumb: String? = null,
    val baselinePending: Boolean = true,
    val known: Set<String> = emptySet(),
    val lastCheck: Long = 0,
    val lastMessage: String = "",
    val addedAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
private data class ShowsEnvelope(val shows: List<RemoteShow> = emptyList())

@Serializable
private data class ListBody(val titles: List<SharedTitle>, val pilot: Boolean, val target: String? = null)

@Serializable
private data class HiddenBody(val hidden: Boolean)

@Serializable
private data class ShowEnvelope(val show: RemoteShow? = null)

@Serializable
private data class FollowBody(
    val title: String,
    val tmdbId: Int? = null,
    val poster: String? = null,
    val thumb: String? = null,
)

@Serializable
private data class StateBody(
    val known: Set<String>? = null,
    val baselinePending: Boolean? = null,
    val lastCheck: Long? = null,
    val message: String? = null,
)

/** L'appareil qui télécharge pour un compte, tel que le renvoie le service. */
@Serializable
data class RemoteDownloader(
    val account: String = "",
    val deviceId: String = "",
    val deviceLabel: String? = null,
    val updatedAt: Long = 0,
)

@Serializable
private data class DownloaderEnvelope(val downloader: RemoteDownloader? = null)

@Serializable
private data class DownloaderBody(val deviceId: String, val deviceLabel: String? = null)

@Serializable
private data class SessionBody(val plexToken: String, val clientId: String)

@Serializable
private data class SessionReply(val account: String = "", val token: String = "")

/**
 * Client du service de suivi (Worker Cloudflare) : celui de Homing, par défaut, ou celui que l'utilisateur
 * héberge lui-même. L'adresse vient de [AppSettings.trackingService]. Le jeton
 * Plex sert une fois à prouver le compte ; le service rend alors une session signée, et ne montre que les
 * séries de ce compte. L'app n'embarque aucun secret.
 */
/** Ce que le service traduit d'un texte ; au-delà, il le coupe de toute façon. */
private const val MAX_TRANSLATED = 1600

/** Textes envoyés ensemble : le service en accepte 20, et le corps de la demande reste loin de sa limite. */
internal const val TRANSLATE_BATCH = 10

/** Le pilote des téléchargements change rarement, et seulement par un choix fait sur un appareil. */
private const val PILOT_FRESH_MS = 60_000L

class TrackingApi(
    private val http: OkHttpClient,
    /** Les mêmes réglages, tournés vers le service par défaut : là se retrouvent les appareils et les comptes. */
    private val common: (AppSettings) -> AppSettings = { it.copy(trackingUrl = "") },
    /** Garde la session d'un démarrage à l'autre. */
    private val saveSession: suspend (String) -> Unit = {},
) {
    private val jsonType = "application/json".toMediaType()
    private val login = Mutex()
    // Deux au plus : le service personnel, et celui par défaut où ses appareils se retrouvent.
    @Volatile private var sessions = emptyList<String>()

    private fun url(s: AppSettings, vararg segments: String): HttpUrl {
        val builder = s.trackingService.toHttpUrl().newBuilder().addPathSegment("v2")
        // addPathSegment encode proprement les espaces de la clé ; le Worker fait decodeURIComponent.
        segments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private inline fun <reified T> body(value: T) = AppJson.encodeToString(value).toRequestBody(jsonType)

    private fun sessionPrefix(s: AppSettings) = "${s.trackingService}|${s.trackingAccount}|"

    /** Jeton de session de ce compte sur ce service, ou null. Celle d'un autre compte ou service ne sert jamais. */
    private fun sessionFor(s: AppSettings): String? {
        val prefix = sessionPrefix(s)
        return (sessions + s.trackingSession.lines()).firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)
    }

    /** Ouvre une session, sauf si un autre appel vient de remplacer [refused]. */
    private suspend fun open(s: AppSettings, refused: String?): String = login.withLock {
        sessionFor(s)?.takeIf { it != refused }?.let { return@withLock it }
        val request = Request.Builder().url(url(s, "session")).post(body(SessionBody(s.plexAccountToken, s.clientId))).build()
        val reply = AppJson.decodeFromString<SessionReply>(http.text(request))
        if (reply.token.isBlank() || reply.account != s.trackingAccount) throw IOException("Compte Plex non reconnu par le service en ligne")
        val prefix = sessionPrefix(s)
        sessions = (listOf(prefix + reply.token) + (sessions + s.trackingSession.lines()).filter { it.isNotBlank() && !it.startsWith(prefix) })
            .distinct().take(2)
        saveSession(sessions.joinToString("\n"))
        reply.token
    }

    /** Envoie la requête avec la session. Refusée (expirée), elle est rouverte une fois. */
    private suspend fun send(s: AppSettings, request: Request.Builder): String {
        suspend fun attempt(token: String) = http.text(request.header("Authorization", "Bearer $token").build())
        val token = sessionFor(s) ?: open(s, refused = null)
        return try {
            attempt(token)
        } catch (e: HttpException) {
            if (e.code != 401) throw e
            attempt(open(s, refused = token))
        }
    }

    /** Séries suivies par ce compte. */
    suspend fun list(s: AppSettings): List<RemoteShow> =
        AppJson.decodeFromString<ShowsEnvelope>(send(s, Request.Builder().url(url(s, "shows")))).shows

    /** Suit une série, ou rafraîchit ses métadonnées. */
    suspend fun follow(s: AppSettings, show: TrackedShow): RemoteShow? {
        val payload = FollowBody(show.title, show.tmdbId, show.tmdbPoster, show.plexThumb)
        return AppJson.decodeFromString<ShowEnvelope>(send(s, Request.Builder().url(url(s, "shows", show.key)).put(body(payload)))).show
    }

    /** Met à jour l'état de téléchargement d'une série. */
    suspend fun reportState(
        s: AppSettings,
        key: String,
        known: Set<String>? = null,
        baselinePending: Boolean? = null,
        lastCheck: Long? = null,
        message: String? = null,
    ): RemoteShow? {
        val payload = StateBody(known, baselinePending, lastCheck, message)
        return AppJson.decodeFromString<ShowEnvelope>(send(s, Request.Builder().url(url(s, "shows", key, "state")).post(body(payload)))).show
    }

    /** Ne plus suivre une série. */
    suspend fun unfollow(s: AppSettings, key: String) {
        send(s, Request.Builder().url(url(s, "shows", key)).delete())
    }

    /** Appareil actuellement déclaré téléchargeur pour ce compte, ou null. */
    suspend fun downloader(s: AppSettings): RemoteDownloader? {
        val account = "${s.trackingService}|${s.trackingAccount}"
        // Les Réglages l'affichent à chaque ouverture, et l'app le lit au démarrage : une réponse récente suffit.
        pilot?.takeIf { it.first == account && System.currentTimeMillis() - it.second < PILOT_FRESH_MS }?.let { return it.third }
        return AppJson.decodeFromString<DownloaderEnvelope>(send(s, Request.Builder().url(url(s, "downloader")))).downloader
            .also { pilot = Triple(account, System.currentTimeMillis(), it) }
    }

    /** Dernier pilote lu, pour quel compte et quand. Oublié dès que cet appareil en change. */
    @Volatile private var pilot: Triple<String, Long, RemoteDownloader?>? = null

    /** Déclare cet appareil comme téléchargeur du compte (le dernier arrivé l'emporte). */
    suspend fun registerDownloader(s: AppSettings, deviceId: String, deviceLabel: String?): RemoteDownloader? {
        pilot = null
        return AppJson.decodeFromString<DownloaderEnvelope>(
            send(s, Request.Builder().url(url(s, "downloader")).put(body(DownloaderBody(deviceId, deviceLabel)))),
        ).downloader
    }

    /** Retire cet appareil comme téléchargeur (le service ne retire que si c'est bien lui). */
    suspend fun clearDownloader(s: AppSettings, deviceId: String) {
        pilot = null
        send(s, Request.Builder().url(url(s, "downloader")).delete(body(DownloaderBody(deviceId))))
    }

    /** Adresse du service personnel enregistrée pour ce compte sur le service par défaut, ou null. */
    suspend fun personalService(s: AppSettings): String? {
        val common = common(s)
        return AppJson.decodeFromString<ServiceBody>(send(common, Request.Builder().url(url(common, "service")))).url?.ifBlank { null }
    }

    /** Enregistre l'adresse du service personnel pour les autres appareils du compte. Vide : service par défaut. */
    suspend fun sharePersonalService(s: AppSettings) {
        val common = common(s)
        send(common, Request.Builder().url(url(common, "service")).put(body(ServiceBody(s.trackingUrl))))
    }

    /** Vrai si les listes peuvent se partager : un service par défaut, et le compte Plex qui sert de connexion. */
    fun sharingReady(s: AppSettings) = common(s).trackingReady

    private suspend fun shared(s: AppSettings, vararg segments: String, method: Request.Builder.() -> Request.Builder = { this }): String {
        val common = common(s)
        return send(common, Request.Builder().url(url(common, *segments)).method())
    }

    /** Prouve au service que ce compte a accès au serveur Plex. Comme pour la session, le jeton n'y est pas gardé. */
    suspend fun joinServer(s: AppSettings, server: String) {
        shared(s, "shared", server, "join") { post(body(SessionBody(s.plexAccountToken, s.clientId))) }
    }

    /** Listes partagées par les autres comptes de ce serveur Plex. */
    suspend fun sharedView(s: AppSettings, server: String): SharedView = AppJson.decodeFromString(shared(s, "shared", server))

    /**
     * Publie la liste du compte sur ce serveur Plex. [target] désigne le Deluge de l'appareil qui télécharge ; null
     * depuis un autre appareil, qui ne fait que la tenir à jour.
     */
    suspend fun publishList(s: AppSettings, server: String, titles: List<SharedTitle>, target: String?): SharedView =
        AppJson.decodeFromString(shared(s, "shared", server) { put(body(ListBody(titles, target != null, target))) })

    suspend fun titleTaken(s: AppSettings, server: String, key: String): Taken =
        AppJson.decodeFromString(shared(s, "shared", server, "titles", key))

    /** Préférences communes aux télés de ce compte, avec le numéro de la version lue. */
    suspend fun preferences(s: AppSettings): RemotePreferences = AppJson.decodeFromString(shared(s, "preferences"))

    /** Remplace les préférences communes, sauf si une autre télé les a changées depuis la version [rev] (erreur 409). */
    suspend fun savePreferences(s: AppSettings, value: JsonObject, rev: Int) {
        shared(s, "preferences") { put(body(RemotePreferences(value, rev))) }
    }

    suspend fun setListHidden(s: AppSettings, hidden: Boolean) {
        shared(s, "sharing") { put(body(HiddenBody(hidden))) }
    }

    /**
     * Traduit une critique TMDb en français via le service central (Workers AI), avec cache côté serveur.
     * Plafond du jour atteint : le service rend le texte d'origine.
     */
    suspend fun translate(s: AppSettings, text: String): String = translateAll(s, listOf(text)).first()

    /**
     * Plusieurs textes en une seule demande : le service les traduit en parallèle. Rendus dans le même ordre, chacun
     * dans sa langue d'origine si le service ne l'a pas traduit. Tronqués à ce que le service garde de toute façon.
     */
    suspend fun translateAll(s: AppSettings, texts: List<String>): List<String> {
        val sent = texts.map { it.take(MAX_TRANSLATED) }
        val answer = AppJson.decodeFromString<TranslateResult>(send(s, Request.Builder().url(url(s, "translate")).post(body(TranslateBody(sent)))))
            .translations
        // Rendu tel qu'envoyé (plafond du jour, panne) : le texte d'origine, entier.
        return texts.mapIndexed { i, text -> answer.getOrNull(i)?.takeUnless { it == sent[i] } ?: text }
    }
}

/** Préférences communes telles que le service les garde. [rev] vaut 0 tant qu'aucune télé n'en a envoyé. */
@Serializable
data class RemotePreferences(val value: JsonObject = JsonObject(emptyMap()), @EncodeDefault val rev: Int = 0)

@Serializable
private data class ServiceBody(val url: String? = null)

@Serializable
private data class TranslateBody(val texts: List<String>)

@Serializable
private data class TranslateResult(val translations: List<String> = emptyList())
