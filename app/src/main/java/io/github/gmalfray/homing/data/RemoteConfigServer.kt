package io.github.gmalfray.homing.data

import io.github.gmalfray.homing.data.playback.IntroDb
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Petite page web servie sur le réseau local pour saisir les réglages depuis un téléphone ou un
 * ordinateur : taper une clé API de quarante caractères à la télécommande n'est pas raisonnable.
 * Le serveur ne tourne que pendant que l'écran Réglages est ouvert, et chaque envoi doit reprendre
 * le code affiché sur la télé.
 */
class RemoteConfigServer(private val store: SettingsStore) {

    val pin: String = (SecureRandom().nextInt(900000) + 100000).toString()
    private var socket: ServerSocket? = null
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch(Dispatchers.IO) {
            val server = runCatching { ServerSocket(PORT) }.getOrNull() ?: return@launch
            socket = server
            while (isActive) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                launch { runCatching { client.use { handle(it) } } }
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        job?.cancel()
        job = null
    }

    private suspend fun handle(client: Socket) {
        client.soTimeout = 5000
        val input = client.getInputStream().buffered()
        val output = client.getOutputStream()
        val requestLine = input.readLine()
        var contentLength = 0
        var expectContinue = false
        while (true) {
            val line = input.readLine()
            if (line.isEmpty()) break
            if (line.startsWith("content-length:", ignoreCase = true)) {
                contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
            if (line.startsWith("expect:", ignoreCase = true) && line.contains("100-continue", ignoreCase = true)) {
                expectContinue = true
            }
        }
        // Le navigateur mobile attend souvent un feu vert avant d'envoyer le corps du formulaire.
        if (expectContinue) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
        }
        val message = if (requestLine.startsWith("POST") && contentLength in 1..MAX_BODY) {
            val body = ByteArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = input.read(body, read, contentLength - read)
                if (n < 0) break
                read += n
            }
            apply(parseForm(String(body, 0, read, Charsets.UTF_8)))
        } else {
            ""
        }
        // Le QR code ouvre la page avec le code en paramètre : on le reprend pour préremplir le champ.
        val query = requestLine.substringAfter(' ', "").substringBefore(' ').substringAfter('?', "")
        val prefillPin = parseForm(query)["pin"].orEmpty()
        val html = page(store.current(), message, prefillPin).toByteArray(Charsets.UTF_8)
        client.getOutputStream().apply {
            write(
                ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${html.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n")
                    .toByteArray(Charsets.US_ASCII),
            )
            write(html)
            flush()
        }
    }

    private suspend fun apply(form: Map<String, String>): String {
        if (form["pin"]?.filterNot { it.isWhitespace() } != pin) return "Code incorrect : recopie celui qui est affiché sur la télé."
        val trackingUrl = form.value("trackingUrl")?.let {
            serviceAddress(it) ?: return "Adresse du service invalide : elle commence par https://"
        }
        // Un champ laissé vide ne remplace pas la valeur déjà enregistrée.
        store.update { s ->
            s.copy(
                indexerUrl = form.value("indexerUrl") ?: s.indexerUrl,
                indexerApiKey = form.value("indexerApiKey") ?: s.indexerApiKey,
                delugeUrl = form.value("delugeUrl") ?: s.delugeUrl,
                delugePassword = form.value("delugePassword") ?: s.delugePassword,
                moviesPath = form.value("moviesPath") ?: s.moviesPath,
                showsPath = form.value("showsPath") ?: s.showsPath,
                tmdbApiKey = form.value("tmdbApiKey") ?: s.tmdbApiKey,
                introDbKey = form.value("introDbKey") ?: s.introDbKey,
                trackingUrl = trackingUrl ?: s.trackingUrl,
                trackingUrlShared = trackingUrl == null && s.trackingUrlShared,
                downloaderDevice = form["downloaderDevice"]?.let { it == "oui" } ?: s.downloaderDevice,
            )
        }
        return "Réglages enregistrés."
    }

    private fun Map<String, String>.value(name: String) = this[name]?.trim()?.takeIf { it.isNotEmpty() }

    private fun page(s: AppSettings, message: String, prefillPin: String = ""): String {
        fun field(name: String, label: String, value: String, hint: String, secret: Boolean = false) = """
            <label>$label
              <input name="$name" type="${if (secret) "password" else "text"}" value="${if (secret) "" else escape(value)}"
                placeholder="${escape(if (secret && value.isNotEmpty()) "déjà enregistré, laisser vide pour conserver" else hint)}"
                autocomplete="off" autocapitalize="off" spellcheck="false">
            </label>"""
        return """<!doctype html><html lang="fr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Homing</title>
<style>
body{margin:0;background:#0b0b0d;color:#eef0f7;font:16px/1.5 system-ui,sans-serif}
main{max-width:520px;margin:0 auto;padding:24px 20px 48px}
h1{font-size:28px;margin:0 0 4px}h2{font-size:15px;color:#ffb23e;margin:28px 0 8px;font-weight:600}
p{color:#9aa3bd;margin:0 0 12px}label{display:block;margin:12px 0;font-size:14px;color:#9aa3bd}
input,select{display:block;width:100%;box-sizing:border-box;margin-top:6px;padding:12px;border-radius:10px;
border:1px solid #3a3c43;background:#18191d;color:#eef0f7;font-size:16px}
button{margin-top:24px;width:100%;padding:14px;border:0;border-radius:10px;background:#ffb23e;color:#1a1204;
font-size:16px;font-weight:700}ol{color:#9aa3bd;padding-left:20px}a{color:#ffb23e}.msg{background:#26282d;padding:12px;border-radius:10px;color:#eef0f7}
</style></head><body><main>
<h1>Homing</h1><p>Réglages de l'application sur la télé.</p>
${if (message.isNotEmpty()) "<p class=\"msg\">${escape(message)}</p>" else ""}
<form method="post" action="/">
${field("pin", "Code affiché sur la télé", prefillPin, "6 chiffres")}
<h2>Indexeur</h2>
${field("indexerUrl", "Adresse", s.indexerUrl, AppSettings.DEFAULT_INDEXER_URL)}
${field("indexerApiKey", "Clé API", s.indexerApiKey, "à générer dans ton profil", secret = true)}
<h2>TMDb</h2>
${field("tmdbApiKey", "Clé API (v3)", s.tmdbApiKey, "pour les notes, nouveautés et bandes-annonces", secret = true)}
<h2>Deluge</h2>
${field("delugeUrl", "Adresse de l'interface web", s.delugeUrl, "https://seedbox.example.com/deluge")}
${field("delugePassword", "Mot de passe", s.delugePassword, "", secret = true)}
${field("moviesPath", "Dossier des films sur la seedbox", s.moviesPath, "/home/user/media/films")}
${field("showsPath", "Dossier des séries sur la seedbox", s.showsPath, "/home/user/media/series")}
<h2>Téléchargements auto</h2>
<p>Homing offre un service par défaut, avec un nombre de séries limité. Pour en ajouter plus, crée le tien : c'est gratuit.</p>
<ol><li><a href="${AppSettings.CREATE_SERVICE_URL}" target="_blank" rel="noopener">Créer mon service sur Cloudflare</a></li>
<li>À la fin, ouvre son adresse et copie-la.</li><li>Colle-la ici, puis enregistre. Tes autres appareils suivront.</li></ol>
${field("trackingUrl", "Adresse de ton service (facultatif)", s.trackingUrl, "vide : service par défaut")}
<label>Lancer les téléchargements auto depuis cet appareil
  <select name="downloaderDevice">
    <option value="oui"${if (s.downloaderDevice) " selected" else ""}>Oui</option>
    <option value="non"${if (!s.downloaderDevice) " selected" else ""}>Non, un autre appareil s'en charge</option>
  </select>
</label>
<h2>Génériques manquants</h2>
<p>Pour marquer un générique depuis la télé et l'envoyer à TheIntroDB, crée un compte gratuit sur
<a href="${IntroDb.KEY_URL}" target="_blank" rel="noopener">theintrodb.org</a>, puis colle ta clé ici.</p>
${field("introDbKey", "Clé API de TheIntroDB (facultatif)", s.introDbKey, "à générer sur leur page API", secret = true)}
<button type="submit">Enregistrer</button>
</form></main></body></html>"""
    }

    companion object {
        const val PORT = 8787
        private const val MAX_BODY = 16 * 1024

        fun parseForm(body: String): Map<String, String> = body.split('&').mapNotNull { pair ->
            val name = pair.substringBefore('=', "")
            if (name.isEmpty()) null
            else URLDecoder.decode(name, "UTF-8") to URLDecoder.decode(pair.substringAfter('='), "UTF-8")
        }.toMap()

        /** Adresse saisie pour un service en ligne, `https://` ajouté s'il manque ; null si elle ne tient pas debout. */
        fun serviceAddress(input: String): String? {
            val text = input.trim().trimEnd('/')
            val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
            // Le jeton du compte Plex y est envoyé : jamais en clair, même sur le réseau local.
            return url.toString().trimEnd('/').takeIf { url.isHttps }
        }

        fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;")

        /** Adresse IPv4 de la télé sur le réseau local, pour l'afficher à l'écran. */
        fun localAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.asSequence() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()

        private fun java.io.InputStream.readLine(): String {
            val line = StringBuilder()
            while (line.length < 8192) {
                val c = read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) line.append(c.toChar())
            }
            return line.toString()
        }
    }
}
