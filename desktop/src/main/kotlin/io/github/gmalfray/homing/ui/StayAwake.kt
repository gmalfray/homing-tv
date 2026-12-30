package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import io.github.gmalfray.homing.Os
import io.github.gmalfray.homing.system

/** Empêche la mise en veille de l'écran tant que [active]. */
@Composable
internal fun StayAwake(active: Boolean) {
    DisposableEffect(active) {
        val guard = if (active) awakeCommand() else null
        onDispose {
            // Le programme en lance un autre : les deux s'arrêtent.
            guard?.descendants()?.forEach { it.destroy() }
            guard?.destroy()
        }
    }
}

/** Programme du système qui garde l'écran allumé tant qu'il tourne, et s'arrête avec Homing. Null s'il n'y en a pas. */
private fun awakeCommand(): Process? {
    val me = ProcessHandle.current().pid().toString()
    // Surveille Homing : même tué, il ne laisse pas l'ordinateur sans veille.
    val wait = listOf("tail", "--pid=$me", "-f", "/dev/null")
    val commands = when (system) {
        Os.LINUX -> listOf(
            listOf("gnome-session-inhibit", "--app-id", "homing", "--reason", "Lecture d'une vidéo", "--inhibit", "idle") + wait,
            listOf("systemd-inhibit", "--what=idle", "--who=Homing", "--why=Lecture d'une vidéo") + wait,
        )
        Os.MAC -> listOf(listOf("caffeinate", "-d", "-w", me))
        Os.WINDOWS -> emptyList()
    }
    return commands.firstNotNullOfOrNull { command ->
        runCatching {
            ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        }.getOrNull()
    }
}
