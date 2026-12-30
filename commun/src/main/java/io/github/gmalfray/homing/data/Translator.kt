package io.github.gmalfray.homing.data

import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Traduit de courts textes vers le français via MyMemory (service gratuit, sans clé). Les résultats
 * sont gardés en cache mémoire ; en cas d'échec réseau ou de quota atteint, on rend le texte d'origine
 * plutôt que rien.
 */
class Translator(private val http: OkHttpClient) {
    private val cache = ConcurrentHashMap<String, String>()

    suspend fun toFrench(text: String, from: String = "en"): String {
        val key = text.trim()
        if (key.isBlank()) return text
        cache[key]?.let { return it }
        val translated = runCatching {
            val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
                .addQueryParameter("q", key)
                .addQueryParameter("langpair", "$from|fr")
                .build()
            val body = http.text(Request.Builder().url(url).build())
            AppJson.decodeFromString<MyMemoryEnvelope>(body).responseData?.translatedText
                ?.takeIf { it.isNotBlank() && !it.contains("MYMEMORY WARNING") }
        }.getOrNull() ?: text
        cache[key] = translated
        return translated
    }
}

@Serializable
private data class MyMemoryEnvelope(
    @SerialName("responseData") val responseData: MyMemoryData? = null,
)

@Serializable
private data class MyMemoryData(
    @SerialName("translatedText") val translatedText: String? = null,
)
