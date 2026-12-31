package io.github.gmalfray.homing

import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

enum class Os { LINUX, WINDOWS, MAC }

val system: Os = System.getProperty("os.name").lowercase().let {
    when {
        it.startsWith("windows") -> Os.WINDOWS
        it.startsWith("mac") -> Os.MAC
        else -> Os.LINUX
    }
}

/** Dossiers de Homing, à l'endroit prévu par chaque système. `HOMING_DIR` les réunit ailleurs, pour un essai. */
object Folders {
    private val home = File(System.getProperty("user.home"))
    private val test = env("HOMING_DIR")?.let(::File)

    val files: File = (test?.resolve("donnees") ?: when (system) {
        Os.WINDOWS -> (env("APPDATA")?.let(::File) ?: home.resolve("AppData/Roaming")).resolve("Homing")
        Os.MAC -> home.resolve("Library/Application Support/Homing")
        Os.LINUX -> (env("XDG_DATA_HOME")?.let(::File) ?: home.resolve(".local/share")).resolve("homing")
    }).apply { mkdirs() }

    /**
     * Sous Windows, jamais dans AppData/Local/Homing : l'installateur y met l'app, et vide ce dossier au milieu d'une mise à
     * jour, dont le fichier téléchargé attend dans ce cache.
     */
    val cache: File = (test?.resolve("cache") ?: when (system) {
        Os.WINDOWS -> (env("LOCALAPPDATA")?.let(::File) ?: home.resolve("AppData/Local")).resolve("gmalfray/Homing/cache")
        Os.MAC -> home.resolve("Library/Caches/Homing")
        Os.LINUX -> (env("XDG_CACHE_HOME")?.let(::File) ?: home.resolve(".cache")).resolve("homing")
    }).apply { mkdirs() }

    private fun env(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
}

/** Nom de l'ordinateur, montré aux autres appareils du compte. */
val computerName: String by lazy {
    (System.getenv("COMPUTERNAME") ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull())
        ?.takeIf { it.isNotBlank() && it != "localhost" } ?: "Ordinateur"
}

/**
 * Clé qui chiffre les jetons et les mots de passe des réglages. Un fichier à part, lisible par cet utilisateur seulement :
 * les réglages copiés sans lui ne livrent rien. Un programme lancé par le même utilisateur peut le lire.
 */
fun loadOrCreateKey(folder: File): SecretKey {
    val file = folder.resolve("cle").toPath()
    if (!Files.exists(file)) {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        if ("posix" in file.fileSystem.supportedFileAttributeViews()) {
            // Créé fermé, et non refermé ensuite.
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        }
        Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    }
    return SecretKeySpec(Files.readAllBytes(file), "AES")
}
