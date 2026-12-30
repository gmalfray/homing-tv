package io.github.gmalfray.homing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.sun.jna.Function
import io.github.gmalfray.homing.Os
import io.github.gmalfray.homing.system

/** Empêche la mise en veille de l'écran tant que [active]. */
@Composable
internal fun StayAwake(active: Boolean) {
    DisposableEffect(active) {
        // Windows retient la demande par fil d'exécution : celui de l'écran, qui dure autant que Homing.
        if (system == Os.WINDOWS && active) windowsAwake(true)
        val guard = if (active) awakeCommand() else null
        onDispose {
            if (system == Os.WINDOWS && active) windowsAwake(false)
            // Le programme en lance un autre : les deux s'arrêtent.
            guard?.descendants()?.forEach { it.destroy() }
            guard?.destroy()
        }
    }
}

private fun windowsAwake(on: Boolean) {
    // ES_CONTINUOUS, plus ES_SYSTEM_REQUIRED et ES_DISPLAY_REQUIRED tant que la vidéo tourne.
    val flags = 0x80000000.toInt() or if (on) 0x3 else 0
    runCatching { Function.getFunction("kernel32", "SetThreadExecutionState").invokeInt(arrayOf(flags)) }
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
