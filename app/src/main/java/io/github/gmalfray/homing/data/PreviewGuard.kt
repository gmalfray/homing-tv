package io.github.gmalfray.homing.data

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Laisse partir une bande-annonce de l'accueil seulement si la box a la mémoire pour, et garde une trace de chaque
 * départ. Une Freebox (2 Go) s'est figée le 28/12/2026 sans rien laisser dans ses journaux : la trace dit ce que
 * l'accueil jouait à ce moment-là et la mémoire qui restait.
 *
 * [file] est dans le dossier externe de l'app, lisible par adb. Rien ne quitte l'appareil.
 */
class PreviewGuard(private val file: File?, private val clock: () -> Long = System::currentTimeMillis, private val memory: () -> Memory) {

    /** Mémoire disponible, seuil sous lequel Android se dit à court, et mémoire d'échange libre (null : inconnue), en Mo. */
    data class Memory(val availableMb: Long, val lowBelowMb: Long, val swapFreeMb: Long? = null)

    /** Dernière bande-annonce arrêtée faute de mémoire. */
    @Volatile private var shortSince: Long? = null
    @Volatile private var restMs = REST_MS

    /** Assez de mémoire pour une bande-annonce ? [playerReady] : le lecteur YouTube est déjà chargé. */
    fun hasRoom(playerReady: Boolean): Boolean {
        val resting = shortSince?.let { clock() - it in 0 until restMs } ?: false
        return !resting && memory().hasRoom(playerReady)
    }

    /**
     * La mémoire manque pour de bon ? Se lit sur la mémoire disponible, pas sur les alertes d'Android : il se dit au
     * niveau critique dès qu'il a fermé des applications en arrière-plan, ce que chaque départ de vidéo peut causer.
     * Les cinq coupures du 28/12/2026 sur la Freebox ont eu lieu avec 415 à 486 Mo disponibles pour un seuil de 144.
     */
    fun isShort(): Boolean = memory().run { availableMb < lowBelowMb + SHORT_MARGIN_MB }

    /**
     * Bande-annonce arrêtée faute de mémoire : pas d'autre pendant [REST_MS], ou [LONG_REST_MS] si le manque revient
     * peu après un premier. Un appel pendant un repos ne le prolonge pas : la bande-annonce est déjà arrêtée.
     */
    @Synchronized
    fun ranShort() {
        val now = clock()
        val since = shortSince?.let { now - it }?.takeIf { it >= 0 }
        if (since != null && since < restMs) return
        restMs = if (since != null && since < RELAPSE_MS) LONG_REST_MS else REST_MS
        shortSince = now
    }

    /** Inscrit [event], avec la mémoire du moment. Sur le disque au retour : la box peut se figer juste après. */
    @Synchronized
    fun note(event: String) {
        val target = file ?: return
        val now = memory()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).format(Date(clock()))
        val line = "$date · $event · ${now.availableMb} Mo disponibles, seuil ${now.lowBelowMb} Mo" +
            (now.swapFreeMb?.let { ", échange libre $it Mo" } ?: "")
        // La trace ne doit jamais gêner l'accueil : disque plein ou absent, on s'en passe.
        runCatching {
            target.parentFile?.mkdirs()
            val kept = (if (target.exists()) target.readLines() else emptyList()) + line
            FileOutputStream(target).use { out ->
                out.write((kept.takeLast(MAX_LINES).joinToString("\n") + "\n").toByteArray())
                out.fd.sync()
            }
        }
    }

    companion object {
        const val MAX_LINES = 60

        /**
         * Repos après un vrai manque de mémoire : relancer aussitôt une bande-annonce le provoquerait de nouveau. Court,
         * car la box s'en remet en quelques secondes (Freebox, 28/12/2026) et l'accueil paraît en panne pendant ce temps.
         */
        const val REST_MS = 20_000L
        const val LONG_REST_MS = 2 * 60_000L

        /** Contrôle de la mémoire pendant une bande-annonce, et attente avant de réessayer quand elle manque. */
        const val CHECK_MS = 2_000L
        const val RETRY_MS = 5_000L

        /** Un manque aussi proche du précédent compte comme une rechute. */
        const val RELAPSE_MS = 10 * 60_000L

        /** Place à garder au-dessus du seuil d'Android : lecteur YouTube (environ 150 Mo) et décodeur, ou décodeur seul. */
        private const val PLAYER_AND_VIDEO_MB = 200L
        private const val VIDEO_MB = 80L

        /** On arrête un peu avant le seuil d'Android, sous lequel il ferme aussi des services utiles. */
        private const val SHORT_MARGIN_MB = 40L

        internal fun Memory.hasRoom(playerReady: Boolean) =
            availableMb >= lowBelowMb + if (playerReady) VIDEO_MB else PLAYER_AND_VIDEO_MB

        fun create(context: Context): PreviewGuard {
            val manager = context.getSystemService(ActivityManager::class.java)
            return PreviewGuard(context.getExternalFilesDir(null)?.let { File(it, "apercus.log") }) {
                val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
                Memory(info.availMem shr 20, info.threshold shr 20, swapFreeMb())
            }
        }

        private fun swapFreeMb(): Long? = runCatching {
            File("/proc/meminfo").useLines { lines -> lines.firstNotNullOfOrNull(::swapFreeMb) }
        }.getOrNull()

        /** Lit « SwapFree:   48128 kB ». */
        internal fun swapFreeMb(line: String): Long? =
            if (line.startsWith("SwapFree:")) line.filter(Char::isDigit).toLongOrNull()?.div(1024) else null
    }
}
