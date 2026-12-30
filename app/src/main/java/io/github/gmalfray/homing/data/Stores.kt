package io.github.gmalfray.homing.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

// Un seul accès par fichier dans tout le processus : DataStore refuse d'en ouvrir un second.
val Context.settingsData by preferencesDataStore(name = "homing")
val Context.trackingData by preferencesDataStore(name = "homing_tracking")
val Context.watchlistData by preferencesDataStore(name = "homing_watchlist")
val Context.searchHistoryData by preferencesDataStore(name = "homing_search_history")
val Context.seriesTracksData by preferencesDataStore(name = "homing_series_tracks")
val Context.versionsData by preferencesDataStore(name = "homing_versions")
