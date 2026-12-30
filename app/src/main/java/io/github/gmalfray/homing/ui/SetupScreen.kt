package io.github.gmalfray.homing.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.gmalfray.homing.HomeRole
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.RemoteConfigServer
import io.github.gmalfray.homing.data.SetupStep
import io.github.gmalfray.homing.data.indexer.RecommendLanguage
import io.github.gmalfray.homing.data.indexer.RecommendQuality
import io.github.gmalfray.homing.data.media.RemoteKeysService
import io.github.gmalfray.homing.data.playback.SubtitleMode
import io.github.gmalfray.homing.data.plex.PlexResource
import io.github.gmalfray.homing.imposedHome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Assistant de premier lancement : Plex, téléchargements, langue et qualité, écran d'accueil (télé seulement), puis
 * un récapitulatif. Seul Plex est obligatoire. L'étape est enregistrée : interrompu, l'assistant reprend où il en
 * était. [again] : rouvert depuis les Réglages, il repart du début et ne change rien à cet état.
 */
@Composable
fun SetupScreen(settings: AppSettings, onDone: () -> Unit, onLeave: () -> Unit, canPostpone: Boolean = false, again: Boolean = false) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val isTv = !LocalIsPhone.current
    var step by rememberSaveable { mutableStateOf(if (again) SetupStep.WELCOME else settings.setupStep) }

    fun go(to: SetupStep) {
        if (again) {
            if (to == SetupStep.DONE) onDone() else step = to
            return
        }
        scope.launch {
            app.settings.update { it.copy(setupStep = to) }
            if (to == SetupStep.DONE) onDone() else step = to
        }
    }
    // Au doigt, le clavier réduit la page au lieu de la pousser : les boutons du bas restent atteignables.
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        if (!isTv) window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        // Pousser la page est ce qu'Android fait ailleurs dans l'app. Remettre « non précisé » ne l'y ramènerait pas.
        onDispose { if (!isTv) window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN) }
    }
    val next = { go(step.next(isTv)) }
    val back = { step.previous(isTv)?.let { go(it) } ?: onLeave() }
    BackHandler { back() }
    LaunchedEffect(Unit) {
        app.firstContentReady.value = true
        // Posé par AppOnlyActivity, qui a pu rouvrir l'assistant : il ne concerne que les Réglages.
        app.showHomeRole = false
    }

    when (step) {
        SetupStep.WELCOME -> WelcomeStep(isTv, onNext = next, onPostpone = onLeave.takeIf { canPostpone })
        SetupStep.PLEX -> PlexStep(settings, onNext = next, onBack = back, onLinked = {
            if (!again) app.scope.launch { app.keepCurrentDownloader(); app.syncDownloader() }
        })
        SetupStep.DOWNLOADS -> if (isTv) TvDownloadsStep(settings, next, back) else PhoneDownloadsStep(settings, next, back)
        SetupStep.LANGUAGE -> LanguageStep(settings, next, back)
        SetupStep.HOME -> HomeStep(settings, next, back)
        SetupStep.SUMMARY, SetupStep.DONE -> SummaryStep(settings, isTv, again, onNext = { go(SetupStep.DONE) })
    }
}

/** Liaison de Plex seule : « Changer de serveur » dans les Réglages. */
@Composable
fun PlexLinkScreen(settings: AppSettings, onDone: () -> Unit) {
    val app = LocalApp.current
    LaunchedEffect(Unit) { app.firstContentReady.value = true }
    PlexStep(settings, onNext = onDone, onBack = null, onLinked = {}, alone = true)
}

/** Cadre commun : logo et progression en haut, contenu au milieu, boutons en bas. Le contenu défile s'il dépasse. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepFrame(step: SetupStep?, actions: @Composable () -> Unit, content: @Composable () -> Unit) {
    val isPhone = LocalIsPhone.current
    val padding = LocalScreenPadding.current
    Column(
        Modifier.fillMaxSize().background(Palette.Night)
            .then(if (isPhone) Modifier.systemBarsPadding().imePadding() else Modifier)
            .padding(horizontal = padding, vertical = if (isPhone) 16.dp else 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Logo(34.dp)
            Text("Homing", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            Spacer(Modifier.weight(1f))
            val numbered = SetupStep.numbered(isTv = !isPhone)
            val index = numbered.indexOf(step)
            if (index >= 0) {
                Text("Étape ${index + 1} sur ${numbered.size}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(end = 4.dp))
                numbered.indices.forEach {
                    Box(Modifier.width(if (isPhone) 18.dp else 34.dp).height(5.dp).background(if (it <= index) Palette.Beacon else Palette.Line, CircleShape))
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = if (isPhone) Alignment.TopStart else Alignment.CenterStart) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun Logo(size: Dp) = HomingLogo(Modifier.size(size))

@Composable
private fun StepTitle(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium, color = Palette.Text)

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)

/** Le bouton qui fait avancer. Au doigt, sans sélection pour le montrer, son texte est en ambre. */
@Composable
private fun NextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    PillButton(text, onClick, modifier, selected = LocalIsPhone.current)

/** Sélection de départ d'une étape. Au doigt, rien n'est sélectionné. */
@Composable
private fun rememberFirstFocus(vararg keys: Any?): FocusRequester {
    val focus = remember { FocusRequester() }
    val isPhone = LocalIsPhone.current
    LaunchedEffect(*keys) { if (!isPhone) focus.requestWhenReady() }
    return focus
}

@Composable
private fun WelcomeStep(isTv: Boolean, onNext: () -> Unit, onPostpone: (() -> Unit)?) {
    val focus = rememberFirstFocus()
    Column(
        Modifier.fillMaxSize().background(Palette.Night).padding(LocalScreenPadding.current),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Logo(120.dp)
        Text("Bienvenue dans Homing", style = MaterialTheme.typography.displaySmall, color = Palette.Text, textAlign = TextAlign.Center)
        Text(
            if (isTv) "Quatre étapes pour préparer ta télé. Seule la première, Plex, est obligatoire.\nGarde ton téléphone à portée de main."
            else "Trois étapes pour préparer Homing. Seule la première, Plex, est obligatoire.",
            style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NextButton("Commencer", onNext, Modifier.focusRequester(focus))
            if (onPostpone != null) PillButton("Plus tard", onPostpone)
        }
    }
}

/**
 * Liaison du compte Plex par code, puis choix du serveur. Déjà relié, l'étape le dit et propose de changer. [alone] :
 * hors de l'assistant, on demande un code tout de suite.
 */
@Composable
private fun PlexStep(settings: AppSettings, onNext: () -> Unit, onBack: (() -> Unit)?, onLinked: () -> Unit, alone: Boolean = false) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val isPhone = LocalIsPhone.current
    var linking by rememberSaveable { mutableStateOf(alone || !settings.plexReady) }
    var code by remember { mutableStateOf<String?>(null) }
    var servers by remember { mutableStateOf<List<PlexResource>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    fun choose(server: PlexResource) {
        scope.launch {
            status = "Connexion à ${server.name}"
            val clientId = app.settings.current().clientId
            val url = app.plexAuth.reachableUrl(server, clientId)
            if (url == null) {
                status = "${server.name} ne répond sur aucune de ses adresses. L'accès distant est-il activé sur le serveur ?"
                return@launch
            }
            app.settings.update { it.copy(plexServerName = server.name, plexServerUrl = url, plexServerToken = server.accessToken.orEmpty()) }
            onLinked()
            onNext()
        }
    }

    LaunchedEffect(attempt, linking) {
        if (!linking) return@LaunchedEffect
        code = null
        servers = null
        status = null
        runCatching {
            val clientId = app.settings.current().clientId
            val pin = app.plexAuth.createPin(clientId)
            code = pin.code
            // Le code reste valable une quinzaine de minutes.
            var token: String? = null
            repeat(400) {
                if (token == null) {
                    delay(2000)
                    token = runCatching { app.plexAuth.pollPin(pin.id, clientId) }.getOrNull()
                }
            }
            val accountToken = token ?: error("Le code a expiré.")
            app.settings.update { it.copy(plexAccountToken = accountToken) }
            app.watchlist.forget()
            // Identité du compte Plex : sert de propriétaire pour le suivi centralisé des séries.
            runCatching {
                val user = app.plexAuth.account(accountToken, clientId)
                app.settings.update {
                    it.copy(
                        plexAccountId = user.id.toString(),
                        plexAccountName = user.displayName,
                        plexAccountAvatar = user.thumb,
                    )
                }
            }
            val found = app.plexAuth.servers(accountToken, clientId)
            servers = found
            if (found.size == 1) choose(found.first())
        }.onFailure {
            if (it is CancellationException) throw it
            status = it.readable()
        }
    }

    val found = servers
    val choosing = found != null && found.size > 1
    val focus = rememberFirstFocus(choosing, linking)
    StepFrame(
        SetupStep.PLEX.takeUnless { alone },
        actions = {
            if (onBack != null) PillButton("Retour", onBack)
            if (linking) PillButton("Nouveau code", { attempt++ }, if (choosing) Modifier else Modifier.focusRequester(focus))
            else {
                NextButton("Continuer", onNext, Modifier.focusRequester(focus))
                PillButton("Changer de compte", { linking = true })
            }
        },
    ) {
        when {
            !linking -> {
                StepTitle("Ton compte Plex est relié")
                StatusLine(CheckState.OK, settings.plexServerName, settings.plexAccountName.ifBlank { null }?.let { "Compte $it" })
            }
            found != null && found.isEmpty() -> {
                StepTitle("Aucun serveur Plex")
                Note("Aucun serveur n'est rattaché à ce compte. Demande un nouveau code pour en essayer un autre.")
            }
            found != null -> {
                StepTitle(if (choosing) "Quel serveur veux-tu utiliser ?" else "Compte Plex relié")
                if (choosing) found.forEachIndexed { i, server ->
                    PillButton(server.name, { choose(server) }, if (i == 0) Modifier.focusRequester(focus) else Modifier)
                }
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StepTitle("Relie ton compte Plex")
                    Note(if (isPhone) "Ouvre plex.tv/link dans un navigateur, puis saisis ce code :" else "Scanne le code avec ton téléphone, ou ouvre plex.tv/link sur un ordinateur, puis saisis :")
                    // Hauteur gardée pendant la demande : la page ne saute pas quand le code arrive.
                    Text(
                        code ?: " ",
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 80.sp, lineHeight = 92.sp, letterSpacing = 12.sp),
                        color = Palette.Text, maxLines = 1,
                    )
                    if (status == null) Waiting(if (code == null) "Demande d'un code à Plex" else "L'écran avance tout seul dès que le code est validé.")
                }
                if (!isPhone) QrCode("https://plex.tv/link", modifier = Modifier.clip(RoundedCornerShape(14.dp)), size = 210.dp)
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Palette.Text) }
    }
}

@Composable
private fun Waiting(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), color = Palette.Beacon, trackColor = Palette.Line, strokeWidth = 3.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
    }
}

private enum class CheckState { NONE, RUNNING, OK, FAILED }

private data class Check(val state: CheckState, val text: String)

/** Connexions réussies pendant ce lancement, par réglage : l'étape suivante et le résumé ne les retestent pas. */
private val passedChecks = java.util.concurrent.ConcurrentHashMap<String, Long>()

/** Une connexion qui vient de réussir n'est pas retestée pendant 10 minutes. */
private const val CHECK_FRESH_MS = 10 * 60_000L

/**
 * Teste une connexion dès qu'elle est réglée, puis à chaque changement de [setting] ou de [attempt]. Une connexion
 * qui a réussi avec ces mêmes réglages n'est pas retestée : chaque test interroge l'indexeur ou la seedbox.
 */
@Composable
private fun rememberCheck(ready: Boolean, missing: String, setting: String, attempt: Int, test: suspend () -> Unit): Check {
    val passed = ready && System.currentTimeMillis() - (passedChecks[setting] ?: 0L) < CHECK_FRESH_MS
    val initial = when {
        passed -> Check(CheckState.OK, "Connexion réussie")
        ready -> Check(CheckState.RUNNING, "Test en cours")
        else -> Check(CheckState.NONE, missing)
    }
    return produceState(initial, ready, setting, attempt) {
        value = initial
        if (ready && !passed) value = runCatching { test() }.fold({
            passedChecks[setting] = System.currentTimeMillis()
            Check(CheckState.OK, "Connexion réussie")
        }, {
            if (it is CancellationException) throw it
            Check(CheckState.FAILED, it.readable())
        })
    }.value
}

@Composable
private fun StatusLine(state: CheckState, title: String, detail: String?) {
    Row(
        Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (state) {
            CheckState.RUNNING -> CircularProgressIndicator(Modifier.size(22.dp), color = Palette.Beacon, trackColor = Palette.Line, strokeWidth = 3.dp)
            CheckState.OK -> Icon(Icons.Default.CheckCircle, null, tint = Palette.Good, modifier = Modifier.size(24.dp))
            CheckState.FAILED -> Icon(Icons.Default.Error, null, tint = Palette.Danger, modifier = Modifier.size(24.dp))
            CheckState.NONE -> Icon(Icons.Default.RadioButtonUnchecked, null, tint = Palette.Muted, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (state == CheckState.FAILED) Palette.Danger else Palette.Muted)
        }
    }
}

@Composable
private fun indexerCheck(settings: AppSettings, missing: String, attempt: Int): Check {
    val app = LocalApp.current
    return rememberCheck(settings.indexerReady, missing, "indexer|${settings.indexerUrl}|${settings.indexerApiKey.hashCode()}", attempt) { app.indexer.search(settings, "test") }
}

@Composable
private fun delugeCheck(settings: AppSettings, missing: String, attempt: Int): Check {
    val app = LocalApp.current
    return rememberCheck(settings.delugeReady, missing, "deluge|${settings.delugeUrl}|${settings.delugePassword.hashCode()}", attempt) { app.deluge.test() }
}

@Composable
private fun DownloadsActions(settings: AppSettings, failed: Boolean, onRetry: () -> Unit, onNext: () -> Unit, onBack: () -> Unit) {
    val focus = rememberFirstFocus()
    PillButton("Retour", onBack)
    // Un seul bouton, dont le texte change : la sélection y reste.
    PillButton(if (settings.indexerReady || settings.delugeReady) "Continuer" else "Passer cette étape", onNext, Modifier.focusRequester(focus))
    // Ce bouton disparaît pendant le test : la sélection passe d'abord sur « Continuer ».
    if (failed) PillButton("Tester à nouveau", { runCatching { focus.requestFocus() }; onRetry() })
}

/** Indexeur et Deluge, saisis sur le téléphone par la même page que les Réglages. */
@Composable
private fun TvDownloadsStep(settings: AppSettings, onNext: () -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val server = remember { RemoteConfigServer(app.settings) }
    val address = remember { RemoteConfigServer.localAddress() }
    DisposableEffect(server) {
        server.start(app.scope)
        onDispose { server.stop() }
    }
    var attempt by remember { mutableIntStateOf(0) }
    val indexer = indexerCheck(settings, "En attente du téléphone", attempt)
    val deluge = delugeCheck(settings, "En attente du téléphone", attempt)
    StepFrame(
        SetupStep.DOWNLOADS,
        actions = { DownloadsActions(settings, indexer.state == CheckState.FAILED || deluge.state == CheckState.FAILED, { attempt++ }, onNext, onBack) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StepTitle("Active les téléchargements")
                Note("Scanne le code et remplis la page sur ton téléphone, relié au même Wi-Fi. Homing teste chaque connexion dès que tu enregistres.")
                StatusLine(indexer.state, "Indexeur", indexer.text)
                StatusLine(deluge.state, "Deluge", deluge.text)
                Text("Sans indexeur ni Deluge, Homing lit ta bibliothèque Plex.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
            if (address == null) {
                Text(
                    "La télé n'a pas d'adresse sur le réseau local : vérifie sa connexion.",
                    Modifier.width(210.dp), style = MaterialTheme.typography.bodyLarge, color = Palette.Danger,
                )
            } else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrCode("http://$address:${RemoteConfigServer.PORT}/?pin=${server.pin}", modifier = Modifier.clip(RoundedCornerShape(14.dp)), size = 180.dp)
                Text("http://$address:${RemoteConfigServer.PORT}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                Text("Code : ${server.pin.chunked(3).joinToString(" ")}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
    }
}

/** Sur téléphone, on saisit directement dans les champs. Ils s'enregistrent en testant ou en continuant. */
@Composable
private fun PhoneDownloadsStep(settings: AppSettings, onNext: () -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var indexerUrl by rememberSaveable { mutableStateOf(settings.indexerUrl) }
    var indexerKey by rememberSaveable { mutableStateOf(settings.indexerApiKey) }
    var delugeUrl by rememberSaveable { mutableStateOf(settings.delugeUrl) }
    var delugePassword by rememberSaveable { mutableStateOf(settings.delugePassword) }
    var attempt by remember { mutableIntStateOf(0) }
    val indexer = indexerCheck(settings, "Adresse et clé API à saisir", attempt)
    val deluge = delugeCheck(settings, "Adresse à saisir", attempt)
    fun save(then: () -> Unit) {
        scope.launch {
            app.settings.update { it.copy(indexerUrl = indexerUrl, indexerApiKey = indexerKey, delugeUrl = delugeUrl, delugePassword = delugePassword) }
            then()
        }
    }
    val filled = indexerKey.isNotBlank() || delugeUrl.isNotBlank()
    StepFrame(
        SetupStep.DOWNLOADS,
        actions = {
            PillButton("Retour", onBack)
            PillButton("Tester", { save { attempt++ } }, enabled = filled)
            NextButton(if (filled) "Continuer" else "Passer", { save(onNext) })
        },
    ) {
        StepTitle("Active les téléchargements")
        Note("Facultatif. Sans indexeur ni Deluge, Homing lit ta bibliothèque Plex.")
        StatusLine(indexer.state, "Indexeur", indexer.text)
        EditField("Adresse de l'indexeur", indexerUrl) { indexerUrl = it }
        EditField("Clé API de l'indexeur", indexerKey, secret = true) { indexerKey = it }
        StatusLine(deluge.state, "Deluge", deluge.text)
        EditField("Adresse de l'interface web de Deluge", delugeUrl) { delugeUrl = it }
        EditField("Mot de passe de Deluge", delugePassword, secret = true) { delugePassword = it }
    }
}

@Composable
private fun LanguageStep(settings: AppSettings, onNext: () -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val focus = rememberFirstFocus()
    fun save(change: (AppSettings) -> AppSettings) { scope.launch { app.settings.update(change) } }
    StepFrame(SetupStep.LANGUAGE, actions = {
        PillButton("Retour", onBack)
        NextButton("Continuer", onNext, Modifier.focusRequester(focus))
    }) {
        StepTitle(if (settings.indexerReady) "Langue et qualité" else "Langue des vidéos")
        StepChoice("Piste audio", listOf(true, false), settings.frenchAudio, { if (it) "Français d'abord" else "Celle du fichier" }) { v -> save { it.copy(frenchAudio = v) } }
        StepChoice("Sous-titres français", SubtitleMode.entries, settings.subtitleMode, { it.label }) { v -> save { it.copy(subtitleMode = v) } }
        // Sans indexeur, il n'y a rien à télécharger.
        if (settings.indexerReady) {
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Palette.Line))
            StepChoice("Version à télécharger", RecommendLanguage.entries, settings.recommend.language, { it.label }) { v -> save { it.copy(recommend = it.recommend.copy(language = v)) } }
            StepChoice("Qualité préférée", RecommendQuality.entries, settings.recommend.quality, { it.label }) { v -> save { it.copy(recommend = it.recommend.copy(quality = v)) } }
        }
    }
}

/** Sur télé, l'intitulé à gauche et les choix à droite ; sur téléphone, les choix passent dessous. */
@Composable
private fun <T> StepChoice(title: String, choices: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    if (LocalIsPhone.current) return ChoiceRow(title, choices, selected, label, onSelect)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
        choices.forEachIndexed { i, choice ->
            val stop = Modifier.focusProperties {
                if (i == 0) left = FocusRequester.Cancel
                if (i == choices.lastIndex) right = FocusRequester.Cancel
            }
            PillButton(label(choice), { onSelect(choice) }, stop, selected = choice == selected)
        }
    }
}

/** Homing en écran d'accueil ou en app, puis la ville de la météo. Le choix s'applique en continuant. */
@Composable
private fun HomeStep(settings: AppSettings, onNext: () -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val role = remember { HomeRole(context.applicationContext) }
    // Relu à chaque retour sur l'écran : l'autorisation a pu être donnée dans les réglages d'Android.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(role) {
        refresh++
        onPauseOrDispose { }
    }
    val others = remember(refresh) { role.others() }
    val imposed = imposedHome(others)
    val current = remember(refresh) { role.current }
    val allowed = remember(refresh) { RemoteKeysService.connected }
    var asHome by rememberSaveable { mutableStateOf(if (imposed != null) settings.homeOverride else role.offered) }
    var message by remember { mutableStateOf<String?>(null) }
    var editCity by remember { mutableStateOf(false) }
    val focus = rememberFirstFocus()
    // La ville est seule au bout de sa ligne : sans ces chemins, Haut et Bas sauteraient la ville ou le bouton d'Android.
    val city = remember { FocusRequester() }
    val android = remember { FocusRequester() }
    val androidButton = Modifier.focusRequester(android).focusProperties { down = city }
    val needsAccess = asHome && imposed != null && !allowed
    val needsChoice = others.isNotEmpty() && asHome && imposed == null && !current

    fun apply() {
        scope.launch {
            if (asHome) role.offer()
            if (imposed != null) app.settings.update { it.copy(homeOverride = asHome) }
            else if (!asHome && role.offered) {
                // Ouvert par le launcher, Homing doit se rouvrir dans une tâche neuve : il y reprend au récapitulatif.
                val reopens = activity?.isTaskRoot == false
                if (reopens) app.settings.update { it.copy(setupStep = SetupStep.SUMMARY) }
                if (role.withdrawFrom(activity) && reopens) return@launch
            }
            onNext()
        }
    }

    if (editCity) CityDialog(settings.weatherCity) { editCity = false }
    StepFrame(SetupStep.HOME, actions = {
        PillButton("Retour", onBack, Modifier.focusProperties { up = city })
        NextButton("Continuer", { apply() }, Modifier.focusRequester(focus).focusProperties { up = city })
    }) {
        // Sans autre écran d'accueil sur l'appareil, il n'y a pas de choix à faire.
        if (others.isEmpty()) StepTitle("Ton écran d'accueil")
        else {
            StepTitle("Veux-tu faire de Homing ton écran d'accueil ?")
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                HomeCard("Oui", "La touche Accueil de la télécommande ouvre Homing.", asHome, Modifier.weight(1f)) {
                    asHome = true
                    role.offer()
                    refresh++
                }
                HomeCard("Non", "Homing reste une app, à ouvrir comme les autres.", !asHome, Modifier.weight(1f)) { asHome = false }
            }
            if (needsAccess) {
                Note("Il reste une étape : active « Homing : touches de la télécommande » dans les réglages d'Android, rubrique Accessibilité.")
                PillButton("Ouvrir les réglages d'Android", {
                    if (!role.openAccessibility()) message = "Ouvre les réglages d'Android depuis l'accueil de l'appareil."
                }, androidButton)
            } else if (needsChoice) {
                PillButton("Choisir l'écran d'accueil", {
                    if (!role.openChooser()) message = "Appuie sur la touche Accueil de la télécommande, puis choisis Homing si la télé te le demande."
                }, androidButton)
            }
            message?.let { Note(it) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ville de la météo", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            PillButton(settings.weatherCity.ifBlank { "Choisir une ville" }, { editCity = true }, Modifier.focusRequester(city).focusProperties {
                down = focus
                if (needsAccess || needsChoice) up = android
            })
        }
    }
}

@Composable
private fun HomeCard(title: String, text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(18.dp), focusedScale = 1.02f) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) Palette.Raised else Palette.Surface).padding(22.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (selected) "Choisi" else null,
                tint = if (selected) Palette.Beacon else Palette.Muted, modifier = Modifier.size(26.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = if (selected) Palette.Beacon else Palette.Text)
                Text(text, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, minLines = 2)
            }
        }
    }
}

/** Saisie de la ville, vérifiée avant d'être enregistrée. Vide : pas de météo. */
@Composable
private fun CityDialog(initial: String, onClose: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var city by remember { mutableStateOf(initial) }
    var status by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    fun save() {
        scope.launch {
            val name = city.trim()
            status = "Recherche de la ville"
            if (name.isNotEmpty() && app.weather.current(name) == null) {
                status = "Pas de météo pour cette ville. Vérifie son nom et la connexion."
                return@launch
            }
            app.settings.update { it.copy(weatherCity = name) }
            onClose()
        }
    }
    Dialog(onDismissRequest = onClose) {
        // Lu dans le panneau : il a sa propre fenêtre, et le clavier de l'écran du dessous n'y ferait rien.
        val keyboard = LocalSoftwareKeyboardController.current
        val hasWindowFocus = LocalWindowInfo.current.isWindowFocused
        var editing by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { focus.requestWhenReady() }
        // Sur Android TV, le clavier ne s'ouvre pas tout seul, et une demande faite avant que la fenêtre
        // soit active est perdue.
        LaunchedEffect(editing, hasWindowFocus) {
            if (editing && hasWindowFocus) {
                repeat(2) { withFrameNanos { } }
                keyboard?.show()
            }
        }
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().background(Palette.Surface, RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Ville de la météo", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            OutlinedTextField(
                value = city,
                onValueChange = { city = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { editing = it.isFocused }.onPreviewKeyEvent {
                    val pressed = it.type == KeyEventType.KeyDown
                    when (it.key) {
                        // Le champ garde Bas pour son curseur : à la télécommande, on ne pourrait plus en sortir.
                        Key.DirectionDown -> !pressed || runCatching { saveFocus.requestFocus() }.isSuccess
                        // Clavier refermé par Retour : OK le rouvre.
                        Key.DirectionCenter -> {
                            if (pressed) keyboard?.show()
                            true
                        }
                        else -> false
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Palette.Text, unfocusedTextColor = Palette.Text,
                    focusedBorderColor = Palette.Focus, unfocusedBorderColor = Palette.Muted, cursorColor = Palette.Focus,
                ),
            )
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Text) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Enregistrer", { save() }, Modifier.focusRequester(saveFocus))
                PillButton("Annuler", onClose)
            }
        }
    }
}

@Composable
private fun SummaryStep(settings: AppSettings, isTv: Boolean, again: Boolean, onNext: () -> Unit) {
    val focus = rememberFirstFocus()
    StepFrame(null, actions = { NextButton(if (again) "Revenir aux Réglages" else "Ouvrir Homing", onNext, Modifier.focusRequester(focus)) }) {
        StepTitle("Homing est prêt")
        StatusLine(
            if (settings.plexReady) CheckState.OK else CheckState.NONE, "Plex",
            listOfNotNull(settings.plexServerName.ifBlank { null }, settings.plexAccountName.ifBlank { null }?.let { "compte $it" }).joinToString(" · "),
        )
        val downloads = downloadsCheck(settings)
        StatusLine(downloads.state, "Téléchargements", downloads.text)
        StatusLine(CheckState.OK, if (settings.indexerReady) "Langue et qualité" else "Langue des vidéos", languageSummary(settings))
        if (isTv) {
            val (ok, text) = homeSummary(settings)
            StatusLine(if (ok) CheckState.OK else CheckState.NONE, "Écran d'accueil", text)
        }
        Text("Tout se change ensuite dans les Réglages.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
    }
}

/** Vert seulement si les deux répondent : une étape passée malgré un échec le montre ici. */
@Composable
private fun downloadsCheck(settings: AppSettings): Check {
    val indexer = indexerCheck(settings, "", 0)
    val deluge = delugeCheck(settings, "", 0)
    val summary = downloadsSummary(settings)
    return when {
        indexer.state == CheckState.FAILED -> Check(CheckState.FAILED, "Indexeur : ${indexer.text}")
        deluge.state == CheckState.FAILED -> Check(CheckState.FAILED, "Deluge : ${deluge.text}")
        !settings.indexerReady || !settings.delugeReady -> Check(CheckState.NONE, summary)
        indexer.state == CheckState.OK && deluge.state == CheckState.OK -> Check(CheckState.OK, summary)
        else -> Check(CheckState.RUNNING, "Test en cours")
    }
}

internal fun downloadsSummary(s: AppSettings): String = when {
    s.indexerReady && s.delugeReady -> "Indexeur et Deluge réglés"
    s.indexerReady -> "Il manque Deluge"
    s.delugeReady -> "Il manque l'indexeur"
    else -> "À régler plus tard, si tu en as besoin"
}

internal fun languageSummary(s: AppSettings): String = listOfNotNull(
    if (s.frenchAudio) "Français d'abord" else "Audio du fichier",
    when (s.subtitleMode) {
        SubtitleMode.FORCED -> "sous-titres forcés"
        SubtitleMode.ALWAYS -> "sous-titres toujours affichés"
        SubtitleMode.NEVER -> "sans sous-titres"
    },
    listOfNotNull(
        "téléchargements en",
        when (s.recommend.language) {
            RecommendLanguage.FRENCH -> "français"
            RecommendLanguage.SUBTITLED -> "VOSTFR"
            RecommendLanguage.ANY -> null
        },
        s.recommend.quality.label,
    ).joinToString(" ").takeIf { s.indexerReady },
).joinToString(", ")

/** Ce que fait vraiment la touche Accueil, et non ce qui a été demandé : une étape peut rester à faire dans Android. */
@Composable
private fun homeSummary(settings: AppSettings): Pair<Boolean, String> {
    val context = LocalContext.current
    val role = remember { HomeRole(context.applicationContext) }
    val imposed = remember { imposedHome(role.others()) }
    return when {
        role.current || (imposed != null && settings.homeOverride && RemoteKeysService.connected) -> true to "La touche Accueil ouvre Homing"
        imposed != null && settings.homeOverride -> false to "Active « Homing : touches de la télécommande » dans Accessibilité"
        imposed != null || !role.offered -> true to "Homing s'ouvre comme une app"
        else -> false to "Pas encore réglé : utilise « Choisir l'écran d'accueil » dans les Réglages"
    }
}
