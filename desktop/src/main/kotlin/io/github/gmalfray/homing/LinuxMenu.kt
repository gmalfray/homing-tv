package io.github.gmalfray.homing

import java.io.File

/**
 * Une AppImage n'installe rien : sans ce fichier, Homing n'est pas dans le menu des applications, et la barre des tâches
 * lui donne une icône vide. Il est écrit au lancement et suit l'AppImage si elle change de place.
 */
fun addToLinuxMenu() {
    val app = System.getenv("APPIMAGE")?.let(::File)?.takeIf { it.isFile } ?: return
    // Un essai ne touche pas au menu.
    if (System.getenv("HOMING_DIR") != null) return
    runCatching {
        val icon = Folders.files.resolve("homing.png")
        val bytes = HomingApp::class.java.getResourceAsStream("/homing.png")!!.use { it.readBytes() }
        if (!icon.isFile || !icon.readBytes().contentEquals(bytes)) icon.writeBytes(bytes)

        val entry = Folders.files.resolveSibling("applications").resolve("io.github.gmalfray.homing.desktop")
        val text = menuEntry(app.path, icon.path)
        if (entry.isFile && entry.readText() == text) return
        entry.parentFile.mkdirs()
        entry.writeText(text)
        // L'icône du fichier lui-même dans le gestionnaire de fichiers de GNOME. Sans effet ailleurs.
        ProcessBuilder("gio", "set", app.path, "metadata::custom-icon", icon.toURI().toASCIIString().replace("file:/", "file:///"))
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    }
}

/** TryExec cache l'entrée si l'AppImage est supprimée. */
private fun menuEntry(app: String, icon: String): String {
    val quoted = app.replace(Regex("""[\\"`$]""")) { "\\" + it.value }.replace("\\", "\\\\").replace("%", "%%")
    return """
        [Desktop Entry]
        Type=Application
        Name=Homing
        Comment=Tes films et séries Plex
        Exec="$quoted"
        TryExec=${app.replace("\\", "\\\\")}
        Icon=${icon.replace("\\", "\\\\")}
        Categories=AudioVideo;Video;Player;
        StartupWMClass=io-github-gmalfray-homing-MainKt
    """.trimIndent() + "\n"
}
