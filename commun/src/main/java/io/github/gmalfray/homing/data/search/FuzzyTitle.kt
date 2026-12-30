package io.github.gmalfray.homing.data.search

import io.github.gmalfray.homing.ui.normalizeTitle

/**
 * Comparaison de titres tolérante aux fautes. On compare des clés « à l'oreille » (« chap pote » et
 * « chapeauté » donnent la même, « billy » et « Billie » aussi), puis on admet quelques fautes de frappe,
 * d'autant plus que la recherche est longue.
 */
object FuzzyTitle {
    /** Clé d'un titre à partir de chacun de ses mots : une recherche peut viser le milieu du titre. */
    class Key internal constructor(internal val suffixes: List<String>)

    fun key(title: String): Key {
        val words = words(title)
        return Key(words.indices.map { i -> join(words.drop(i)) })
    }

    /**
     * Écart entre la recherche et le titre : 0 = même titre à l'oreille, 1 = le titre contient la recherche
     * (à l'oreille), au-delà = fautes de frappe. Null si le titre est trop éloigné.
     */
    fun distance(query: Key, title: Key): Int? {
        val wanted = query.suffixes.firstOrNull() ?: return null
        val full = title.suffixes.firstOrNull() ?: return null
        if (wanted == full) return 0
        if (wanted.length >= MIN_KEY && title.suffixes.any { it.startsWith(wanted) }) return 1
        val allowed = when {
            wanted.length < 4 -> return null
            // Recherche très courte : une faute admise, mais seulement face au titre entier.
            wanted.length == 4 -> return (1 + edits(wanted, full, prefix = false)).takeIf { it <= 2 }
            wanted.length < 8 -> 1
            wanted.length < 13 -> 2
            else -> 3
        }
        val best = title.suffixes.minOf { edits(wanted, it, prefix = true) }
        return if (best <= allowed) 1 + best else null
    }

    private fun words(s: String) = normalizeTitle(s).split(' ').filter { it.isNotEmpty() }

    /** Mots mis bout à bout (« chap pote » s'écrit aussi « chappote »), lettres doublées réduites à une. */
    private fun join(words: List<String>): String =
        words.joinToString("") { sound(it) }.replace(DOUBLED, "$1")

    /** Écriture phonétique simplifiée d'un mot déjà normalisé, valable en français comme en anglais. */
    private fun sound(word: String): String = word
        .replace("ph", "f")
        .replace("eau", "o").replace("au", "o")
        .replace("sch", "C").replace("ch", "C").replace("sh", "C")
        .replace("qu", "k").replace("q", "k")
        .replace(SOFT_C, "s").replace('c', 'k')
        .replace("h", "")
        .replace('y', 'i').replace('z', 's')
        .let { if (it.length > 2) it.removeSuffix("e") else it }
        .ifEmpty { word }

    /**
     * Nombre de fautes (lettre en trop, manquante, changée ou deux lettres inversées) entre [a] et [b].
     * Avec [prefix], ce qui reste de [b] après la recherche ne compte pas : le titre peut être plus long.
     */
    private fun edits(a: String, b: String, prefix: Boolean): Int {
        var beforeLast = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                val change = last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                row[j] = minOf(change, last[j] + 1, row[j - 1] + 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    row[j] = minOf(row[j], beforeLast[j - 2] + 1)
                }
            }
            beforeLast = last
            last = row
        }
        return if (prefix) last.min() else last[b.length]
    }

    private const val MIN_KEY = 3
    private val DOUBLED = Regex("(.)\\1+")
    private val SOFT_C = Regex("c(?=[eiy])")
}
