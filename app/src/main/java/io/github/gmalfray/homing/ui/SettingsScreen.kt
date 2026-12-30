package io.github.gmalfray.homing.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gmalfray.homing.BuildConfig
import io.github.gmalfray.homing.HomeRole
import io.github.gmalfray.homing.imposedHome
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.playback.IntroDb
import io.github.gmalfray.homing.data.playback.SubtitleBackground
import io.github.gmalfray.homing.data.playback.SubtitleColor
import io.github.gmalfray.homing.data.playback.SubtitleFont
import io.github.gmalfray.homing.data.playback.SubtitleLook
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.playback.SubtitleSize
import io.github.gmalfray.homing.data.CrashLog
import io.github.gmalfray.homing.data.joinSharedPrefs
import io.github.gmalfray.homing.data.indexer.RecommendLanguage
import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.RecommendQuality
import io.github.gmalfray.homing.data.media.RemoteKeysService
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.RemoteConfigServer
import io.github.gmalfray.homing.data.remote.RemoteLink
import io.github.gmalfray.homing.data.tracking.RemoteDownloader
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: AppSettings, scaffold: NavScaffoldFn, onRelinkPlex: () -> Unit, onPlexServer: () -> Unit, onSetup: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val isPhone = LocalIsPhone.current
    val server = remember { RemoteConfigServer(app.settings) }
    val address = remember { RemoteConfigServer.localAddress() }
    // Le serveur de config n'existe que pour la télé, qui n'a pas de clavier. Sur téléphone on saisit
    // directement dans les champs : inutile de servir une page web pour se parler à soi-même.
    DisposableEffect(server, isPhone) {
        if (!isPhone) server.start(app.scope)
        onDispose { server.stop() }
    }
    var indexerTest by remember { mutableStateOf<String?>(null) }
    var delugeTest by remember { mutableStateOf<String?>(null) }
    var trackingTest by remember { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableStateOf(SettingsSection.HOME) }
    // Réglages rouverts pour l'écran d'accueil : son panneau n'existe que dans sa rubrique.
    LaunchedEffect(Unit) { if (app.showHomeRole) section = SettingsSection.HOME }

    scaffold(Routes.SETTINGS, true) {
        if (isPhone) {
            PhoneSettings(settings, onRelinkPlex, onPlexServer, onSetup, indexerTest, delugeTest, trackingTest,
                { indexerTest = it }, { delugeTest = it }, { trackingTest = it })
            return@scaffold
        }
        val select: (SettingsSection) -> Unit = {
            // Un ancien résultat, amené à l'écran, ferait défiler la rubrique dès son ouverture.
            if (it != section) { indexerTest = null; delugeTest = null; trackingTest = null }
            section = it
        }
        TvSections(section, select) { shown ->
            when (shown) {
                SettingsSection.HOME -> {
                    HomeRolePanel(settings)
                    if (!app.lowEnd) PreviewSoundPanel(settings)
                    FestivePanel(settings)
                }
                SettingsSection.PLAYBACK -> {
                    LanguagePanel(settings)
                    SubtitleLookPanel(settings)
                    SeekPicturesPanel(settings)
                    IntroKeyPanel(settings)
                    StillTherePanel(settings)
                    FrameRatePanel(settings)
                    PhoneLinksPanel(settings)
                }
                SettingsSection.DOWNLOADS -> {
                    Panel("Téléchargements auto", trackingStatus(settings), extra = listOf(trackingService(settings))) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            DownloaderToggle(settings)
                            PillButton("Tester", {
                                trackingTest = "Test en cours"
                                scope.launch {
                                    trackingTest = runCatching { app.trackingApi.list(settings).size }
                                        .fold({ "Connexion réussie · $it titre(s) en téléchargement auto." }, { it.readable() })
                                }
                            }, enabled = settings.trackingReady)
                            // Juste sous le bouton : en bas du panneau, il sortirait de l'écran.
                            trackingTest?.let { TestResult(it) }
                            if (settings.trackingUrl.isNotBlank()) PillButton("Revenir au service par défaut", {
                                trackingTest = null
                                scope.launch { app.settings.update { it.copy(trackingUrl = "", trackingUrlShared = false) } }
                            })
                        }
                    }
                    // Tout ce qui touche à l'indexeur au même endroit : sa connexion, puis la version à y prendre.
                    Panel(
                        settings.indexerTitle,
                        if (settings.indexerReady) "${settings.indexerUrl} · clé API enregistrée" else "${settings.indexerUrl} · clé API manquante",
                        extra = listOf(INDEXER_HINT),
                    ) {
                        PillButton("Tester", {
                            indexerTest = "Test en cours"
                            scope.launch {
                                indexerTest = runCatching { app.indexer.search(settings, "test") }
                                    .fold({ "Connexion réussie." }, { it.readable() })
                            }
                        }, enabled = settings.indexerReady)
                        indexerTest?.let { TestResult(it) }
                        Text("Version recommandée", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                        Text(recommendSummary(settings.recommend), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                        Text(RECOMMEND_SCOPE, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                        RecommendChoices(settings.recommend)
                    }
                }
                SettingsSection.SERVICES -> {
                    Panel("Plex", if (settings.plexReady) "Relié à ${settings.plexServerName}" else "Aucun serveur relié") {
                        // L'un sous l'autre : côte à côte, le second n'a pas la place de s'écrire.
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            PillButton(if (settings.plexReady) "Changer de serveur" else "Relier un serveur", onRelinkPlex)
                            if (settings.plexReady) PillButton("État du serveur", onPlexServer)
                        }
                    }
                    // Avant le test : après le dernier bouton, la télécommande ne pourrait pas l'amener à l'écran.
                    Text(SERVICES_HINT, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                    Panel(
                        "Deluge",
                        if (settings.delugeReady) settings.delugeUrl.substringAfter('@') else "Adresse manquante",
                        extra = listOf(
                            "Films : ${settings.moviesPath.ifBlank { "dossier par défaut de Deluge" }}",
                            "Séries : ${settings.showsPath.ifBlank { "dossier par défaut de Deluge" }}",
                        ),
                    ) {
                        PillButton("Tester", {
                            delugeTest = "Test en cours"
                            scope.launch {
                                delugeTest = runCatching { app.deluge.test() }
                                    .fold({ "Connexion réussie (Deluge $it)." }, { it.readable() })
                            }
                        }, enabled = settings.delugeReady)
                        delugeTest?.let { TestResult(it) }
                    }
                }
                SettingsSection.FROM_PHONE -> RemoteConfigCard(address, server.pin)
                SettingsSection.APP -> {
                    UpdatePanel(settings)
                    SharedPrefsPanel(settings)
                    Panel("Assistant de configuration", "Reprend les réglages du premier lancement, étape par étape.") {
                        PillButton("Refaire la configuration", onSetup)
                    }
                    CrashLogPanel()
                    CrashLogPanel(DiagLog.Errors)
                }
            }
        }
    }
}

/**
 * Rubriques des réglages, dans l'ordre d'affichage : ce qu'on change au quotidien d'abord, puis les branchements,
 * réglés une fois pour toutes. Le téléphone saisit au clavier : [FROM_PHONE] n'existe que sur la télé.
 */
private enum class SettingsSection(val title: String, val icon: ImageVector) {
    HOME("Accueil", Icons.Default.Home),
    PLAYBACK("Lecture", Icons.Default.PlayCircle),
    DOWNLOADS("Téléchargements", Icons.Default.CloudDownload),
    SERVICES("Comptes et services", Icons.Default.Dns),
    FROM_PHONE("Depuis un téléphone", Icons.Default.QrCode2),
    APP("Application", Icons.Default.Tune),
}

private const val SERVICES_HINT = "Les adresses, les clés et les dossiers se saisissent dans « Depuis un téléphone »."
private const val INDEXER_HINT = "L'adresse et la clé se saisissent dans « Depuis un téléphone »."

/** « Indexeur C411 », ou « Indexeur » tant que son adresse n'est pas connue. */
private val AppSettings.indexerTitle get() = "Indexeur $indexerName".trim()

/**
 * Rubriques à gauche, réglages de la rubrique visée à droite. Droite entre dans les réglages par le premier,
 * Gauche revient sur la rubrique ; Haut et Bas restent dans leur colonne.
 */
@Composable
private fun TvSections(selected: SettingsSection, onSelect: (SettingsSection) -> Unit, content: @Composable ColumnScope.(SettingsSection) -> Unit) {
    val current = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    Row(
        // Le haut dégage l'heure, à droite, et l'icône du menu, à gauche.
        Modifier.fillMaxSize().padding(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(
            Modifier.width(250.dp)
                .focusProperties {
                    onEnter = { current.requestFocus() }
                    onExit = { if (requestedFocusDirection.vertical) cancelFocusChange() }
                }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SettingsSection.entries.forEach { entry ->
                SectionItem(entry, entry == selected, { onSelect(entry) }, if (entry == selected) Modifier.focusRequester(current) else Modifier)
            }
        }
        key(selected) {
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .focusProperties {
                        onEnter = { if (requestedFocusDirection == FocusDirection.Right) first.requestFocus() }
                        onExit = { if (requestedFocusDirection.vertical) cancelFocusChange() }
                    }
                    .focusGroup()
                    .verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            ) {
                Column(Modifier.focusRequester(first).focusGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) { content(selected) }
            }
        }
    }
}

private val FocusDirection.vertical get() = this == FocusDirection.Up || this == FocusDirection.Down

/** Une rubrique : la viser suffit à l'afficher. Même style que le menu caché. */
@Composable
private fun SectionItem(section: SettingsSection, selected: Boolean, onSelect: () -> Unit, modifier: Modifier) {
    FocusBox(onClick = onSelect, modifier = modifier, shape = RoundedCornerShape(12.dp), focusedScale = 1f, onFocus = onSelect, focusBorderColor = Color.Transparent) { focused ->
        val foreground = if (focused) TvPalette.OnFocus else Palette.Text
        Row(
            Modifier.fillMaxWidth()
                .background(if (focused) TvPalette.Focus else if (selected) TvPalette.Veil else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(section.icon, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
            Text(
                section.title,
                style = MaterialTheme.typography.titleMedium, color = foreground,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Carte « Saisir les réglages depuis un téléphone » de la télé. Trois temps lisibles de loin : le QR code
 * et les étapes côte à côte, centrés l'un sur l'autre ; puis, séparé, le repli sans appareil photo avec
 * l'adresse et le code dans un encart, chacun sur sa ligne, en pleine largeur (plus de texte tassé
 * contre le bord droit, plus de code coupé).
 */
@Composable
private fun RemoteConfigCard(address: String?, pin: String) {
    Column(
        Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(18.dp)).padding(horizontal = 28.dp, vertical = 16.dp),
        // Serré : la carte n'a rien à viser, la télécommande ne peut donc pas la faire défiler.
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Saisir les réglages depuis un téléphone", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
        if (address == null) {
            Text("La télé n'a pas d'adresse sur le réseau local : vérifie sa connexion.", style = MaterialTheme.typography.bodyLarge, color = Palette.Danger)
            return@Column
        }
        val url = "http://$address:${RemoteConfigServer.PORT}"
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            // Le code à usage unique voyage dans l'URL : il faut déjà voir cet écran pour scanner.
            QrCode("$url/?pin=$pin", modifier = Modifier.clip(RoundedCornerShape(12.dp)), size = 124.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ConfigStep(1, "Scanne le code")
                ConfigStep(2, "Remplis la page")
                ConfigStep(3, "Enregistre")
            }
        }
        Text(
            "Le téléphone doit être sur le même Wi-Fi que la télé. Le code de sécurité est déjà rempli.",
            style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
        )
        Column(
            Modifier.fillMaxWidth().background(Palette.Raised, RoundedCornerShape(14.dp)).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Sans appareil photo, ouvre cette adresse :", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            Text(url, style = MaterialTheme.typography.titleMedium, color = Palette.Beacon, maxLines = 1, softWrap = false)
            Spacer(Modifier.height(6.dp))
            Text("puis saisis le code :", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            Text(
                pin.chunked(3).joinToString(" "),
                style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 6.sp),
                color = Palette.Text, maxLines = 1, softWrap = false,
            )
        }
        Text(
            "Page accessible tant que cet écran reste ouvert.",
            style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
        )
    }
}

@Composable
private fun ConfigStep(number: Int, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).background(Palette.Beacon, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", style = MaterialTheme.typography.titleSmall, color = Palette.OnBeacon)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 1)
    }
}

/** Écran téléphone : saisie directe au clavier tactile, sans serveur de config. */
@Composable
private fun PhoneSettings(
    settings: AppSettings,
    onRelinkPlex: () -> Unit,
    onPlexServer: () -> Unit,
    onSetup: () -> Unit,
    indexerTest: String?,
    delugeTest: String?,
    trackingTest: String?,
    setIndexerTest: (String) -> Unit,
    setDelugeTest: (String) -> Unit,
    setTrackingTest: (String) -> Unit,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<FieldEdit?>(null) }

    fun edit(label: String, value: String, secret: Boolean = false, save: suspend (String) -> Unit) {
        editing = FieldEdit(label, value, secret, save)
    }
    fun masked(v: String, empty: String) = if (v.isBlank()) empty else "•".repeat(10)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = LocalScreenPadding.current, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionTitle(SettingsSection.HOME.title)
        GroupHeader("Météo")
        SettingsGroup {
            SettingRow(Icons.Default.Place, "Ville de la météo", settings.weatherCity.ifBlank { "Non définie" }) {
                edit("Ville de la météo", settings.weatherCity) { v -> app.settings.update { it.copy(weatherCity = v.trim()) } }
            }
        }
        GroupHeader("Ambiance")
        SettingsGroup {
            SettingToggleRow(Icons.Default.Celebration, FESTIVE_TITLE, FESTIVE_SUBTITLE, settings.festiveDecor) {
                scope.launch { app.settings.update { it.copy(festiveDecor = !it.festiveDecor) } }
            }
        }

        SectionTitle(SettingsSection.PLAYBACK.title)
        GroupHeader("Langue des vidéos")
        SettingsGroup {
            SettingToggleRow(Icons.Default.RecordVoiceOver, "Français d'abord", audioSummary(settings), settings.frenchAudio) {
                scope.launch { app.settings.update { it.copy(frenchAudio = !it.frenchAudio) } }
            }
            RowDivider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SubtitleModeChoice(settings)
                Text(subtitleSummary(settings.subtitleMode), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
        GroupHeader("Apparence des sous-titres")
        SettingsGroup {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { SubtitleLookChoices(settings) }
        }
        GroupHeader("Cache de lecture")
        SettingsGroup {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ReserveChoice(settings)
            }
        }
        GroupHeader("Épisodes à la suite")
        SettingsGroup {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StillThereChoice(settings)
            }
        }
        GroupHeader(INTRO_KEY_TITLE)
        IntroKeyGroup(settings) { save -> edit("Clé API de TheIntroDB", settings.introDbKey, secret = true, save) }
        GroupHeader("Commander la télé")
        TvLinksGroup(settings)

        SectionTitle(SettingsSection.DOWNLOADS.title)
        GroupHeader("Téléchargements auto")
        SettingsGroup {
            DownloaderToggleRow(settings)
            RowDivider()
            SettingRow(Icons.Default.Link, "Service", settings.trackingUrl.ifBlank { "Par défaut, séries limitées" }) {
                edit("Adresse de ton service (vide : service par défaut)", settings.trackingUrl) { v ->
                    val url = if (v.isBlank()) "" else RemoteConfigServer.serviceAddress(v)
                    if (url == null) setTrackingTest("Adresse invalide : elle commence par https://")
                    else app.settings.update { it.copy(trackingUrl = url, trackingUrlShared = false) }
                }
            }
            if (settings.trackingUrl.isBlank()) {
                RowDivider()
                val browser = LocalUriHandler.current
                SettingRow(Icons.Default.CloudDownload, "Créer mon service", "Gratuit, sur ton compte Cloudflare") {
                    runCatching { browser.openUri(AppSettings.CREATE_SERVICE_URL) }
                }
            }
        }
        WideButton("Tester la connexion", Icons.Default.NetworkCheck, enabled = settings.trackingReady) {
            setTrackingTest("Test en cours…")
            scope.launch {
                setTrackingTest(runCatching { app.trackingApi.list(settings).size }
                    .fold({ "Connexion réussie · $it titre(s) en téléchargement auto." }, { it.readable() }))
            }
        }
        trackingTest?.let { TestBanner(it) }

        GroupHeader(settings.indexerTitle)
        SettingsGroup {
            SettingRow(Icons.Default.Link, "Adresse", settings.indexerUrl.ifBlank { "Non définie" }) {
                edit("Adresse de l'indexeur", settings.indexerUrl) { v -> app.settings.update { it.copy(indexerUrl = v.trim()) } }
            }
            RowDivider()
            SettingRow(Icons.Default.Key, "Clé API", masked(settings.indexerApiKey, "Manquante")) {
                edit("Clé API de l'indexeur", settings.indexerApiKey, secret = true) { v -> app.settings.update { it.copy(indexerApiKey = v.trim()) } }
            }
        }
        WideButton("Tester la connexion", Icons.Default.NetworkCheck, enabled = settings.indexerReady) {
            setIndexerTest("Test en cours…")
            scope.launch {
                setIndexerTest(runCatching { app.indexer.search(settings, "test") }
                    .fold({ "Connexion réussie." }, { it.readable() }))
            }
        }
        indexerTest?.let { TestBanner(it) }
        Text(
            "La clé API de l'indexeur se génère dans ton profil, rubrique Intégrations.",
            style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
            modifier = Modifier.padding(start = 6.dp, top = 8.dp),
        )
        Spacer(Modifier.height(10.dp))
        SettingsGroup {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Version recommandée", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                Text(recommendSummary(settings.recommend), style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                Text(RECOMMEND_SCOPE, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                RecommendChoices(settings.recommend)
            }
        }

        SectionTitle(SettingsSection.SERVICES.title)
        GroupHeader("Plex")
        SettingsGroup {
            SettingRow(Icons.Default.Dns, "Serveur Plex", if (settings.plexReady) settings.plexServerName else "Aucun serveur relié", onRelinkPlex)
            if (settings.plexReady) {
                RowDivider()
                SettingRow(Icons.Default.Info, "État du serveur", "Lectures en cours, transcodage, réglages", onPlexServer)
            }
        }
        StatusBanner(
            settings.plexReady,
            if (settings.plexReady) "Relié à ${settings.plexServerName}" else "Aucun serveur relié",
            settings.plexAccountName.takeIf { settings.plexReady && it.isNotBlank() }?.let { "Compte $it" },
        )

        GroupHeader("TMDb")
        SettingsGroup {
            SettingRow(Icons.Default.Key, "Clé API", masked(settings.tmdbApiKey, "Manquante")) {
                edit("Clé API TMDb", settings.tmdbApiKey, secret = true) { v -> app.settings.update { it.copy(tmdbApiKey = v.trim()) } }
            }
        }

        GroupHeader("Deluge")
        SettingsGroup {
            SettingRow(Icons.Default.Link, "Adresse", settings.delugeUrl.ifBlank { "Non définie" }) {
                edit("Adresse de Deluge", settings.delugeUrl) { v -> app.settings.update { it.copy(delugeUrl = v.trim()) } }
            }
            RowDivider()
            SettingRow(Icons.Default.Lock, "Mot de passe", masked(settings.delugePassword, "Non défini")) {
                edit("Mot de passe Deluge", settings.delugePassword, secret = true) { v -> app.settings.update { it.copy(delugePassword = v) } }
            }
            RowDivider()
            SettingRow(Icons.Default.Movie, "Dossier des films", settings.moviesPath.ifBlank { "Dossier par défaut de Deluge" }) {
                edit("Dossier des films", settings.moviesPath) { v -> app.settings.update { it.copy(moviesPath = v.trim()) } }
            }
            RowDivider()
            SettingRow(Icons.Default.LiveTv, "Dossier des séries", settings.showsPath.ifBlank { "Dossier par défaut de Deluge" }) {
                edit("Dossier des séries", settings.showsPath) { v -> app.settings.update { it.copy(showsPath = v.trim()) } }
            }
        }
        WideButton("Tester la connexion", Icons.Default.NetworkCheck, enabled = settings.delugeReady) {
            setDelugeTest("Test en cours…")
            scope.launch {
                setDelugeTest(runCatching { app.deluge.test() }
                    .fold({ "Connexion réussie (Deluge $it)." }, { it.readable() }))
            }
        }
        delugeTest?.let { TestBanner(it) }

        SectionTitle(SettingsSection.APP.title)
        GroupHeader("Version de Homing")
        UpdateRows(settings)

        GroupHeader("Configuration")
        SettingsGroup {
            SettingRow(Icons.Default.Tune, "Refaire la configuration", "Les réglages du premier lancement, étape par étape", onSetup)
        }

        GroupHeader("Diagnostic")
        CrashLogRow()
        CrashLogRow(DiagLog.Errors)
    }

    editing?.let { fe -> SettingEditDialog(fe) { editing = null } }
}

private data class FieldEdit(
    val label: String,
    val value: String,
    val secret: Boolean = false,
    val onSave: suspend (String) -> Unit,
)

/** Titre d'une rubrique ; [GroupHeader] nomme les réglages qu'elle rassemble. */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.headlineSmall, color = Palette.Text,
        modifier = Modifier.padding(start = 6.dp, top = 24.dp),
    )
}

/** Titre de section en petit, couleur d'accent, à la façon d'un en-tête de liste groupée. */
@Composable
private fun GroupHeader(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = Palette.Beacon,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp),
    )
}

/** Carte arrondie qui regroupe des lignes de réglage. */
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.Surface), content = content)
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 72.dp).height(1.dp).background(Palette.Line))
}

/** Pastille d'icône à gauche d'une ligne : carré arrondi, teinte d'accent. */
@Composable
private fun IconTile(icon: ImageVector) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Palette.Beacon.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Palette.Beacon, modifier = Modifier.size(22.dp))
    }
}

/** Ligne « titre + valeur » cliquable (ouvre l'édition), avec chevron. */
@Composable
private fun SettingRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(22.dp))
    }
}

/** Ligne avec interrupteur (toute la ligne bascule). */
@Composable
private fun SettingToggleRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
        SwitchTrack(checked)
    }
}

/** Bandeau d'état (vert si OK, rouge sinon) avec pastille. */
@Composable
private fun StatusBanner(ok: Boolean, title: String, subtitle: String? = null) {
    val accent = if (ok) Palette.Good else Palette.Danger
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = accent)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
}

/** Bandeau de résultat d'un test : vert si la connexion a réussi, neutre pendant, rouge sinon. */
@Composable
private fun TestBanner(message: String) {
    when {
        message.startsWith("Test en cours") -> StatusBanner(true, message)
        message.startsWith("Connexion réussie") -> StatusBanner(true, message)
        else -> StatusBanner(false, message)
    }
}

/** Bouton pleine largeur, centré, avec icône. */
@Composable
private fun WideButton(text: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = if (enabled) Palette.Text else Palette.Muted.copy(alpha = 0.6f)
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Raised)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = fg)
    }
}

/** Dialogue d'édition d'un réglage, enregistré à la validation. */
@Composable
private fun SettingEditDialog(edit: FieldEdit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(edit.value) }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(edit.label, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            EditField(edit.label, value, secret = edit.secret) { value = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Enregistrer", { scope.launch { edit.onSave(value); onDismiss() } })
                PillButton("Annuler", onDismiss)
            }
        }
    }
}

private const val RECOMMEND_SCOPE = "Les téléchargements auto prennent toujours le français."

/** Critères de la version recommandée : langue, qualité, Remux. */
@Composable
private fun RecommendChoices(prefs: RecommendPrefs) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    fun save(change: (RecommendPrefs) -> RecommendPrefs) {
        scope.launch { app.settings.update { it.copy(recommend = change(it.recommend)) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChoiceRow("Langue", RecommendLanguage.entries, prefs.language, { it.label }) { choice -> save { it.copy(language = choice) } }
        ChoiceRow("Qualité préférée", RecommendQuality.entries, prefs.quality, { it.label }) { choice -> save { it.copy(quality = choice) } }
        SettingToggle(
            "Éviter les Remux", prefs.avoidRemux, { save { it.copy(avoidRemux = !it.avoidRemux) } },
            subtitle = "Copies du disque sans compression, très lourdes.",
        )
    }
}

/** Un choix parmi quelques-uns ; à l'étroit, les derniers passent à la ligne au lieu d'être coupés. */
@Composable
internal fun <T> ChoiceRow(title: String, choices: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
    val current = remember { FocusRequester() }
    FlowRow(
        // Haut et Bas arrivent sur le choix actif, pas sur le plus proche de la ligne quittée.
        Modifier.focusProperties {
            onEnter = { if (requestedFocusDirection.vertical && selected in choices) current.requestFocus() }
        }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        choices.forEach { choice ->
            // Droite s'arrête au dernier choix : sinon le focus saute dans une autre ligne, ou un autre panneau.
            val stop = if (choice == choices.last()) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier
            PillButton(label(choice), { onSelect(choice) }, modifier = if (choice == selected) stop.focusRequester(current) else stop, selected = choice == selected)
        }
    }
}

internal fun recommendSummary(prefs: RecommendPrefs): String {
    val language = when (prefs.language) {
        RecommendLanguage.FRENCH -> "En français d'abord"
        RecommendLanguage.SUBTITLED -> "En VO sous-titrée d'abord"
        RecommendLanguage.ANY -> "Dans n'importe quelle langue"
    }
    return "$language, en ${prefs.quality.label} de préférence."
}

/** Piste audio et sous-titres choisis d'office par le lecteur. */
@Composable
internal fun LanguagePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    Panel(
        "Langue des vidéos",
        "${audioSummary(settings)} ${subtitleSummary(settings.subtitleMode)}",
        extra = listOf("Un autre choix fait pendant un épisode est retenu pour toute la série."),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingToggle("Français d'abord", settings.frenchAudio, {
                scope.launch { app.settings.update { it.copy(frenchAudio = !it.frenchAudio) } }
            })
            SubtitleModeChoice(settings)
        }
    }
}

/** Police, taille, couleur et fond des sous-titres, avec un exemple. */
@Composable
private fun SubtitleLookPanel(settings: AppSettings) {
    Panel("Apparence des sous-titres", "Les sous-titres en images de certains Blu-ray et DVD gardent leur aspect.") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SubtitleLookChoices(settings) }
    }
}

@Composable
private fun SubtitleLookChoices(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val look = settings.subtitleLook
    fun save(changed: SubtitleLook) { scope.launch { app.settings.update { it.copy(subtitleLook = changed) } } }
    SubtitleSample(look)
    ChoiceRow("Police", SubtitleFont.entries, look.font, { it.label }) { save(look.copy(font = it)) }
    ChoiceRow("Taille", SubtitleSize.entries, look.size, { it.label }) { save(look.copy(size = it)) }
    ChoiceRow("Couleur", SubtitleColor.entries, look.color, { it.label }) { save(look.copy(color = it)) }
    ChoiceRow("Fond", SubtitleBackground.entries, look.background, { it.label }) { save(look.copy(background = it)) }
}

/** Miniature pendant une avance. Un appareil d'entrée de gamme ne montre que celles du serveur. */
@Composable
private fun SeekPicturesPanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val limit = if (app.lowEnd) " Sur cet appareil, seulement si le serveur Plex les prépare." else ""
    Panel("Avance et retour", "Une miniature de la scène visée, au-dessus de la barre, pendant que tu avances ou recules.$limit") {
        SettingToggle("Afficher les miniatures", settings.seekPictures, {
            scope.launch { app.settings.update { it.copy(seekPictures = !it.seekPictures) } }
        })
    }
}

/** Teste la clé de TheIntroDB et dit ce qu'il en est. */
private suspend fun introKeyCheck(app: HomingApp, key: String): String = runCatching { app.introDb.checkKey(key) }
    .fold({ "Connexion réussie. En pause au début d'un épisode, le lecteur propose « Marquer le générique »." }, { introRefusal(it, inSettings = true) })

/** Télé : clé qui permet d'envoyer les génériques manquants. Elle se saisit depuis un téléphone. */
@Composable
private fun IntroKeyPanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf<String?>(null) }
    val ready = settings.introDbKey.isNotBlank()
    Panel(
        INTRO_KEY_TITLE,
        if (ready) "Clé TheIntroDB enregistrée." else "Quand personne n'a relevé un générique, marque-le toi-même pendant une pause.",
        extra = if (ready) emptyList() else listOf("Il faut une clé TheIntroDB, gratuite. Elle se saisit dans « Depuis un téléphone »."),
    ) {
        // L'un sous l'autre : en descendant, la télécommande arrive sur « Tester », pas sur le retrait.
        if (ready) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Tester", { test = "Test en cours"; scope.launch { test = introKeyCheck(app, settings.introDbKey) } })
            PillButton("Retirer la clé", { test = null; scope.launch { app.settings.update { it.copy(introDbKey = "") } } })
        }
        test?.let { TestResult(it) }
    }
}

/** Téléphone : la même clé, saisie sur place et testée aussitôt. */
@Composable
private fun IntroKeyGroup(settings: AppSettings, onEdit: (save: suspend (String) -> Unit) -> Unit) {
    val app = LocalApp.current
    val browser = LocalUriHandler.current
    var test by remember { mutableStateOf<String?>(null) }
    SettingsGroup {
        SettingRow(Icons.Default.Key, "Clé TheIntroDB", if (settings.introDbKey.isBlank()) "Pour les marquer toi-même" else "•".repeat(10)) {
            onEdit { v ->
                app.settings.update { it.copy(introDbKey = v.trim()) }
                test = null
                if (v.isNotBlank()) { test = "Test en cours…"; test = introKeyCheck(app, v) }
            }
        }
        if (settings.introDbKey.isBlank()) {
            RowDivider()
            SettingRow(Icons.Default.Link, "Obtenir une clé", "Gratuit, sur theintrodb.org") { runCatching { browser.openUri(IntroDb.KEY_URL) } }
        }
    }
    test?.let { TestBanner(it) }
}

private const val INTRO_KEY_TITLE = "Génériques manquants"

/** Pause proposée quand les épisodes s'enchaînent sans que personne ne touche la télécommande. */
@Composable
private fun StillTherePanel(settings: AppSettings) {
    Panel("Épisodes à la suite", "Avant l'épisode suivant, Homing demande si tu regardes encore.") { StillThereChoice(settings) }
}

@Composable
private fun StillThereChoice(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    ChoiceRow("« Toujours là ? »", AppSettings.STILL_THERE_HOURS, settings.stillThereHours, { if (it == 0) "Jamais" else "Après $it h" }) { hours ->
        scope.launch { app.settings.update { it.copy(stillThereHours = hours) } }
    }
}

/** Téléphone : vidéo gardée d'avance, contre les coupures de connexion. */
@Composable
private fun ReserveChoice(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    ChoiceRow("Durée du cache", AppSettings.RESERVE_MINUTES, settings.reserveMinutes, { if (it == 0) "Désactivé" else "$it min" }) { minutes ->
        scope.launch { app.settings.update { it.copy(reserveMinutes = minutes) } }
    }
}

/** Télé : téléphones autorisés à la commander. */
@Composable
private fun PhoneLinksPanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var linking by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<RemoteLink?>(null) }
    val link = remember { FocusRequester() }
    Panel(
        "Commandes sur le téléphone", "La vidéo en cours s'affiche sur l'écran verrouillé des téléphones reliés, avec pause, avance et épisode suivant. " +
            "Les autres ne voient rien et ne commandent rien.",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // En premier : relier ou retirer un téléphone change les lignes du dessous, pas la place de ce bouton.
            PillButton("Relier un téléphone", { linking = true }, Modifier.focusRequester(link))
            settings.remoteLinks.forEach { phone -> PillButton("Retirer ${phone.name}", { removing = phone }) }
        }
    }
    removing?.let { phone ->
        ForgetLinkDialog(phone.name, onDismiss = { removing = null }) {
            removing = null
            scope.launch {
                app.settings.update { s -> s.copy(remoteLinks = s.remoteLinks.filter { it.id != phone.id }) }
                // Le bouton choisi vient de disparaître : la sélection passe à celui qui reste.
                link.requestWhenReady()
            }
        }
    }
    if (linking) PhoneLinkDialog { linking = false }
}

/** Téléphone : télés commandées depuis l'écran verrouillé. */
@Composable
private fun TvLinksGroup(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var forgetting by remember { mutableStateOf<RemoteLink?>(null) }
    var linking by remember { mutableStateOf(false) }
    SettingsGroup {
        if (settings.remoteLinks.isNotEmpty()) {
            SettingToggleRow(Icons.Default.Lock, "Sur l'écran verrouillé", "Ce que joue la télé, avec pause et avance", settings.tvControls) {
                scope.launch { app.settings.update { it.copy(tvControls = !it.tvControls) } }
            }
            RowDivider()
        }
        settings.remoteLinks.forEach { link ->
            SettingRow(Icons.Default.LiveTv, link.name, "Reliée. Toucher pour l'oublier") { forgetting = link }
            RowDivider()
        }
        SettingRow(Icons.Default.Link, "Relier une télé", "Avec le code qu'elle affiche") { linking = true }
    }
    if (linking) TvLinkDialog { linking = false }
    forgetting?.let { link ->
        ForgetLinkDialog(link.name, onDismiss = { forgetting = null }) {
            forgetting = null
            scope.launch { app.settings.update { s -> s.copy(remoteLinks = s.remoteLinks.filter { it.id != link.id }) } }
        }
    }
}

/** La télé passe à la fréquence de la vidéo pendant la lecture. */
@Composable
private fun FrameRatePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    Panel("Fluidité des films", "La télé prend la fréquence de la vidéo. L'écran peut rester noir un instant au début et à la fin.") {
        SettingToggle("Adapter la télé à la vidéo", settings.matchFrameRate, {
            scope.launch { app.settings.update { it.copy(matchFrameRate = !it.matchFrameRate) } }
        })
    }
}

@Composable
private fun SubtitleModeChoice(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    ChoiceRow("Sous-titres français", SubtitleMode.entries, settings.subtitleMode, { it.label }) { mode ->
        scope.launch { app.settings.update { it.copy(subtitleMode = mode) } }
    }
}

private fun audioSummary(settings: AppSettings) =
    if (settings.frenchAudio) "Audio en français dès qu'il existe." else "Audio par défaut du fichier."

private fun subtitleSummary(mode: SubtitleMode) = when (mode) {
    SubtitleMode.FORCED -> "Sous-titres pour les passages en langue étrangère, ou pour tout si l'audio n'est pas en français."
    SubtitleMode.ALWAYS -> "Sous-titres français toujours affichés."
    SubtitleMode.NEVER -> "Pas de sous-titres."
}

/** Bande-annonce jouée en aperçu sur l'accueil télé : son, délai de démarrage, enchaînement ou nombre de passages, et état de la touche muet. */
@Composable
private fun PreviewSoundPanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    Panel(
        "Aperçu des bandes-annonces",
        "L'aperçu démarre après ${delayLabel(settings.previewDelayMs)} sur un titre, ${if (settings.previewSound) "avec" else "sans"} le son. " +
            when {
                settings.previewChain -> "À la fin, la sélection passe au titre suivant, jusqu'à faire le tour de la rangée. " +
                    "Elle s'arrête après une demi-heure sans toucher la télécommande."
                settings.previewPlays == AppSettings.PREVIEW_ENDLESS -> "Il tourne en boucle, sans s'arrêter."
                settings.previewPlays == 1 -> "Il passe une fois."
                else -> "Il passe ${settings.previewPlays} fois de suite."
            },
        extra = listOf(
            if (RemoteKeysService.connected) "La touche muet allume et coupe le son de l'aperçu."
            else "Pour régler ce son avec la touche muet, active « Homing : touches de la télécommande » dans les réglages d'Android, rubrique Accessibilité.",
        ),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingToggle("Démarrer l'aperçu avec le son", settings.previewSound, {
                scope.launch { app.settings.update { it.copy(previewSound = !it.previewSound) } }
            })
            ChoiceRow("Délai avant l'aperçu", AppSettings.PREVIEW_DELAYS_MS, settings.previewDelayMs, ::delayLabel) { ms ->
                scope.launch { app.settings.update { it.copy(previewDelayMs = ms) } }
            }
            SettingToggle("Enchaîner les titres de la rangée", settings.previewChain, {
                scope.launch { app.settings.update { it.copy(previewChain = !it.previewChain) } }
            })
            if (!settings.previewChain) ChoiceRow(
                "Nombre de passages de suite", AppSettings.PREVIEW_PLAYS, settings.previewPlays,
                { if (it == AppSettings.PREVIEW_ENDLESS) "Infini" else "$it" },
            ) { plays ->
                scope.launch { app.settings.update { it.copy(previewPlays = plays) } }
            }
        }
    }
}

private const val FESTIVE_TITLE = "Décors de fête"
private const val FESTIVE_SUBTITLE = "Noël, Nouvel An, 14 juillet, Halloween : les jours de fête, Homing se décore tout seul, puis reprend son aspect habituel."

@Composable
private fun FestivePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    Panel(FESTIVE_TITLE, FESTIVE_SUBTITLE) {
        SettingToggle("Afficher les décors", settings.festiveDecor, {
            scope.launch { app.settings.update { it.copy(festiveDecor = !it.festiveDecor) } }
        })
    }
}

/** Télé seulement : préférences communes à toutes les télés du compte, ou propres à celle-ci. */
@Composable
private fun SharedPrefsPanel(settings: AppSettings) {
    val app = LocalApp.current
    Panel(
        "Préférences de tes télés",
        "Un changement fait sur une télé suit sur les autres télés du même compte Plex.",
        extra = listOf("Les comptes, les applications et les réglages du son restent propres à chaque télé."),
    ) {
        SettingToggle("Mêmes préférences sur toutes mes télés", settings.prefsShared, {
            app.scope.launch {
                app.settings.update { if (it.prefsShared) it.copy(prefsShared = false) else it.joinSharedPrefs() }
                app.sharedPrefs.sync()
            }
        }, subtitle = if (settings.prefsShared) null else "Cette télé garde ses propres préférences.")
    }
}

/** « 5 s », « 2,5 s ». */
internal fun delayLabel(ms: Int): String =
    (if (ms % 1000 == 0) "${ms / 1000}" else "${ms / 1000},${ms % 1000 / 100}") + " s"

/** Quel appareil télécharge les médias suivis ; rien d'affirmé tant que le service n'a pas répondu. */
@Composable
private fun downloaderStatus(settings: AppSettings): String {
    val app = LocalApp.current
    val answer by produceState<Result<RemoteDownloader?>?>(null, settings.downloaderDevice, settings.trackingReady) {
        value = if (settings.trackingReady) runCatching { app.trackingApi.downloader(settings) } else Result.success(null)
    }
    val downloader = answer?.getOrNull()
    return when {
        settings.downloaderDevice -> "Cet appareil lance les téléchargements auto de ton compte."
        answer == null -> "Vérification en cours."
        downloader != null && downloader.deviceId != settings.clientId -> "Piloté par ${downloader.deviceLabel?.takeIf { it.isNotBlank() } ?: "un autre appareil"}."
        else -> "Aucun appareil ne lance les téléchargements auto de ce compte."
    }
}

/** Ligne interrupteur « pilote des téléchargements » (version téléphone de [DownloaderToggle]). */
@Composable
private fun DownloaderToggleRow(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val subtitle = downloaderStatus(settings)
    SettingToggleRow(Icons.Default.CloudDownload, "Lancer depuis cet appareil", subtitle, settings.downloaderDevice) {
        scope.launch {
            app.settings.update { it.copy(downloaderDevice = !it.downloaderDevice) }
            app.syncDownloader()
        }
    }
}

/** Launcher ou app seule : Homing comme écran d'accueil de la télé, tant qu'un autre peut prendre le relais. */
@Composable
private fun HomeRolePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val role = remember { HomeRole(context.applicationContext) }
    // Relu à chaque retour sur l'écran : le choix a pu changer dans les réglages d'Android.
    var refresh by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    // La relecture peut remplacer l'interrupteur par un bouton : la sélection doit alors rester dans le panneau.
    var keepFocus by remember { mutableStateOf(false) }
    val controls = remember { FocusRequester() }
    LifecycleResumeEffect(role) {
        keepFocus = focused
        refresh++
        onPauseOrDispose { }
    }
    val offered = remember(refresh) { role.offered }
    val current = remember(refresh) { role.current }
    val others = remember(refresh) { role.others() }
    val imposed = imposedHome(others)
    // Homing passe devant l'accueil imposé, par le service qui écoute la touche Accueil.
    val replacing = imposed != null && settings.homeOverride
    val allowed = remember(refresh) { RemoteKeysService.connected }
    // Nommé seulement quand il n'y a pas de doute sur l'écran d'accueil utilisé.
    val next = imposed ?: others.singleOrNull()
    var message by remember { mutableStateOf<String?>(null) }
    // Le panneau entier reste visible : l'explication d'un refus s'affiche sous l'interrupteur.
    val whole = remember { BringIntoViewRequester() }
    LaunchedEffect(focused, refresh) {
        withFrameNanos { }
        if (keepFocus && !focused) runCatching { controls.requestFocus() }
        keepFocus = false
        if (!focused) return@LaunchedEffect
        whole.bringIntoView()
    }
    // Réglages rouverts après le passage en app seule : on revient sur l'interrupteur qu'on vient de changer.
    LaunchedEffect(Unit) {
        if (!app.showHomeRole) return@LaunchedEffect
        app.showHomeRole = false
        // Après l'enveloppe, qui place d'abord la sélection en haut de l'écran.
        repeat(5) { withFrameNanos { } }
        runCatching { controls.requestFocus() }
    }
    Box(Modifier.bringIntoViewRequester(whole).onFocusChanged { focused = it.hasFocus }) {
        Panel(
            "Écran d'accueil",
            when {
                current -> "Homing est l'écran d'accueil de ta télé."
                replacing && allowed -> "Homing est l'écran d'accueil de ta télé, à la place de ${imposed?.label}."
                replacing -> "Il reste une étape : active « Homing : touches de la télécommande » dans les réglages d'Android, rubrique Accessibilité."
                !offered || imposed != null -> next?.let { "L'écran d'accueil de ta télé est ${it.label}. Homing s'ouvre comme une app." } ?: "Homing s'ouvre comme une app."
                else -> "Un autre écran d'accueil est utilisé. Choisis Homing pour le remplacer."
            },
            message,
        ) {
            Column(Modifier.focusRequester(controls).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (imposed != null) {
                    // Un seul bouton, dont le texte change : la sélection y reste.
                    PillButton(if (replacing) "Revenir à ${imposed.label}" else "Remplacer ${imposed.label} par Homing", {
                        if (!replacing) role.offer()
                        scope.launch {
                            app.settings.update { it.copy(homeOverride = !replacing) }
                            refresh++
                        }
                    })
                    if (replacing && !allowed) {
                        PillButton("Ouvrir les réglages d'Android", {
                            if (!role.openAccessibility()) message = "Ouvre les réglages d'Android depuis l'accueil de l'appareil."
                        })
                    }
                } else {
                    SettingToggle("Utiliser Homing comme écran d'accueil", offered, {
                        message = when {
                            !offered -> { role.offer(); null }
                            role.withdrawFrom(activity) -> null
                            else -> "Impossible pour l'instant : ta télé n'a pas d'autre écran d'accueil. Réactive d'abord celui d'origine."
                        }
                        refresh++
                    })
                }
                if (imposed == null && offered && !current) {
                    PillButton("Choisir l'écran d'accueil", {
                        if (!role.openChooser()) message = "Appuie sur la touche Accueil de la télécommande, puis choisis Homing si la télé te le demande."
                    })
                }
            }
        }
    }
}

private fun trackingService(s: AppSettings) =
    if (s.trackingUrl.isBlank()) "Service par défaut, nombre de séries limité. Le tien se branche depuis le téléphone."
    else "Ton service : ${s.trackingUrl.substringAfter("://")}"

/** Version installée, recherche d'une plus récente et installation. */
@Composable
private fun UpdatePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsStateWithLifecycle()
    val testBuild = app.apkInstaller.testBuild
    val installable = state.release != null && !testBuild
    var showing by remember { mutableStateOf(false) }
    if (showing) UpdateDialog(onClose = { showing = false })
    Panel(
        "Version de Homing",
        "Version ${BuildConfig.VERSION_NAME}. ${updateStatus(state, testBuild)}",
        state.error,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Un seul bouton, dont le texte change : la sélection y reste.
            PillButton(if (installable) "Voir la mise à jour" else "Rechercher une mise à jour", {
                if (installable) showing = true
                else if (!state.busy) app.scope.launch { app.updater.check(byUser = true) }
            })
            if (!testBuild) SettingToggle(
                "Préparer les mises à jour automatiquement",
                settings.autoUpdate,
                {
                    scope.launch {
                        val on = app.settings.update { it.copy(autoUpdate = !it.autoUpdate) }.autoUpdate
                        if (on) app.scope.launch { app.prepareUpdate() }
                    }
                },
                subtitle = "Homing les cherche et les télécharge. Tu choisis quand les installer.",
            )
        }
    }
}

/** Version téléphone de [UpdatePanel]. */
@Composable
private fun UpdateRows(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsStateWithLifecycle()
    val testBuild = app.apkInstaller.testBuild
    val installable = state.release != null && !testBuild
    StatusBanner(state.error == null, "Version ${BuildConfig.VERSION_NAME}", state.error ?: updateStatus(state, testBuild))
    if (installable) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReleaseNotes(state.release?.notes.orEmpty(), lines = 2)
            Text(installHint(app.apkInstaller.allowed), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
    WideButton(if (installable) installLabel(state) else "Rechercher une mise à jour", Icons.Default.SystemUpdateAlt, enabled = !state.busy) {
        app.scope.launch { if (installable) app.updater.install() else app.updater.check(byUser = true) }
    }
    if (!testBuild) {
        Spacer(Modifier.height(10.dp))
        SettingsGroup {
            SettingToggleRow(Icons.Default.CloudDownload, "Préparer les mises à jour", "Homing les cherche et les télécharge. Tu choisis quand les installer.", settings.autoUpdate) {
                scope.launch {
                    val on = app.settings.update { it.copy(autoUpdate = !it.autoUpdate) }.autoUpdate
                    if (on) app.scope.launch { app.prepareUpdate() }
                }
            }
        }
    }
}

private fun trackingStatus(s: AppSettings) = when {
    s.plexAccountId.isBlank() -> "Compte Plex inconnu : relie Plex pour désigner le propriétaire"
    else -> "Relié · compte ${s.plexAccountName.ifBlank { s.plexAccountId }}"
}

/**
 * Interrupteur « pilote des téléchargements ». Au basculement, (dé)déclare l'appareil au service pour
 * que les autres sachent lequel s'en charge. Quand il est éteint, affiche « Piloté par … » (l'appareil
 * déclaré pour ce compte), ou prévient si aucun ne pilote.
 */
@Composable
private fun DownloaderToggle(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val subtitle = downloaderStatus(settings)
    SettingToggle(
        "Lancer depuis cet appareil",
        settings.downloaderDevice,
        {
            scope.launch {
                app.settings.update { it.copy(downloaderDevice = !it.downloaderDevice) }
                app.syncDownloader()
            }
        },
        subtitle = subtitle,
    )
}

@Composable
internal fun EditField(label: String, value: String, secret: Boolean = false, keyboard: KeyboardOptions = KeyboardOptions.Default, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        // Sans ça, le clavier affiche une clé ou un mot de passe dans ses suggestions, et peut le retenir.
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else keyboard,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text,
            focusedBorderColor = Palette.Focus,
            unfocusedBorderColor = Palette.Muted,
            focusedLabelColor = Palette.Focus,
            unfocusedLabelColor = Palette.Muted,
            cursorColor = Palette.Focus,
        ),
    )
}

@Composable
private fun Panel(title: String, status: String, result: String? = null, extra: List<String> = emptyList(), action: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(18.dp)).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
        Text(status, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
        extra.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted) }
        action()
        result?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Text) }
    }
}

/** Résultat d'un test, amené à l'écran dès qu'il change : son bouton peut être tout en bas. */
@Composable
private fun TestResult(text: String) {
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(text) {
        withFrameNanos { }
        place.bringIntoView()
    }
    Text(text, Modifier.bringIntoViewRequester(place).padding(bottom = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
}

/** Résumé d'un journal : nombre d'entrées et date de la dernière. */
private fun logSummary(entries: List<CrashLog.Entry>, which: DiagLog): String {
    val e = if (which.feminine) "e" else ""
    val last = entries.lastOrNull()?.header?.substringBefore(" · ")
    return when (entries.size) {
        0 -> "Aucun$e ${which.noun} enregistré$e"
        1 -> "1 ${which.noun} · $last"
        else -> "${entries.size} ${which.noun}s · ${if (which.feminine) "dernière" else "dernier"} le $last"
    }
}

/** Les deux journaux de diagnostic : plantages (exceptions non rattrapées) et erreurs rattrapées. */
private enum class DiagLog(val title: String, val noun: String, val feminine: Boolean) {
    Crashes("Journal de plantages", "plantage", false),
    Errors("Journal d'erreurs", "erreur", true),
}

private fun io.github.gmalfray.homing.HomingApp.log(which: DiagLog) = when (which) {
    DiagLog.Crashes -> crashLog
    DiagLog.Errors -> errorLog
}

/** Carte télé d'un journal : afficher le détail ou l'effacer. */
@Composable
private fun CrashLogPanel(which: DiagLog = DiagLog.Crashes) {
    val app = LocalApp.current
    val log = app.log(which)
    // Lu sur le disque hors du fil de l'interface : l'écran s'affiche sans l'attendre.
    var entries by remember { mutableStateOf(emptyList<CrashLog.Entry>()) }
    LaunchedEffect(log) { entries = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { log.entries() } }
    var showing by remember { mutableStateOf(false) }
    Panel(which.title, logSummary(entries, which)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Afficher", { showing = true }, enabled = entries.isNotEmpty())
            PillButton("Effacer", { log.clear(); entries = emptyList() }, enabled = entries.isNotEmpty(), danger = true)
        }
    }
    if (showing) CrashLogDialog(which.title, entries) { showing = false }
}

/** Ligne téléphone d'un journal (le dialogue propose l'effacement). */
@Composable
private fun CrashLogRow(which: DiagLog = DiagLog.Crashes) {
    val app = LocalApp.current
    val log = app.log(which)
    // Lu sur le disque hors du fil de l'interface : l'écran s'affiche sans l'attendre.
    var entries by remember { mutableStateOf(emptyList<CrashLog.Entry>()) }
    LaunchedEffect(log) { entries = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { log.entries() } }
    var showing by remember { mutableStateOf(false) }
    SettingsGroup {
        SettingRow(Icons.Default.BugReport, which.title, logSummary(entries, which)) {
            if (entries.isNotEmpty()) showing = true
        }
    }
    if (showing) CrashLogDialog(which.title, entries, onClear = { log.clear(); entries = emptyList() }) { showing = false }
}

/** Détail d'un journal, l'entrée la plus récente en premier. */
@Composable
private fun CrashLogDialog(title: String, entries: List<CrashLog.Entry>, onClear: (() -> Unit)? = null, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            val reading = remember { FocusRequester() }
            LaunchedEffect(Unit) { reading.requestWhenReady() }
            Column(
                Modifier.weight(1f, fill = false).focusRequester(reading).remoteScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                entries.asReversed().forEach { e ->
                    Text(e.header, style = MaterialTheme.typography.titleSmall, color = Palette.Beacon)
                    Text(e.body.lines().take(12).joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Fermer", onDismiss)
                if (onClear != null) PillButton("Effacer", { onClear(); onDismiss() }, danger = true)
            }
        }
    }
}
