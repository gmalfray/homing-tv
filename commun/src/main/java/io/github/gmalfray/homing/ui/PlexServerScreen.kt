package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.plex.PlexServerInfo
import io.github.gmalfray.homing.data.plex.PlexSession
import io.github.gmalfray.homing.data.plex.PlexSetting
import io.github.gmalfray.homing.data.plex.PlexTranscode
import io.github.gmalfray.homing.data.plex.PlexUsage
import io.github.gmalfray.homing.data.plex.plexPassSettings
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Rythme de relecture de l'activité et des mesures, écran affiché seulement. */
private const val REFRESH_MS = 5_000L

/** Au-delà, la valeur d'un réglage ne tient plus à droite de son libellé. */
private const val LONG_VALUE = 20

/** Ce que la page sait du serveur. Une partie refusée ou en panne n'empêche pas d'afficher les autres. */
internal data class PlexServerState(
    val info: PlexServerInfo,
    val settings: Result<List<PlexSetting>>,
    val sessions: Result<List<PlexSession>>,
    val usage: Result<PlexUsage?>,
)

/** État technique du serveur Plex. Lecture seule : aucun réglage du serveur n'est modifié d'ici. */
@Composable
fun PlexServerScreen(settings: AppSettings, scaffold: NavScaffoldFn) {
    val app = LocalApp.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(settings.plexServerUrl) { mutableStateOf<PlexServerState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(settings.plexServerUrl, settings.plexServerToken, attempt) {
        error = null
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (error == null) {
                val known = state
                coroutineScope {
                    val info = async { runCatching { known?.info ?: app.plex.serverInfo() } }
                    // Les réglages du serveur changent rarement : lus une seule fois, sauf échec.
                    val prefs = async { known?.settings?.takeIf { it.isSuccess } ?: runCatching { app.plex.serverSettings() } }
                    val sessions = async { runCatching { app.plex.sessions() } }
                    // Refusé une fois, refusé toujours : inutile de le redemander toutes les cinq secondes.
                    val usage = async { known?.usage?.takeIf { unavailable(it) && known.info.plexPass != true } ?: runCatching { app.plex.serverUsage() } }
                    info.await().fold(
                        { state = PlexServerState(it, prefs.await(), sessions.await(), usage.await()) },
                        { error = it.readable() },
                    )
                }
                delay(REFRESH_MS)
            }
        }
    }
    scaffold(Routes.PLEX_SERVER, true) {
        val shown = state
        when {
            shown != null -> PlexServerContent(shown)
            error != null -> CenterMessage(error.orEmpty()) { PillButton("Réessayer", { attempt++ }) }
            else -> CenterMessage("", loading = true)
        }
    }
}

/** Vrai quand le serveur a répondu sans donner de mesures (à distinguer d'une panne de réseau). */
private fun unavailable(usage: Result<PlexUsage?>): Boolean =
    usage.fold({ it == null }, { it is HttpException && it.code in 400..499 })

@Composable
internal fun PlexServerContent(state: PlexServerState) {
    val groups = remember(state.settings) { settingGroups(state.settings.getOrDefault(emptyList())) }
    var selected by rememberSaveable { mutableStateOf("") }
    val group = groups.firstOrNull { it.first == selected } ?: groups.firstOrNull()
    val pass = state.info.plexPass
    val padding = LocalScreenPadding.current

    if (LocalIsPhone.current) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = padding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("Serveur Plex", style = MaterialTheme.typography.headlineMedium, color = Palette.Text) }
            item { StatusCards(state) }
            item { SettingsHeader(state, groups, group?.first) { selected = it } }
            settingRows(group?.second.orEmpty(), pass)
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(start = padding, end = padding, top = 20.dp)) {
        Text("Serveur Plex", style = MaterialTheme.typography.headlineMedium, color = Palette.Text)
        Row(Modifier.weight(1f).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) { StatusCards(state) }
            Column(Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsHeader(state, groups, group?.first) { selected = it }
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { settingRows(group?.second.orEmpty(), pass) }
            }
        }
    }
}

@Composable
private fun StatusCards(state: PlexServerState) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        InfoCard(state.info.name.ifBlank { "Serveur" }) {
            Detail("Version", state.info.version)
            Detail("Système", state.info.system)
            Detail("Plex Pass", when (state.info.plexPass) { true -> "Actif"; false -> "Non"; null -> "" })
        }
        InfoCard("Processeur et mémoire") {
            val usage = state.usage.getOrNull()
            when {
                usage != null -> {
                    Gauge("Processeur", usage.hostCpu, usage.plexCpu)
                    Gauge("Mémoire", usage.hostMemory, usage.plexMemory)
                }
                !unavailable(state.usage) -> Note(state.usage.exceptionOrNull()?.readable().orEmpty())
                state.info.plexPass == true -> Note("Le serveur n'envoie pas ces mesures pour le moment.")
                else -> Note("Disponible avec un abonnement Plex Pass.")
            }
        }
        val sessions = state.sessions.getOrNull()
        if (sessions.isNullOrEmpty()) {
            InfoCard("En cours") { Note(state.sessions.exceptionOrNull()?.let(::ownerMessage) ?: "Aucune lecture.") }
        } else {
            sessions.forEach { SessionCard(it) }
        }
    }
}

@Composable
private fun SessionCard(session: PlexSession) {
    InfoCard(session.title) {
        Note(listOf(session.user, session.player, if (session.paused) "En pause" else "En lecture").filter { it.isNotBlank() }.joinToString(" · "))
        Text(transcodeLabel(session.transcode), style = MaterialTheme.typography.bodyMedium, color = if (session.transcode?.video == true) Palette.Beacon else Palette.Good)
        bandwidthLabel(session)?.let { Note(it) }
    }
}

@Composable
private fun SettingsHeader(state: PlexServerState, groups: List<Pair<String, List<PlexSetting>>>, selected: String?, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Réglages du serveur", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
        state.settings.exceptionOrNull()?.let { Note(ownerMessage(it)) }
        // Un compte invité ne reçoit que quelques réglages, sans que le serveur le dise.
        if (state.settings.isSuccess && state.sessions.exceptionOrNull()?.let(::ownerOnly) == true) {
            Note("Les autres réglages, dont le transcodage, sont réservés au compte propriétaire du serveur.")
        } else if (state.settings.isSuccess && groups.isEmpty()) {
            Note("Le serveur n'a envoyé aucun réglage.")
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            groups.forEach { (name, _) -> PillButton(groupLabel(name), { onSelect(name) }, selected = name == selected) }
        }
    }
}

private fun LazyListScope.settingRows(settings: List<PlexSetting>, plexPass: Boolean?) = items(settings, key = { it.id }) { s ->
    Row(
        Modifier.fillMaxWidth().readable().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.label, style = MaterialTheme.typography.titleSmall, color = Palette.Text)
            // Une valeur longue passe sous le libellé, où elle se lit en entier.
            if (s.value.length > LONG_VALUE) Text(s.value, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            if (s.enabled == true && plexPass == false && s.id in plexPassSettings) {
                Text("Sans effet sans Plex Pass", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
        if (s.value.length <= LONG_VALUE) Text(
            s.value,
            style = MaterialTheme.typography.bodyMedium,
            color = when (s.enabled) { true -> Palette.Good; false -> Palette.Muted; null -> Palette.Text },
            textAlign = TextAlign.End,
            modifier = if (s.enabled == null) Modifier.weight(0.7f) else Modifier,
        )
    }
}

/** Bloc à lire : la télécommande s'y arrête pour faire défiler, sans rien déclencher. */
private fun Modifier.readable(): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    background(if (focused) Palette.Raised else Palette.Surface, shape)
        .border(3.dp, if (focused) Palette.Focus else Color.Transparent, shape)
        .onFocusChanged { focused = it.isFocused }
        .focusable(enabled = !LocalIsPhone.current)
}

@Composable
private fun InfoCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().readable().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        content()
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)

@Composable
private fun Detail(label: String, value: String) {
    if (value.isBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.width(80.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
    }
}

@Composable
private fun Gauge(label: String, host: Double?, plex: Double?) {
    if (host == null && plex == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
            Text(usageLabel(host, plex), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
        ProgressLine(((host ?: plex ?: 0.0) / 100).toFloat().coerceIn(0f, 1f), Modifier.fillMaxWidth())
    }
}

/** « 42 % · Plex 12 % ». */
internal fun usageLabel(host: Double?, plex: Double?): String {
    // Une décimale pour les petites parts, que l'arrondi réduirait à zéro.
    fun percent(v: Double) = String.format(Locale.FRANCE, if (v < 10) "%.1f\u00A0%%" else "%.0f\u00A0%%", v)
    return listOfNotNull(host?.let(::percent), plex?.let { "Plex ${percent(it)}" }).joinToString(" · ")
}

/** Ce que le serveur fait de la vidéo pendant une lecture. */
internal fun transcodeLabel(t: PlexTranscode?): String = when {
    t == null -> "Lecture directe"
    t.video -> buildString {
        append("Transcodage vidéo")
        if (t.fromVideo.isNotBlank() && t.toVideo.isNotBlank()) append(" ${t.fromVideo} vers ${t.toVideo}")
        t.height?.let { append(" ${it}p") }
        append(if (t.hardware) ", par la carte graphique" else ", par le processeur")
        t.speed?.let { append(String.format(Locale.FRANCE, ", vitesse %.1fx", it)) }
    }
    t.audio -> "Transcodage du son seulement"
    else -> "Vidéo et son envoyés sans transcodage"
}

internal fun bandwidthLabel(s: PlexSession): String? {
    val rate = s.bandwidthKbps?.let { String.format(Locale.FRANCE, "%.1f Mbit/s", it / 1000.0) }
    val place = when (s.local) { true -> "réseau local"; false -> "à distance"; null -> null }
    return listOfNotNull(rate, place).joinToString(" · ").ifBlank { null }
}

private fun ownerOnly(error: Throwable): Boolean = error is HttpException && error.code in listOf(401, 403)

private fun ownerMessage(error: Throwable): String =
    if (ownerOnly(error)) "Réservé au compte propriétaire du serveur." else error.readable()

/** Réglages par rubrique, le transcodage d'abord. */
internal fun settingGroups(settings: List<PlexSetting>): List<Pair<String, List<PlexSetting>>> =
    settings.groupBy { it.group }.toList().sortedBy { (name, _) ->
        groupNames.keys.indexOf(name).let { if (it < 0) groupNames.size else it }
    }

private val groupNames = linkedMapOf(
    "transcoder" to "Transcodage",
    "network" to "Réseau",
    "library" to "Bibliothèque",
    "general" to "Général",
    "butler" to "Tâches planifiées",
    "dlna" to "DLNA",
    "extras" to "Bonus",
    "channels" to "Chaînes",
    "" to "Autres",
)

private fun groupLabel(name: String): String = groupNames[name] ?: name.replaceFirstChar { it.uppercase() }
