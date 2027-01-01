package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.SetupStep
import java.io.File
import kotlinx.coroutines.runBlocking

/**
 * Prépare un Homing d'essai relié à un faux serveur Plex, sans compte ni assistant : `HOMING_DIR` vaut alors [args]`[0]`,
 * et le serveur est à l'adresse [args]`[1]`.
 */
fun main(args: Array<String>) = runBlocking<Unit> {
    val folder = File(args[0])
    val app = HomingApp(folder.resolve("donnees").apply { mkdirs() }, folder.resolve("cache").apply { mkdirs() })
    app.settings.update {
        it.copy(clientId = "essai", plexServerUrl = args[1], plexServerToken = "x", plexServerName = "Essai", plexAccountToken = "", setupStep = SetupStep.DONE)
    }
}
