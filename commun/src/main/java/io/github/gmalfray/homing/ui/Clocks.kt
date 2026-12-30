package io.github.gmalfray.homing.ui

/** Temps écoulé en millisecondes, pour mesurer un délai entre deux instants : l'heure de l'appareil peut changer, pas lui. */
internal fun uptimeMs(): Long = System.nanoTime() / 1_000_000
