package io.github.gmalfray.homing.data

import io.github.gmalfray.homing.data.indexer.RecommendLanguage
import io.github.gmalfray.homing.data.indexer.RecommendQuality
import io.github.gmalfray.homing.data.playback.SubtitleBackground
import io.github.gmalfray.homing.data.playback.SubtitleColor
import io.github.gmalfray.homing.data.playback.SubtitleFont
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.playback.SubtitleSize
import io.github.gmalfray.homing.data.tracking.TrackingApi
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull

/**
 * Une préférence commune aux télés d'un même compte Plex. [write] rend les réglages inchangés quand la valeur ne
 * veut rien dire ici : écrite par une version plus récente, ou faite pour un autre serveur Plex.
 */
private class SharedPref(
    val key: String,
    val read: (AppSettings) -> JsonElement,
    val write: (AppSettings, JsonElement) -> AppSettings,
)

private val JsonElement.primitive get() = this as? JsonPrimitive
private val JsonElement.string get() = primitive?.takeIf { it.isString }?.contentOrNull

private fun flag(key: String, get: (AppSettings) -> Boolean, set: AppSettings.(Boolean) -> AppSettings) =
    SharedPref(key, { JsonPrimitive(get(it)) }) { s, value -> value.primitive?.booleanOrNull?.let { s.set(it) } ?: s }

private fun number(key: String, allowed: List<Int>, get: (AppSettings) -> Int, set: AppSettings.(Int) -> AppSettings) =
    SharedPref(key, { JsonPrimitive(get(it)) }) { s, value -> value.primitive?.intOrNull?.takeIf { it in allowed }?.let { s.set(it) } ?: s }

private inline fun <reified T : Enum<T>> choice(key: String, crossinline get: (AppSettings) -> T, crossinline set: AppSettings.(T) -> AppSettings) =
    SharedPref(key, { JsonPrimitive(get(it).name) }) { s, value -> enumValues<T>().firstOrNull { it.name == value.string }?.let { s.set(it) } ?: s }

/** Les rangées portent les numéros des bibliothèques Plex : elles ne valent que pour les télés reliées au même serveur. */
private fun rows(key: String, get: (AppSettings) -> HomeRowPrefs?, set: AppSettings.(HomeRowPrefs?) -> AppSettings) = SharedPref(
    key,
    read = { s -> get(s)?.let { JsonObject(mapOf("server" to JsonPrimitive(serverMark(s)), "rows" to AppJson.encodeToJsonElement(it))) } ?: JsonNull },
    write = { s, value ->
        val rows = (value as? JsonObject)?.takeIf { it["server"]?.string == serverMark(s) }?.get("rows")
        when {
            value is JsonNull -> s.set(null)
            rows == null -> s
            else -> runCatching { AppJson.decodeFromJsonElement<HomeRowPrefs>(rows) }.getOrNull()?.let { s.set(it) } ?: s
        }
    },
)

/** Reconnaît un serveur Plex sans envoyer son nom. */
private fun serverMark(s: AppSettings) =
    MessageDigest.getInstance("SHA-256").digest(s.plexServerName.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

/**
 * Tout ce qui n'est pas ici reste propre à chaque télé : comptes, adresses et mots de passe, appareil qui télécharge,
 * écran d'accueil, applications, téléphones reliés, image et son.
 */
private val SHARED_PREFS = listOf(
    rows("homeRows", { it.homeRows }) { copy(homeRows = it) },
    rows("launcherRows", { it.launcherRows }) { copy(launcherRows = it) },
    SharedPref("themes", { s -> JsonArray(s.themes.sorted().map { JsonPrimitive(it) }) }) { s, value ->
        (value as? JsonArray)?.let { list -> s.copy(themes = list.mapNotNull { it.primitive?.intOrNull }.toSet()) } ?: s
    },
    SharedPref("weatherCity", { JsonPrimitive(it.weatherCity.trim()) }) { s, value -> value.string?.let { s.copy(weatherCity = it) } ?: s },
    flag("festiveDecor", { it.festiveDecor }) { copy(festiveDecor = it) },
    number("previewDelayMs", AppSettings.PREVIEW_DELAYS_MS, { it.previewDelayMs }) { copy(previewDelayMs = it) },
    number("previewPlays", AppSettings.PREVIEW_PLAYS, { it.previewPlays }) { copy(previewPlays = it) },
    flag("previewChain", { it.previewChain }) { copy(previewChain = it) },
    flag("frenchAudio", { it.frenchAudio }) { copy(frenchAudio = it) },
    choice<SubtitleMode>("subtitleMode", { it.subtitleMode }) { copy(subtitleMode = it) },
    choice<SubtitleFont>("subtitleFont", { it.subtitleLook.font }) { copy(subtitleLook = subtitleLook.copy(font = it)) },
    choice<SubtitleSize>("subtitleSize", { it.subtitleLook.size }) { copy(subtitleLook = subtitleLook.copy(size = it)) },
    choice<SubtitleColor>("subtitleColor", { it.subtitleLook.color }) { copy(subtitleLook = subtitleLook.copy(color = it)) },
    choice<SubtitleBackground>("subtitleBackground", { it.subtitleLook.background }) { copy(subtitleLook = subtitleLook.copy(background = it)) },
    flag("seekPictures", { it.seekPictures }) { copy(seekPictures = it) },
    number("stillThereHours", AppSettings.STILL_THERE_HOURS, { it.stillThereHours }) { copy(stillThereHours = it) },
    choice<RecommendLanguage>("recommendLanguage", { it.recommend.language }) { copy(recommend = recommend.copy(language = it)) },
    choice<RecommendQuality>("recommendQuality", { it.recommend.quality }) { copy(recommend = recommend.copy(quality = it)) },
    flag("recommendAvoidRemux", { it.recommend.avoidRemux }) { copy(recommend = recommend.copy(avoidRemux = it)) },
)

/** Préférences communes de cette télé, telles qu'elles s'envoient. */
internal fun sharedPrefs(s: AppSettings) = JsonObject(SHARED_PREFS.associate { it.key to it.read(s) })

private fun AppSettings.with(values: JsonObject) =
    SHARED_PREFS.fold(this) { s, pref -> values[pref.key]?.let { pref.write(s, it) } ?: s }

/**
 * Accorde préférence par préférence ce que cette télé affiche ([local]) et ce que le service garde ([remote]).
 * [base] est l'état de cette télé au dernier accord : ce qui en diffère a été changé ici, et l'emporte. Le reste vient
 * du service. Jamais accordée ([base] sans la clé) : une préférence déjà réglée ailleurs est reprise, sinon celle d'ici
 * est gardée ; une télé neuve n'efface donc jamais les réglages des autres. Les clés inconnues, écrites par une version
 * plus récente, sont conservées.
 */
internal fun mergePrefs(base: JsonObject, local: JsonObject, remote: JsonObject): JsonObject {
    val default = sharedPrefs(AppSettings())
    return JsonObject(remote + local.filter { (key, value) ->
        val there = remote[key]
        when {
            there == null -> true
            key in base -> base[key] != value
            else -> there == default[key]
        }
    })
}

/** État de cette télé au dernier accord, pour ce compte. Celui d'un autre compte ne compte pas. */
private fun base(s: AppSettings): JsonObject =
    s.prefsBase.takeIf { it.startsWith(s.trackingAccount + "|") }?.substringAfter('|')
        ?.let { runCatching { AppJson.decodeFromString<JsonObject>(it) }.getOrNull() } ?: JsonObject(emptyMap())

private fun AppSettings.withBase(values: JsonObject) = copy(prefsBase = "$trackingAccount|${AppJson.encodeToString(values)}")

/** Vrai si une préférence commune a changé sur cette télé depuis le dernier accord. */
internal fun prefsChanged(s: AppSettings) = base(s) != sharedPrefs(s)

/**
 * Réglages après l'accord. [sent] est ce que la télé affichait au début : une préférence touchée pendant l'échange est
 * laissée telle quelle, et partira au prochain.
 */
internal fun afterSync(s: AppSettings, sent: JsonObject, merged: JsonObject): AppSettings {
    val now = sharedPrefs(s)
    val touched = now.keys.filter { now[it] != sent[it] }.toSet()
    val applied = s.with(JsonObject(merged - touched))
    return applied.withBase(JsonObject(sharedPrefs(applied) + sent.filterKeys { it in touched }))
}

/** Télé qui rejoint les préférences communes : elle les prend toutes, sans imposer les siennes. */
fun AppSettings.joinSharedPrefs() = copy(prefsShared = true).run { withBase(sharedPrefs(this)) }

/** Préférences communes aux télés d'un même compte Plex, gardées par le service en ligne par défaut. */
class SharedPrefsSync(
    private val settings: SettingsStore,
    private val api: TrackingApi,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var checkedAt = 0L

    /** Compte et serveur Plex connus : les rangées de l'accueil dépendent du serveur. */
    fun ready(s: AppSettings) = s.prefsShared && s.plexReady && api.sharingReady(s)

    /** Reprend les changements faits ailleurs et envoie ceux d'ici, sauf si c'est déjà fait depuis moins de [maxAgeMs]. */
    suspend fun sync(maxAgeMs: Long = 0) = lock.withLock {
        val start = settings.current()
        if (!ready(start)) return@withLock
        if (maxAgeMs > 0 && now() - checkedAt in 0 until maxAgeMs && !prefsChanged(start)) return@withLock
        runCatching { exchange() }.onSuccess { checkedAt = now() }
            // 404 : service pas encore à jour. Il n'y a rien à signaler.
            .onFailure { if ((it as? HttpException)?.code != 404) ErrorReport.note("Préférences communes", it) }
    }

    private suspend fun exchange() {
        repeat(ATTEMPTS) { attempt ->
            val s = settings.current()
            val local = sharedPrefs(s)
            val remote = api.preferences(s)
            val merged = mergePrefs(base(s), local, remote.value)
            try {
                if (merged != remote.value) api.savePreferences(s, merged, remote.rev)
            } catch (e: HttpException) {
                // Une autre télé vient d'écrire : on repart de ce qu'elle a mis.
                if (e.code != 409 || attempt == ATTEMPTS - 1) throw e
                return@repeat
            }
            // Partage coupé ou compte changé pendant l'échange : ce résultat ne vaut plus.
            settings.update { if (it.prefsShared && it.trackingAccount == s.trackingAccount) afterSync(it, local, merged) else it }
            return
        }
    }

    private companion object {
        const val ATTEMPTS = 3
    }
}
