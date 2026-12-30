package io.github.gmalfray.homing.data.search

import io.github.gmalfray.homing.ui.normalizeTitle

/**
 * TMDb ne corrige pas les fautes : on lui pose donc aussi la question autrement, puis [FuzzyTitle] trie
 * ce qui revient en le comparant à ce qui a été tapé.
 */
object SearchVariants {
    /** Autres orthographes qui se prononcent pareil (« billy » : « billie »). */
    fun respellings(query: String): List<String> {
        val words = words(query)
        return words.indices.flatMap { i ->
            endings(words[i]).map { other -> words.toMutableList().also { it[i] = other }.joinToString(" ") }
        }.distinct().take(MAX_RESPELLINGS)
    }

    /**
     * Recherches plus larges, quand rien ne ressemble à la demande : sans l'un des mots, le dernier
     * d'abord (« le chat chap pote » : « le chat chap », « le chat »…), ou le début d'un mot seul.
     */
    fun relaxed(query: String): List<String> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        if (words.size == 1) {
            val word = words[0]
            return listOf(word.length - 1, word.length - 2, word.length / 2 + 1, 3)
                .filter { it in 3 until word.length }.distinct().map { word.take(it) }
        }
        val shorter = (words.size - 1 downTo 1).map { words.take(it) }
        val without = words.indices.map { i -> words.filterIndexed { j, _ -> j != i } }
        val glued = listOf(listOf(words.joinToString("")))
        return (shorter.take(2) + glued + without + shorter.drop(2))
            .map { it.joinToString(" ") }
            .filter { it.length >= 3 }
            .distinct()
            .take(MAX_RELAXED)
    }

    private fun endings(word: String): List<String> = when {
        word.length < 3 -> emptyList()
        word.endsWith("ie") -> listOf(word.dropLast(2) + "y", word.dropLast(1))
        word.endsWith("y") -> listOf(word.dropLast(1) + "ie", word.dropLast(1) + "i")
        word.endsWith("i") -> listOf(word + "e", word.dropLast(1) + "y")
        "ph" in word -> listOf(word.replace("ph", "f"))
        "f" in word -> listOf(word.replace("f", "ph"))
        else -> emptyList()
    }

    private fun words(query: String) = normalizeTitle(query).split(' ').filter { it.isNotEmpty() }

    private const val MAX_RESPELLINGS = 3
    private const val MAX_RELAXED = 5
}
