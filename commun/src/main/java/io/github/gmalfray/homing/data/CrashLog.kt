package io.github.gmalfray.homing.data

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal local des plantages : chaque exception non rattrapée est ajoutée à un fichier privé de
 * l'appli, consultable depuis les Réglages. Rien ne quitte l'appareil.
 *
 * La même classe tient le journal des erreurs rattrapées (réseau, Plex, Deluge...), dans un autre fichier :
 * voir [note] et [ErrorReport].
 */
class CrashLog(
    private val file: File,
    private val version: String,
    private val maxEntries: Int = MAX_ENTRIES,
    /** Nom de l'appareil, inscrit avec chaque plantage. */
    private val device: String = "",
    private val clock: () -> Long = System::currentTimeMillis,
) {

    data class Entry(val header: String, val body: String)

    /** Enregistre le gestionnaire global, en chaînant celui d'origine (qui termine le processus). */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    @Synchronized
    fun record(threadName: String, error: Throwable, now: Date = Date()) {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString().trimEnd()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).format(now)
        val entry = "$SEPARATOR$date · v$version · $device · fil $threadName\n$trace\n"
        // On garde les derniers plantages seulement, pour que le fichier reste petit.
        append(entry)
    }

    /** Dernière inscription de chaque erreur (source + message), pour ne pas inonder le journal. */
    private val lastNoted = HashMap<String, Long>()

    /**
     * Inscrit une erreur rattrapée, avec sa source (« Plex · accueil ») et le début de sa pile. Une même
     * erreur n'est inscrite qu'une fois par [REPEAT_WINDOW_MS] : un service injoignable interrogé toutes
     * les 3 s ne remplit pas le journal. Rend true si l'erreur a été inscrite.
     */
    @Synchronized
    fun note(source: String, error: Throwable): Boolean {
        val now = clock()
        val key = "$source|${error.javaClass.name}|${error.message}"
        val last = lastNoted[key]
        if (last != null && now - last < REPEAT_WINDOW_MS) return false
        lastNoted[key] = now
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            .lineSequence().take(NOTE_TRACE_LINES).joinToString("\n").trimEnd()
        // Même erreur déjà inscrite récemment par un autre processus (tâche de fond, app relancée) : on passe.
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE)
        val firstLine = trace.substringBefore('\n')
        val recent = entries().any { e ->
            e.header.endsWith(" · $source") && e.body.substringBefore('\n') == firstLine &&
                runCatching { now - format.parse(e.header.substringBefore(" · "))!!.time < REPEAT_WINDOW_MS }.getOrDefault(false)
        }
        if (recent) return false
        val date = format.format(Date(now))
        append("$SEPARATOR$date · v$version · $source\n$trace\n")
        return true
    }

    private fun append(entry: String) {
        val kept = (entries().map { "$SEPARATOR${it.header}\n${it.body}\n" } + entry).takeLast(maxEntries)
        file.parentFile?.mkdirs()
        file.writeText(kept.joinToString(""))
    }

    /** Plantages enregistrés, du plus ancien au plus récent. */
    @Synchronized
    fun entries(): List<Entry> {
        if (!file.exists()) return emptyList()
        return parse(runCatching { file.readText() }.getOrDefault(""))
    }

    @Synchronized
    fun clear() {
        file.delete()
        lastNoted.clear()
    }

    companion object {
        const val MAX_ENTRIES = 10
        /** Erreurs rattrapées gardées : plus que les plantages, elles sont plus fréquentes. */
        const val MAX_ERRORS = 40
        const val REPEAT_WINDOW_MS = 10 * 60 * 1000L
        private const val NOTE_TRACE_LINES = 8
        private const val SEPARATOR = "=== "

        fun create(dir: File, version: String, device: String) = CrashLog(File(dir, "crashes.log"), version, device = device)

        fun createErrors(dir: File, version: String) = CrashLog(File(dir, "errors.log"), version, MAX_ERRORS)

        internal fun parse(text: String): List<Entry> =
            text.split("\n$SEPARATOR", SEPARATOR).filter { it.isNotBlank() }.map { block ->
                Entry(block.substringBefore('\n'), block.substringAfter('\n', "").trimEnd())
            }
    }
}
