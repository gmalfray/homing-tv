package io.github.gmalfray.homing.data.search

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.ui.normalizeTitle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

private val Context.searchHistoryStore by preferencesDataStore(name = "homing_search_history")
private val QUERIES = stringPreferencesKey("queries")

/** Recherches récentes de cet appareil, la dernière en tête. Partagées par l'app et le launcher. */
class SearchHistoryStore(private val context: Context) {

    val flow: Flow<List<String>> = context.searchHistoryStore.data.map { decode(it[QUERIES]) }

    suspend fun add(query: String) {
        context.searchHistoryStore.edit { it[QUERIES] = AppJson.encodeToString(withRecentSearch(decode(it[QUERIES]), query)) }
    }

    suspend fun clear() {
        context.searchHistoryStore.edit { it.remove(QUERIES) }
    }

    private fun decode(raw: String?): List<String> =
        raw?.let { runCatching { AppJson.decodeFromString<List<String>>(it) }.getOrNull() } ?: emptyList()
}

/**
 * Place [query] en tête de [history]. Une recherche déjà présente (aux accents et majuscules près)
 * remonte au lieu d'apparaître deux fois ; les plus anciennes au-delà de [RECENT_SEARCHES] tombent.
 */
fun withRecentSearch(history: List<String>, query: String): List<String> {
    val wanted = query.trim()
    if (wanted.length < 2) return history
    return (listOf(wanted) + history.filterNot { it.equals(wanted, ignoreCase = true) || sameTitle(it, wanted) }).take(RECENT_SEARCHES)
}

private fun sameTitle(a: String, b: String) = normalizeTitle(a).let { it.isNotEmpty() && it == normalizeTitle(b) }

const val RECENT_SEARCHES = 10
