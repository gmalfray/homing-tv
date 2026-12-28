package io.github.gmalfray.homing.data.tracking

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.gmalfray.homing.data.AppJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.trackingStore by preferencesDataStore(name = "homing_tracking")
private val SHOWS = stringPreferencesKey("shows")

/** Persiste la liste des séries suivies, sérialisée en JSON. */
class TrackingStore(private val context: Context) {

    val flow: Flow<List<TrackedShow>> = context.trackingStore.data.map { prefs ->
        decode(prefs[SHOWS])
    }

    suspend fun current(): List<TrackedShow> = flow.first()

    suspend fun isTracked(key: String): Boolean = current().any { it.key == key }

    suspend fun add(show: TrackedShow) = write { list ->
        if (list.any { it.key == show.key }) list else list + show
    }

    suspend fun remove(key: String) = write { list -> list.filterNot { it.key == key } }

    /** Remplace la série de même clé par la version transformée ; sans effet si elle n'existe plus. */
    suspend fun update(key: String, transform: (TrackedShow) -> TrackedShow) = write { list ->
        list.map { if (it.key == key) transform(it) else it }
    }

    private suspend fun write(transform: (List<TrackedShow>) -> List<TrackedShow>) {
        context.trackingStore.edit { prefs ->
            prefs[SHOWS] = AppJson.encodeToString(transform(decode(prefs[SHOWS])))
        }
    }

    private fun decode(raw: String?): List<TrackedShow> =
        raw?.let { runCatching { AppJson.decodeFromString<List<TrackedShow>>(it) }.getOrNull() } ?: emptyList()
}
