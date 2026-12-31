package io.github.gmalfray.homing.data.update

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.ErrorReport
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.text
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request

data class UpdateState(
    /** Version plus récente que celle installée ; null s'il n'y en a pas, ou si on ne le sait pas encore. */
    val release: AppRelease? = null,
    val checking: Boolean = false,
    /** Vrai dès que GitHub a répondu une fois. */
    val checked: Boolean = false,
    /** Part téléchargée, de 0 à 1 ; null hors téléchargement. */
    val progress: Float? = null,
    /** Le fichier est sur l'appareil et contrôlé. */
    val ready: Boolean = false,
    /** Le fichier est en train d'être remis au système. */
    val installing: Boolean = false,
    val error: String? = null,
) {
    val busy get() = checking || progress != null || installing
}

/** Remet le fichier d'une nouvelle version au système. Séparé de [Updater] pour que celui-ci se teste sans appareil. */
interface UpdateInstaller {
    /** Fin du nom du fichier publié pour cet appareil. */
    val fileType: String

    /** Raison pour laquelle ce fichier ne peut pas remplacer l'app installée, ou null s'il convient. */
    fun refusal(file: File): String?

    /** Demande l'installation. [onFailure] peut être appelé après coup, si le système refuse. */
    suspend fun install(file: File, onFailure: (String) -> Unit)
}

/** Échec dont le message est destiné à l'écran. */
class UpdateException(message: String) : IOException(message)

/**
 * Mises à jour de Homing, prises dans les versions publiées sur GitHub (sans compte ni jeton : le dépôt doit être
 * public). Le fichier est téléchargé dans [dir], contrôlé, puis remis au système par [installer].
 */
class Updater(
    private val http: OkHttpClient,
    private val dir: File,
    private val currentName: String,
    private val installer: UpdateInstaller,
    private val releasesUrl: String = RELEASES_URL,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val current = AppVersion.parse(currentName)
    private val mutable = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = mutable.asStateFlow()

    private val checkLock = Mutex()
    private val downloadLock = Mutex()
    private var checkedAt = Long.MIN_VALUE

    /**
     * Cherche une version plus récente. Sans [byUser], c'est un contrôle de fond : au plus un par heure, et un échec
     * ne s'affiche pas.
     */
    suspend fun check(byUser: Boolean = false) = checkLock.withLock {
        if (current == null) return@withLock
        if (!byUser && checkedAt != Long.MIN_VALUE && now() - checkedAt < MIN_INTERVAL_MS) return@withLock
        mutable.update { it.copy(checking = true, error = null) }
        try {
            val request = Request.Builder().url(releasesUrl)
                .header("Accept", "application/vnd.github+json")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .build()
            val release = newerRelease(AppJson.decodeFromString<List<GithubRelease>>(http.text(request)), current, installer.fileType)
            checkedAt = now()
            val ready = withContext(Dispatchers.IO) {
                dir.listFiles()?.forEach { if (release == null || it.name != fileFor(release).name) it.delete() }
                release != null && fileFor(release).isFile
            }
            mutable.update { it.copy(release = release, ready = ready, checked = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Une adresse introuvable (dépôt privé) n'est pas une panne : pas de ligne dans le journal à chaque contrôle.
            if ((e as? HttpException)?.code != 404) ErrorReport.note("Mise à jour · recherche", e)
            if (byUser) mutable.update { it.copy(error = searchMessage(e)) }
        } finally {
            mutable.update { it.copy(checking = false) }
        }
    }

    /** Télécharge la version trouvée, sans l'installer. Vrai si le fichier est prêt. */
    suspend fun download(byUser: Boolean = false): Boolean = downloadLock.withLock {
        val release = mutable.value.release ?: return@withLock false
        if (mutable.value.ready && fileFor(release).isFile) return@withLock true
        mutable.update { it.copy(progress = 0f, ready = false, error = null) }
        try {
            withContext(Dispatchers.IO) { fetch(release) }
            mutable.update { if (it.release == release) it.copy(ready = true) else it }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorReport.note("Mise à jour · téléchargement", e)
            if (byUser) mutable.update {
                it.copy(error = (e as? UpdateException)?.message ?: "Le téléchargement a échoué. Vérifie la connexion, puis réessaie.")
            }
            false
        } finally {
            mutable.update { it.copy(progress = null) }
        }
    }

    /** Télécharge si besoin, puis demande l'installation au système. */
    suspend fun install() {
        if (mutable.value.installing || !download(byUser = true)) return
        val release = mutable.value.release ?: return
        mutable.update { it.copy(installing = true, error = null) }
        try {
            installer.install(fileFor(release)) { failure -> mutable.update { it.copy(error = failure) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorReport.note("Mise à jour · installation", e)
            mutable.update { it.copy(error = "L'installation n'a pas pu commencer. Réessaie.") }
        } finally {
            mutable.update { it.copy(installing = false) }
        }
    }

    private fun fileFor(release: AppRelease) = File(dir, "homing-${release.name}${installer.fileType}")

    private suspend fun fetch(release: AppRelease) {
        dir.mkdirs()
        val part = File(dir, "${fileFor(release).name}.part")
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            http.newCall(Request.Builder().url(release.url).cacheControl(CacheControl.Builder().noStore().build()).build()).execute().use { response ->
                if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code}")
                val body = response.body ?: throw IOException("Réponse vide")
                var done = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            sha.update(buffer, 0, n)
                            done += n
                            if (release.size > 0) mutable.update { it.copy(progress = (done.toFloat() / release.size).coerceIn(0f, 1f)) }
                        }
                    }
                }
                val complete = release.size <= 0 || done == release.size
                val digest = sha.digest().joinToString("") { "%02x".format(it) }
                if (!complete || (release.sha256 != null && digest != release.sha256)) {
                    throw UpdateException("Le fichier reçu est abîmé. Réessaie.")
                }
            }
            installer.refusal(part)?.let { throw UpdateException(it) }
            if (!part.renameTo(fileFor(release))) throw IOException("Renommage impossible")
        } finally {
            part.delete()
        }
    }

    private fun searchMessage(e: Exception) = when ((e as? HttpException)?.code) {
        null -> if (e is IOException) "GitHub ne répond pas. Vérifie la connexion, puis réessaie." else "La réponse de GitHub est illisible."
        404 -> "Les versions de Homing ne sont pas accessibles sur GitHub."
        403, 429 -> "GitHub limite le nombre de recherches. Réessaie dans une heure."
        else -> "GitHub a répondu par une erreur. Réessaie plus tard."
    }

    private companion object {
        const val RELEASES_URL = "https://api.github.com/repos/gmalfray/homing-tv/releases?per_page=30"
        const val MIN_INTERVAL_MS = 60 * 60_000L
    }
}
