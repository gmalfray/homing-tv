package io.github.gmalfray.homing.ui

/** Normalise un titre pour comparer bibliothèque et TMDb : minuscules, sans accents ni ponctuation. */
fun normalizeTitle(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")
    .lowercase()
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()
