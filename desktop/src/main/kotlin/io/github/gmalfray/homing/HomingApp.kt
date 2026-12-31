package io.github.gmalfray.homing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.github.gmalfray.homing.data.ErrorReport
import io.github.gmalfray.homing.data.SecretCipher
import io.github.gmalfray.homing.data.update.ComputerInstaller
import io.github.gmalfray.homing.data.update.Updater
import io.github.gmalfray.homing.ui.Palette
import java.io.File
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** L'app sur ordinateur : la partie commune ([HomingCore]) avec les fichiers de l'ordinateur. */
class HomingApp(files: File, cache: File) : HomingParts {
    override val core = HomingCore(
        files,
        cache,
        Stores(
            settings = store(files, "settings"),
            tracking = store(files, "tracking"),
            watchlist = store(files, "watchlist"),
            searchHistory = store(files, "search_history"),
            seriesTracks = store(files, "series_tracks"),
            versions = store(files, "versions"),
        ),
        SecretCipher(loadOrCreateKey(files).let { key -> { key } }),
        computerName,
        // Un ordinateur est souvent éteint : il ne prend ce rôle que si on le lui donne.
        downloaderByDefault = false,
    )

    /** Un ordinateur a de quoi afficher les fondus et les fonds en pleine définition. */
    val lowEnd = false

    /** Jamais à la télécommande : les écrans sont ceux du téléphone, à la souris et au clavier. */
    val isTv = false

    /** Propre à la télé, voir la version Android. */
    var showHomeRole = false

    /** Ferme la fenêtre, comme sa croix. */
    var quit: () -> Unit = {}

    val updateInstaller = ComputerInstaller { quit() }
    val updater by lazy { Updater(core.http, File(cache, "maj"), BuildConfig.VERSION_NAME, updateInstaller) }

    /** Messages brefs à montrer en bas de la fenêtre. */
    val notices = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    fun start() {
        Palette.television = false
        crashLog.install()
        ErrorReport.log = errorLog
        core.follow()
        scope.launch {
            // Après l'affichage de l'accueil, qui a besoin du réseau d'abord.
            delay(10_000)
            prepareUpdate()
        }
    }

    /** Cherche une nouvelle version de Homing et la télécharge, sauf réglage contraire ou version d'essai. */
    suspend fun prepareUpdate() {
        if (!settings.current().autoUpdate || updateInstaller.testBuild) return
        updater.check()
        if (updater.download()) updater.state.value.release?.let { notices.emit("Homing ${it.name} est prêt à installer : Réglages, rubrique Application.") }
    }

    private fun store(files: File, name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { File(files, "$name.preferences_pb") }
}
