package io.github.gmalfray.homing.data.update

import io.github.gmalfray.homing.BuildConfig
import io.github.gmalfray.homing.Os
import io.github.gmalfray.homing.system
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Remplace Homing sur l'ordinateur. Sous Linux et Windows, un petit script attend que Homing soit fermé, puis le rouvre
 * dans sa nouvelle version. Sur Mac, l'image disque s'ouvre et Homing se fait glisser à la main. [quit] ferme la fenêtre.
 */
class ComputerInstaller(private val quit: () -> Unit) : UpdateInstaller {
    override val fileType = when (system) {
        Os.WINDOWS -> ".msi"
        Os.MAC -> ".dmg"
        Os.LINUX -> ".AppImage"
    }

    /** L'AppImage ouverte, ou l'app installée ; null si Homing tourne sans son paquet. */
    private val installed: File? = when (system) {
        Os.LINUX -> System.getenv("APPIMAGE")
        else -> System.getProperty("jpackage.app-path")
    }?.let(::File)?.takeIf { it.isFile }

    /** Les paquets d'essai de GitHub portent tous le même nom de version : rien à comparer. */
    val testBuild = installed == null || BuildConfig.VERSION_NAME.startsWith("0.")

    val hint = when (system) {
        Os.MAC -> "Homing se ferme et l'image disque s'ouvre : glisse Homing dans Applications."
        else -> "Homing se ferme le temps de l'installation, puis se rouvre tout seul."
    }

    override fun refusal(file: File): String? {
        val folder = installed?.absoluteFile?.parentFile
        return if (system == Os.LINUX && folder != null && !folder.canWrite()) "Homing ne peut pas écrire dans le dossier $folder. Déplace l'AppImage, puis réessaie." else null
    }

    override suspend fun install(file: File, onFailure: (String) -> Unit) = withContext(Dispatchers.IO) {
        val target = installed ?: return@withContext onFailure("Cette copie de Homing ne peut pas se remplacer.")
        when (system) {
            Os.LINUX -> {
                replace(target, file)
                launch(listOf("sh", "-c", LINUX_REOPEN), target, file)
            }
            Os.WINDOWS -> {
                val script = File(file.parentFile, "installer.cmd")
                script.writeText(javaClass.getResource("/installer.cmd")!!.readText().lines().joinToString("\r\n"))
                launch(listOf("cmd.exe", "/c", script.name), target, file)
            }
            Os.MAC -> launch(listOf("open", file.path), target, file)
        }
        quit()
    }

    /** Copie à côté puis échange : à aucun moment l'AppImage n'est absente ou incomplète. Homing continue sur l'ancienne. */
    private fun replace(target: File, file: File) {
        val part = File(target.absoluteFile.parentFile, ".${target.name}.part")
        try {
            file.copyTo(part, overwrite = true)
            part.setExecutable(true)
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            part.delete()
        }
    }

    /** Les chemins passent par l'environnement : espaces et accents n'ont ainsi aucun effet sur les scripts. */
    private fun launch(command: List<String>, target: File, file: File) {
        val process = ProcessBuilder(command).directory(file.parentFile).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
        process.environment().apply {
            // Laissées par le lanceur de Java et par l'AppImage ouverte : elles désignent des dossiers de l'ancienne version.
            keys.removeAll { it == "_JPACKAGE_LAUNCHER" || it == "LD_LIBRARY_PATH" || it == "APPDIR" || it == "APPIMAGE" }
            put("HOMING_PID", ProcessHandle.current().pid().toString())
            put("HOMING_APP", target.path)
            put("HOMING_FILE", file.path)
        }
        process.start()
    }

    private companion object {
        val LINUX_REOPEN = """
            n=0
            while kill -0 "${'$'}HOMING_PID" 2>/dev/null && [ ${'$'}n -lt 60 ]; do sleep 0.5; n=${'$'}((n + 1)); done
            exec "${'$'}HOMING_APP"
        """.trimIndent()
    }
}
