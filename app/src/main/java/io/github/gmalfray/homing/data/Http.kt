package io.github.gmalfray.homing.data

import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class HttpException(val code: Int, message: String) : IOException(message)

val AppJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** Exécute la requête et lit sa réponse hors du fil principal : le corps arrive encore du réseau pendant [read]. */
suspend fun <T> OkHttpClient.call(request: Request, read: (Response) -> T): T =
    withContext(Dispatchers.IO) { newCall(request).execute().use(read) }

/** Exécute la requête et rend le corps en texte, ou lève une HttpException si le statut n'est pas 2xx. */
suspend fun OkHttpClient.text(request: Request): String = withContext(Dispatchers.IO) { newCall(request).readText() }

/**
 * Comme [text], mais une coroutine annulée ou à court de temps coupe la requête au lieu d'attendre qu'elle finisse.
 * Pour les lectures seulement : une action (marquer comme vu…) doit aboutir même si on quitte l'écran.
 */
suspend fun OkHttpClient.abortableText(request: Request): String = coroutineScope {
    val call = newCall(request)
    var done = false
    val watcher = launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { if (!done) call.cancel() }
    }
    val body = withContext(Dispatchers.IO) { call.readText() }
    done = true
    watcher.cancel()
    body
}

private fun Call.readText(): String = execute().use { response ->
    val body = response.body?.string().orEmpty()
    if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code}")
    body
}
