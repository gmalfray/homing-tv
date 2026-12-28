package io.github.gmalfray.homing.data.playback

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

private val Context.versionStore by preferencesDataStore(name = "homing_versions")
private val CHOSEN = stringPreferencesKey("chosen")

/** Fichier choisi quand Plex en a plusieurs pour un même titre, gardé sur cet appareil. */
class VersionStore(private val context: Context) {

    /** Identifiant du fichier choisi pour ce titre, ou null pour celui de Plex. */
    fun chosen(settings: AppSettings, ratingKey: String): Flow<Long?> =
        context.versionStore.data.map { decode(it[CHOSEN])[key(settings, ratingKey)] }.distinctUntilChanged()

    suspend fun set(settings: AppSettings, ratingKey: String, mediaId: Long) {
        val key = key(settings, ratingKey)
        context.versionStore.edit { prefs ->
            // Le titre touché passe en dernier : les plus anciens tombent au-delà de la limite.
            val kept = (decode(prefs[CHOSEN]) - key).entries.toList().takeLast(MAX_TITLES - 1).associate { it.toPair() }
            prefs[CHOSEN] = AppJson.encodeToString(kept + (key to mediaId))
        }
    }

    /** Le serveur compte : les numéros Plex lui sont propres. */
    private fun key(settings: AppSettings, ratingKey: String) = "${settings.plexServerName}#$ratingKey"

    private fun decode(raw: String?): Map<String, Long> =
        raw?.let { runCatching { AppJson.decodeFromString<Map<String, Long>>(it) }.getOrNull() } ?: emptyMap()

    private companion object {
        const val MAX_TITLES = 300
    }
}
