package io.github.gmalfray.homing.data.playback

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexItem
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString

private val Context.seriesTracksStore by preferencesDataStore(name = "homing_series_tracks")
private val SERIES = stringPreferencesKey("series")

/** Langue et sous-titres choisis pendant la lecture d'une série, gardés sur cet appareil. Rien n'est envoyé à Plex. */
class SeriesTracksStore(private val context: Context) {

    suspend fun get(series: String): TrackChoice = decode(context.seriesTracksStore.data.first()[SERIES])[series] ?: TrackChoice()

    suspend fun set(series: String, choice: TrackChoice) {
        context.seriesTracksStore.edit { prefs ->
            // La série touchée passe en dernier : les plus anciennes tombent au-delà de la limite.
            val kept = (decode(prefs[SERIES]) - series).entries.toList().takeLast(MAX_SERIES - 1).associate { it.toPair() }
            prefs[SERIES] = AppJson.encodeToString(kept + (series to choice))
        }
    }

    private fun decode(raw: String?): Map<String, TrackChoice> =
        raw?.let { runCatching { AppJson.decodeFromString<Map<String, TrackChoice>>(it) }.getOrNull() } ?: emptyMap()

    private companion object {
        const val MAX_SERIES = 300
    }
}

/** Série dont le choix de langue est retenu. Null pour un film. Le serveur compte : les numéros Plex lui sont propres. */
fun PlexItem.seriesKey(settings: AppSettings): String? =
    grandparentRatingKey?.takeIf { type == "episode" }?.let { "${settings.plexServerName}#$it" }
