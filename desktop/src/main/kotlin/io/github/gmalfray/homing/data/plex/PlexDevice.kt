package io.github.gmalfray.homing.data.plex

import io.github.gmalfray.homing.Os
import io.github.gmalfray.homing.system

/** Appareil annoncé à Plex, visible dans la liste des appareils du compte. */
internal object PlexDevice {
    val PLATFORM = when (system) {
        Os.WINDOWS -> "Windows"
        Os.MAC -> "macOS"
        Os.LINUX -> "Linux"
    }
    val DEVICE = "Ordinateur"
}
