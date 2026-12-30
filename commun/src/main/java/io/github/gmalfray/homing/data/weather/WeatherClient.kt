package io.github.gmalfray.homing.data.weather

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

/**
 * Météo actuelle via Open-Meteo (service public, sans clé). On géocode d'abord la ville en coordonnées,
 * puis on lit la température et le code météo du moment. Résultat gardé en mémoire un moment pour ne pas
 * rappeler l'API à chaque passage sur l'accueil du launcher.
 */
class WeatherClient(private val http: OkHttpClient) {

    private data class Cached(val at: Long, val city: String, val value: WeatherNow?)

    @Volatile private var cache: Cached? = null

    suspend fun current(city: String): WeatherNow? {
        val name = city.trim()
        if (name.isEmpty()) return null
        cache?.let { if (it.city.equals(name, ignoreCase = true) && System.currentTimeMillis() - it.at < TTL_MS) return it.value }
        // Un échec n'est pas retenu : au démarrage de la box, le réseau peut n'arriver que plus tard.
        val value = runCatching { fetch(name) }.getOrNull() ?: return cache?.takeIf { it.city.equals(name, ignoreCase = true) }?.value
        cache = Cached(System.currentTimeMillis(), name, value)
        return value
    }

    private suspend fun fetch(city: String): WeatherNow? {
        val geoUrl = "$GEO/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", city)
            .addQueryParameter("count", "1")
            .addQueryParameter("language", "fr")
            .addQueryParameter("format", "json")
            .build().toString()
        val place = get<GeoResult>(geoUrl).results.firstOrNull() ?: return null
        val fcUrl = "$API/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", place.latitude.toString())
            .addQueryParameter("longitude", place.longitude.toString())
            .addQueryParameter("current", "temperature_2m,weather_code")
            .addQueryParameter("timezone", "auto")
            .build().toString()
        val current = get<ForecastResult>(fcUrl).current ?: return null
        return WeatherNow(
            city = place.name,
            temperatureC = current.temperature.roundToInt(),
            code = current.weatherCode,
        )
    }

    private suspend inline fun <reified T> get(url: String): T {
        val body = http.text(Request.Builder().url(url).build())
        return withContext(Dispatchers.Default) { AppJson.decodeFromString<T>(body) }
    }

    companion object {
        private const val GEO = "https://geocoding-api.open-meteo.com"
        private const val API = "https://api.open-meteo.com"
        private const val TTL_MS = 30 * 60 * 1000L
    }
}

/** Météo du moment pour une ville, prête à afficher. */
data class WeatherNow(val city: String, val temperatureC: Int, val code: Int) {
    val emoji: String get() = wmoEmoji(code)
    val label: String get() = wmoLabel(code)
    val temperature: String get() = "$temperatureC°"
}

/** Icône emoji à partir du code météo WMO d'Open-Meteo. */
private fun wmoEmoji(code: Int): String = when (code) {
    0 -> "☀️"
    1, 2 -> "🌤️"
    3 -> "☁️"
    45, 48 -> "🌫️"
    in 51..57 -> "🌦️"
    in 61..67 -> "🌧️"
    in 71..77 -> "🌨️"
    in 80..82 -> "🌧️"
    in 85..86 -> "🌨️"
    in 95..99 -> "⛈️"
    else -> "🌡️"
}

/** Libellé français à partir du code météo WMO. */
private fun wmoLabel(code: Int): String = when (code) {
    0 -> "Ciel dégagé"
    1 -> "Peu nuageux"
    2 -> "Partiellement nuageux"
    3 -> "Couvert"
    45, 48 -> "Brouillard"
    51, 53, 55 -> "Bruine"
    56, 57 -> "Bruine verglaçante"
    61, 63, 65 -> "Pluie"
    66, 67 -> "Pluie verglaçante"
    71, 73, 75 -> "Neige"
    77 -> "Grains de neige"
    80, 81, 82 -> "Averses"
    85, 86 -> "Averses de neige"
    95 -> "Orage"
    96, 99 -> "Orage grêleux"
    else -> ""
}

@Serializable
private data class GeoResult(val results: List<GeoCity> = emptyList())

@Serializable
private data class GeoCity(
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
)

@Serializable
private data class ForecastResult(val current: CurrentWeather? = null)

@Serializable
private data class CurrentWeather(
    @SerialName("temperature_2m") val temperature: Double = 0.0,
    @SerialName("weather_code") val weatherCode: Int = 0,
)
