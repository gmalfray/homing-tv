package io.github.gmalfray.homing.data.tmdb

import java.io.File

/**
 * Bandes-annonces que le lecteur YouTube a trouvées floues, quoi qu'en dise TMDb. Gardées dans [file] pour que le
 * choix soit bon du premier coup la fois suivante ; null les garde en mémoire seulement.
 */
class BlurryTrailers(private val file: File? = null) {
    private val keys by lazy { LinkedHashSet(runCatching { file?.readLines() }.getOrNull().orEmpty()) }

    @Synchronized
    fun all(): Set<String> = keys.toSet()

    /** Retient [key]. Faux si elle était déjà connue. */
    @Synchronized
    fun add(key: String): Boolean {
        if (!keys.add(key)) return false
        while (keys.size > MAX) keys.remove(keys.first())
        runCatching { file?.writeText(keys.joinToString("\n")) }
        return true
    }

    private companion object { const val MAX = 1000 }
}
