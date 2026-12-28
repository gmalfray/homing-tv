package io.github.gmalfray.homing.data

import android.content.Context
import io.github.gmalfray.homing.BuildConfig
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.gmalfray.homing.data.indexer.RecommendLanguage
import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.RecommendQuality
import io.github.gmalfray.homing.data.indexer.siteName
import io.github.gmalfray.homing.data.playback.SubtitleBackground
import io.github.gmalfray.homing.data.playback.SubtitleColor
import io.github.gmalfray.homing.data.playback.SubtitleFont
import io.github.gmalfray.homing.data.playback.SubtitleLook
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.playback.SubtitleSize
import io.github.gmalfray.homing.data.remote.RemoteLink
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Personnalisation des rangées de l'accueil : [order] fixe l'ordre voulu (ids de rangées connus en tête),
 * [hidden] masque certaines rangées. Les rangées absentes de [order] (nouvelle bibliothèque) restent
 * visibles, ajoutées à la suite dans leur ordre naturel. [noTrailer] : rangées où la bande-annonce ne démarre
 * pas d'elle-même dans le bandeau (accueil télé). null = jamais réglé → tout, ordre par défaut.
 */
@Serializable
data class HomeRowPrefs(
    val order: List<String> = emptyList(),
    val hidden: List<String> = emptyList(),
    val noTrailer: List<String> = emptyList(),
)

/** Étapes de l'assistant de premier lancement. [DONE] : terminé, ou inutile parce que l'appareil était déjà réglé. */
enum class SetupStep {
    WELCOME, PLEX, DOWNLOADS, LANGUAGE, HOME, SUMMARY, DONE;

    /** Étape suivante. Sans écran d'accueil à choisir sur un téléphone, [HOME] n'existe que sur la télé. */
    fun next(isTv: Boolean): SetupStep = path(isTv).let { it.getOrNull(it.indexOf(this) + 1) } ?: DONE

    /** Étape précédente, null à la première. */
    fun previous(isTv: Boolean): SetupStep? = path(isTv).let { it.getOrNull(it.indexOf(this) - 1) }

    companion object {
        private fun path(isTv: Boolean) = entries.filter { it != DONE && (isTv || it != HOME) }

        /** Les étapes numérotées, sans l'accueil ni le récapitulatif. */
        fun numbered(isTv: Boolean) = path(isTv) - WELCOME - SUMMARY

        /**
         * Étape enregistrée. Sur une installation antérieure à l'assistant, il n'y en a pas : un appareil qui a déjà
         * un serveur Plex ne doit pas le voir après la mise à jour.
         */
        fun read(saved: String?, plexServerUrl: String): SetupStep =
            entries.firstOrNull { it.name == saved } ?: if (plexServerUrl.isNotBlank()) DONE else WELCOME
    }
}

data class AppSettings(
    val clientId: String = "",
    val plexAccountToken: String = "",
    val plexServerName: String = "",
    val plexServerUrl: String = "",
    val plexServerToken: String = "",
    val indexerUrl: String = DEFAULT_INDEXER_URL,
    val indexerApiKey: String = "",
    /** Critères de la version recommandée sur la fiche d'un titre à télécharger. */
    val recommend: RecommendPrefs = RecommendPrefs(),
    val delugeUrl: String = "",
    val delugePassword: String = "",
    val moviesPath: String = "",
    val showsPath: String = "",
    val tmdbApiKey: String = "",
    /** Clé personnelle de TheIntroDB, pour y envoyer les génériques manquants. Vide : Homing n'en propose pas l'envoi. */
    val introDbKey: String = "",
    val plexAccountId: String = "",
    val plexAccountName: String = "",
    val plexAccountAvatar: String = "",
    /** Adresse du service de suivi personnel. Vide : service par défaut de Homing. */
    val trackingUrl: String = "",
    /** Vrai une fois [trackingUrl] connue du service par défaut, où les autres appareils du compte la retrouvent. */
    val trackingUrlShared: Boolean = true,
    /** Sessions du service de suivi, une par ligne, précédées du service et du compte auxquels elles appartiennent. Voir TrackingApi. */
    val trackingSession: String = "",
    val downloaderDevice: Boolean = true,
    /** Homing passe devant l'écran d'accueil imposé par l'appareil (OQEE sur la Freebox). Voir RemoteKeysService. */
    val homeOverride: Boolean = false,
    /** Paquets des applications épinglées sur l'accueil (ordre conservé). null = jamais réglé (on sèmera des défauts). */
    val pinnedApps: List<String>? = null,
    /** Paquets des applications masquées dans le tiroir du launcher. */
    val hiddenApps: Set<String> = emptySet(),
    /** Personnalisation des rangées de l'accueil de l'app (ordre + masquées). null = jamais réglé → défauts. */
    val homeRows: HomeRowPrefs? = null,
    /** Personnalisation des rangées de l'accueil du launcher, indépendante de l'app. null = défauts. */
    val launcherRows: HomeRowPrefs? = null,
    /** Thèmes de la rangée « Ma sélection » : genres de film de TMDb. Vide : pas de rangée. */
    val themes: Set<Int> = emptySet(),
    /** Ville de la météo affichée sur le launcher (géocodée via Open-Meteo). */
    val weatherCity: String = DEFAULT_WEATHER_CITY,
    /** Aperçu (bande-annonce) de l'accueil télé : démarre avec le son. */
    val previewSound: Boolean = false,
    /** Aperçu : temps passé sur un titre avant que sa bande-annonce démarre, parmi [PREVIEW_DELAYS_MS]. */
    val previewDelayMs: Int = DEFAULT_PREVIEW_DELAY_MS,
    /** Lecture : piste audio française dès qu'il y en a une. Sinon, celle que le fichier met par défaut. */
    val frenchAudio: Boolean = true,
    val subtitleMode: SubtitleMode = SubtitleMode.FORCED,
    val subtitleLook: SubtitleLook = SubtitleLook(),
    /** Télé : la fréquence de l'écran suit celle de la vidéo pendant la lecture. */
    val matchFrameRate: Boolean = true,
    /** Miniature de la scène visée au-dessus de la barre, pendant une avance ou un retour. */
    val seekPictures: Boolean = true,
    /** Téléphone : minutes de vidéo gardées d'avance sur le stockage, parmi [RESERVE_MINUTES]. 0 = pas de réserve. */
    val reserveMinutes: Int = DEFAULT_RESERVE_MINUTES,
    /** Heures d'épisodes enchaînés sans un geste avant « Toujours là ? », parmi [STILL_THERE_HOURS]. 0 = jamais. */
    val stillThereHours: Int = DEFAULT_STILL_THERE_HOURS,
    /** Options du son du lecteur : voix mises en avant, et écart réduit entre passages forts et faibles. Voir SoundTweaks. */
    val clearVoices: Boolean = false,
    val nightSound: Boolean = false,
    /** Téléphones autorisés à commander cette télé, ou, sur un téléphone, télés qu'il commande. */
    val remoteLinks: List<RemoteLink> = emptyList(),
    /** Téléphone : la lecture en cours sur la télé s'affiche sur l'écran verrouillé. Voir TvControlsService. */
    val tvControls: Boolean = true,
    /** Aperçu : nombre de fois où la bande-annonce passe avant que l'image revienne, parmi [PREVIEW_PLAYS]. 0 = sans fin. */
    val previewPlays: Int = DEFAULT_PREVIEW_PLAYS,
    /** Aperçu : à la fin d'une bande-annonce, passer au titre suivant de la rangée. [previewPlays] ne sert alors pas. */
    val previewChain: Boolean = true,
    /** Homing cherche et télécharge lui-même ses nouvelles versions ; l'installation reste confirmée à l'écran. */
    val autoUpdate: Boolean = true,
    /** Homing se décore les jours de fête (voir Festive.kt). */
    val festiveDecor: Boolean = true,
    /** Où en est l'assistant de premier lancement : interrompu, il reprend à cette étape. */
    val setupStep: SetupStep = SetupStep.WELCOME,
    /** Télé : ses préférences sont celles de toutes les télés du compte. Voir SharedPrefsSync. */
    val prefsShared: Boolean = true,
    /** Préférences communes au dernier accord avec le service, précédées du compte. Vide : jamais accordées. */
    val prefsBase: String = "",
) {
    /** Vrai si ce téléphone doit guetter ce que joue une télé. */
    val watchesTv get() = tvControls && remoteLinks.isNotEmpty()

    val setupDone get() = setupStep == SetupStep.DONE
    val plexReady get() = plexServerUrl.isNotBlank() && plexServerToken.isNotBlank()
    val indexerReady get() = indexerUrl.isNotBlank() && indexerApiKey.isNotBlank()

    /** Nom court de l'indexeur configuré, dérivé de son URL (ex. https://c411.org → « C411 »). */
    val indexerName: String
        get() = indexerUrl.toHttpUrlOrNull()?.let { siteName(it.host) }.orEmpty()

    /** « sur C411 », ou « sur l'indexeur » quand l'adresse ne donne pas de nom. */
    val onIndexer: String get() = "sur ${indexerName.ifBlank { "l'indexeur" }}"
    val delugeReady get() = delugeUrl.isNotBlank()
    val tmdbReady get() = tmdbApiKey.isNotBlank()

    /** Adresse du service de suivi utilisé : le sien, sinon celui livré avec l'app. */
    val trackingService get() = trackingUrl.ifBlank { BuildConfig.TRACKING_URL }.trimEnd('/')

    /** Suivi centralisé prêt : une adresse, et le compte Plex qui sert de connexion. */
    val trackingReady get() = plexAccountId.isNotBlank() && plexAccountToken.isNotBlank() && trackingService.isNotBlank()

    /** Identité du propriétaire côté service de suivi. */
    val trackingAccount get() = if (plexAccountId.isNotBlank()) "plex:$plexAccountId" else ""

    companion object {
        const val DEFAULT_INDEXER_URL = "https://c411.org"
        /** Installe le service de suivi sur le compte Cloudflare de l'utilisateur. Demande un dépôt public. */
        const val CREATE_SERVICE_URL =
            "https://deploy.workers.cloudflare.com/?url=https://github.com/gmalfray/homing-tv/tree/main/services/tracking"
        /** Pas de météo tant qu'aucune ville n'est choisie. */
        const val DEFAULT_WEATHER_CITY = ""
        const val DEFAULT_PREVIEW_DELAY_MS = 2_500
        val PREVIEW_DELAYS_MS = listOf(500, 1_000, DEFAULT_PREVIEW_DELAY_MS, 5_000, 10_000)
        const val DEFAULT_STILL_THERE_HOURS = 2
        val STILL_THERE_HOURS = listOf(0, 1, DEFAULT_STILL_THERE_HOURS, 3)
        const val DEFAULT_RESERVE_MINUTES = 5
        val RESERVE_MINUTES = listOf(0, 2, DEFAULT_RESERVE_MINUTES, 10, 20)
        const val DEFAULT_PREVIEW_PLAYS = 1
        const val PREVIEW_ENDLESS = 0
        val PREVIEW_PLAYS = listOf(DEFAULT_PREVIEW_PLAYS, 3, 5, 10, PREVIEW_ENDLESS)
    }
}

private val Context.dataStore by preferencesDataStore(name = "homing")

class SettingsStore(
    private val context: Context,
    private val cipher: SecretCipher = SecretCipher.androidKeystore(),
) {
    private object Keys {
        val clientId = stringPreferencesKey("client_id")
        val plexAccountToken = stringPreferencesKey("plex_account_token")
        val plexServerName = stringPreferencesKey("plex_server_name")
        val plexServerUrl = stringPreferencesKey("plex_server_url")
        val plexServerToken = stringPreferencesKey("plex_server_token")
        val indexerUrl = stringPreferencesKey("indexer_url")
        val indexerApiKey = stringPreferencesKey("indexer_api_key")
        val recommendLanguage = stringPreferencesKey("recommend_language")
        val recommendQuality = stringPreferencesKey("recommend_quality")
        val recommendAvoidRemux = booleanPreferencesKey("recommend_avoid_remux")
        val delugeUrl = stringPreferencesKey("deluge_url")
        val delugePassword = stringPreferencesKey("deluge_password")
        val moviesPath = stringPreferencesKey("movies_path")
        val showsPath = stringPreferencesKey("shows_path")
        val tmdbApiKey = stringPreferencesKey("tmdb_api_key")
        val introDbKey = stringPreferencesKey("intro_db_key")
        val plexAccountId = stringPreferencesKey("plex_account_id")
        val plexAccountName = stringPreferencesKey("plex_account_name")
        val plexAccountAvatar = stringPreferencesKey("plex_account_avatar")
        val trackingUrl = stringPreferencesKey("tracking_url")
        val trackingUrlShared = booleanPreferencesKey("tracking_url_shared")
        val trackingSession = stringPreferencesKey("tracking_session")
        val downloaderDevice = booleanPreferencesKey("downloader_device")
        val homeOverride = booleanPreferencesKey("home_override")
        val pinnedApps = stringPreferencesKey("pinned_apps")
        val hiddenApps = stringPreferencesKey("hidden_apps")
        val homeRows = stringPreferencesKey("home_rows")
        val launcherRows = stringPreferencesKey("launcher_rows")
        val themes = stringPreferencesKey("themes")
        val weatherCity = stringPreferencesKey("weather_city")
        val previewSound = booleanPreferencesKey("preview_sound")
        val reserveMinutes = intPreferencesKey("reserve_minutes")
        val stillThereHours = intPreferencesKey("still_there_hours")
        val clearVoices = booleanPreferencesKey("clear_voices")
        val nightSound = booleanPreferencesKey("night_sound")
        val previewDelayMs = intPreferencesKey("preview_delay_ms")
        val frenchAudio = booleanPreferencesKey("french_audio")
        val subtitleMode = stringPreferencesKey("subtitle_mode")
        val subtitleFont = stringPreferencesKey("subtitle_font")
        val subtitleSize = stringPreferencesKey("subtitle_size")
        val subtitleColor = stringPreferencesKey("subtitle_color")
        val subtitleBackground = stringPreferencesKey("subtitle_background")
        val matchFrameRate = booleanPreferencesKey("match_frame_rate")
        val seekPictures = booleanPreferencesKey("seek_pictures")
        val remoteLinks = stringPreferencesKey("remote_links")
        val tvControls = booleanPreferencesKey("tv_controls")
        val previewPlays = intPreferencesKey("preview_plays")
        val previewChain = booleanPreferencesKey("preview_chain")
        val autoUpdate = booleanPreferencesKey("auto_update")
        val festiveDecor = booleanPreferencesKey("festive_decor")
        val setupStep = stringPreferencesKey("setup_step")
        val prefsShared = booleanPreferencesKey("prefs_shared")
        val prefsBase = stringPreferencesKey("prefs_base")

        /** Réglages sensibles, chiffrés par [SecretCipher] (l'adresse Deluge peut porter un mot de passe). */
        val secrets = listOf(plexAccountToken, plexServerToken, indexerApiKey, delugeUrl, delugePassword, tmdbApiKey, introDbKey, trackingSession, remoteLinks)
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map(::read)

    // Dernier état connu, pour que current() le rende sans relire ni remapper DataStore à chaque requête
    // réseau. Mis à jour à la première lecture et à chaque écriture (seul cet objet écrit les réglages).
    @Volatile private var snapshot: AppSettings? = null

    /** Réglages déjà lus, ou null au démarrage : un écran ouvert ensuite s'affiche sans attendre leur relecture. */
    val latest: AppSettings? get() = snapshot

    suspend fun current(): AppSettings {
        snapshot?.takeIf { it.clientId.isNotBlank() }?.let { return it }
        migrateLegacySecrets()
        val settings = flow.first()
        val ready = if (settings.clientId.isNotBlank()) settings
        // Identifiant d'appareil stable, exigé par Plex sur chaque requête.
        else update { it.copy(clientId = UUID.randomUUID().toString()) }
        snapshot = ready
        return ready
    }

    /**
     * Les versions jusqu'à 0.1.0-rc1 écrivaient les secrets en clair. S'il en reste, on réécrit les réglages
     * tels quels : [update] les chiffre au passage. Ne fait rien une fois la migration passée.
     */
    private suspend fun migrateLegacySecrets() {
        val prefs = context.dataStore.data.first()
        val legacy = Keys.secrets.any { key ->
            prefs[key]?.let { it.isNotEmpty() && !SecretCipher.isEncrypted(it) } == true
        }
        if (legacy) update { it }
    }

    suspend fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        var result = AppSettings()
        context.dataStore.edit { prefs ->
            result = transform(read(prefs))
            prefs[Keys.clientId] = result.clientId
            prefs[Keys.plexAccountToken] = cipher.encrypt(result.plexAccountToken)
            prefs[Keys.plexServerName] = result.plexServerName
            prefs[Keys.plexServerUrl] = result.plexServerUrl.trim().trimEnd('/')
            prefs[Keys.plexServerToken] = cipher.encrypt(result.plexServerToken)
            prefs[Keys.indexerUrl] = result.indexerUrl.trim().trimEnd('/')
            prefs[Keys.indexerApiKey] = cipher.encrypt(result.indexerApiKey.trim())
            prefs[Keys.recommendLanguage] = result.recommend.language.name
            prefs[Keys.recommendQuality] = result.recommend.quality.name
            prefs[Keys.recommendAvoidRemux] = result.recommend.avoidRemux
            prefs[Keys.delugeUrl] = cipher.encrypt(result.delugeUrl.trim().trimEnd('/'))
            prefs[Keys.delugePassword] = cipher.encrypt(result.delugePassword)
            prefs[Keys.moviesPath] = result.moviesPath.trim()
            prefs[Keys.showsPath] = result.showsPath.trim()
            prefs[Keys.tmdbApiKey] = cipher.encrypt(result.tmdbApiKey.trim())
            prefs[Keys.introDbKey] = cipher.encrypt(result.introDbKey.trim())
            prefs[Keys.plexAccountId] = result.plexAccountId
            prefs[Keys.plexAccountName] = result.plexAccountName
            prefs[Keys.plexAccountAvatar] = result.plexAccountAvatar
            prefs[Keys.trackingUrl] = result.trackingUrl.trim().trimEnd('/')
            prefs[Keys.trackingUrlShared] = result.trackingUrlShared
            prefs[Keys.trackingSession] = cipher.encrypt(result.trackingSession)
            prefs[Keys.downloaderDevice] = result.downloaderDevice
            prefs[Keys.homeOverride] = result.homeOverride
            val pinned = result.pinnedApps
            if (pinned == null) prefs.remove(Keys.pinnedApps)
            else prefs[Keys.pinnedApps] = pinned.joinToString("\n")
            prefs[Keys.hiddenApps] = result.hiddenApps.joinToString("\n")
            val rows = result.homeRows
            if (rows == null) prefs.remove(Keys.homeRows)
            else prefs[Keys.homeRows] = AppJson.encodeToString(rows)
            val launcher = result.launcherRows
            if (launcher == null) prefs.remove(Keys.launcherRows)
            else prefs[Keys.launcherRows] = AppJson.encodeToString(launcher)
            prefs[Keys.themes] = result.themes.joinToString(",")
            prefs[Keys.weatherCity] = result.weatherCity.trim()
            prefs[Keys.previewSound] = result.previewSound
            prefs[Keys.reserveMinutes] = result.reserveMinutes
            prefs[Keys.stillThereHours] = result.stillThereHours
            prefs[Keys.clearVoices] = result.clearVoices
            prefs[Keys.nightSound] = result.nightSound
            prefs[Keys.previewDelayMs] = result.previewDelayMs
            prefs[Keys.frenchAudio] = result.frenchAudio
            prefs[Keys.subtitleMode] = result.subtitleMode.name
            prefs[Keys.subtitleFont] = result.subtitleLook.font.name
            prefs[Keys.subtitleSize] = result.subtitleLook.size.name
            prefs[Keys.subtitleColor] = result.subtitleLook.color.name
            prefs[Keys.subtitleBackground] = result.subtitleLook.background.name
            prefs[Keys.matchFrameRate] = result.matchFrameRate
            prefs[Keys.seekPictures] = result.seekPictures
            prefs[Keys.remoteLinks] = cipher.encrypt(if (result.remoteLinks.isEmpty()) "" else AppJson.encodeToString(result.remoteLinks))
            prefs[Keys.tvControls] = result.tvControls
            prefs[Keys.previewPlays] = result.previewPlays
            prefs[Keys.previewChain] = result.previewChain
            prefs[Keys.autoUpdate] = result.autoUpdate
            prefs[Keys.festiveDecor] = result.festiveDecor
            prefs[Keys.setupStep] = result.setupStep.name
            prefs[Keys.prefsShared] = result.prefsShared
            prefs[Keys.prefsBase] = result.prefsBase
        }
        snapshot = result
        return result
    }

    private fun secret(prefs: Preferences, key: Preferences.Key<String>) = cipher.decrypt(prefs[key].orEmpty())

    private fun read(prefs: Preferences) = AppSettings(
        clientId = prefs[Keys.clientId].orEmpty(),
        plexAccountToken = secret(prefs, Keys.plexAccountToken),
        plexServerName = prefs[Keys.plexServerName].orEmpty(),
        plexServerUrl = prefs[Keys.plexServerUrl].orEmpty(),
        plexServerToken = secret(prefs, Keys.plexServerToken),
        indexerUrl = prefs[Keys.indexerUrl] ?: AppSettings.DEFAULT_INDEXER_URL,
        indexerApiKey = secret(prefs, Keys.indexerApiKey),
        recommend = RecommendPrefs().let { default ->
            RecommendPrefs(
                language = RecommendLanguage.entries.firstOrNull { it.name == prefs[Keys.recommendLanguage] } ?: default.language,
                quality = RecommendQuality.entries.firstOrNull { it.name == prefs[Keys.recommendQuality] } ?: default.quality,
                avoidRemux = prefs[Keys.recommendAvoidRemux] ?: default.avoidRemux,
            )
        },
        delugeUrl = secret(prefs, Keys.delugeUrl),
        delugePassword = secret(prefs, Keys.delugePassword),
        moviesPath = prefs[Keys.moviesPath].orEmpty(),
        showsPath = prefs[Keys.showsPath].orEmpty(),
        // Repli sur la clé embarquée au build quand l'utilisateur n'en a pas saisi : l'app marche d'emblée.
        tmdbApiKey = secret(prefs, Keys.tmdbApiKey).takeIf { it.isNotBlank() } ?: BuildConfig.TMDB_API_KEY,
        introDbKey = secret(prefs, Keys.introDbKey),
        plexAccountId = prefs[Keys.plexAccountId].orEmpty(),
        plexAccountName = prefs[Keys.plexAccountName].orEmpty(),
        plexAccountAvatar = prefs[Keys.plexAccountAvatar].orEmpty(),
        trackingUrl = prefs[Keys.trackingUrl].orEmpty(),
        trackingUrlShared = prefs[Keys.trackingUrlShared] ?: true,
        trackingSession = secret(prefs, Keys.trackingSession),
        downloaderDevice = prefs[Keys.downloaderDevice] ?: true,
        homeOverride = prefs[Keys.homeOverride] ?: false,
        pinnedApps = prefs[Keys.pinnedApps]?.split("\n")?.filter { it.isNotBlank() },
        hiddenApps = prefs[Keys.hiddenApps].orEmpty().split("\n").filter { it.isNotBlank() }.toSet(),
        homeRows = prefs[Keys.homeRows]?.let { runCatching { AppJson.decodeFromString<HomeRowPrefs>(it) }.getOrNull() },
        launcherRows = prefs[Keys.launcherRows]?.let { runCatching { AppJson.decodeFromString<HomeRowPrefs>(it) }.getOrNull() },
        themes = prefs[Keys.themes].orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet(),
        weatherCity = prefs[Keys.weatherCity]?.takeIf { it.isNotBlank() } ?: AppSettings.DEFAULT_WEATHER_CITY,
        previewSound = prefs[Keys.previewSound] ?: false,
        reserveMinutes = prefs[Keys.reserveMinutes] ?: AppSettings.DEFAULT_RESERVE_MINUTES,
        stillThereHours = prefs[Keys.stillThereHours] ?: AppSettings.DEFAULT_STILL_THERE_HOURS,
        clearVoices = prefs[Keys.clearVoices] ?: false,
        nightSound = prefs[Keys.nightSound] ?: false,
        previewDelayMs = prefs[Keys.previewDelayMs] ?: AppSettings.DEFAULT_PREVIEW_DELAY_MS,
        frenchAudio = prefs[Keys.frenchAudio] ?: true,
        subtitleMode = SubtitleMode.entries.firstOrNull { it.name == prefs[Keys.subtitleMode] } ?: SubtitleMode.FORCED,
        subtitleLook = SubtitleLook().let { default ->
            SubtitleLook(
                font = SubtitleFont.entries.firstOrNull { it.name == prefs[Keys.subtitleFont] } ?: default.font,
                size = SubtitleSize.entries.firstOrNull { it.name == prefs[Keys.subtitleSize] } ?: default.size,
                color = SubtitleColor.entries.firstOrNull { it.name == prefs[Keys.subtitleColor] } ?: default.color,
                background = SubtitleBackground.entries.firstOrNull { it.name == prefs[Keys.subtitleBackground] } ?: default.background,
            )
        },
        matchFrameRate = prefs[Keys.matchFrameRate] ?: true,
        seekPictures = prefs[Keys.seekPictures] ?: true,
        remoteLinks = secret(prefs, Keys.remoteLinks).takeIf { it.isNotBlank() }
            ?.let { runCatching { AppJson.decodeFromString<List<RemoteLink>>(it) }.getOrNull() }.orEmpty(),
        tvControls = prefs[Keys.tvControls] ?: true,
        previewPlays = prefs[Keys.previewPlays] ?: AppSettings.DEFAULT_PREVIEW_PLAYS,
        previewChain = prefs[Keys.previewChain] ?: true,
        autoUpdate = prefs[Keys.autoUpdate] ?: true,
        festiveDecor = prefs[Keys.festiveDecor] ?: true,
        setupStep = SetupStep.read(prefs[Keys.setupStep], prefs[Keys.plexServerUrl].orEmpty()),
        prefsShared = prefs[Keys.prefsShared] ?: true,
        prefsBase = prefs[Keys.prefsBase].orEmpty(),
    )
}
