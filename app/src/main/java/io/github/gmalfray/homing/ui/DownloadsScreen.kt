package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.data.reported
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.deluge.DownloadFailure
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.deluge.failureOf
import io.github.gmalfray.homing.data.deluge.idleTime
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.tracking.replacementOf
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.formatEta
import io.github.gmalfray.homing.formatSize
import kotlinx.coroutines.delay
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.launch

private enum class DownFilter(val label: String) { EN_COURS("En cours"), TERMINES("Terminés"), TOUS("Tous") }

@Composable
fun DownloadsScreen(settings: AppSettings, libraries: List<PlexDirectory>, scaffold: NavScaffoldFn) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    // Dernier état connu (partagé avec les fiches) : affiché aussitôt, puis mis à jour.
    var torrents by remember { mutableStateOf(lastTorrents) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf(DownFilter.EN_COURS) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    // Autre version trouvée pour un téléchargement en échec, à confirmer avant l'envoi.
    var replacement by remember { mutableStateOf<Pair<Torrent, Release>?>(null) }

    suspend fun scanLibraries() {
        libraries.forEach { runCatching { app.plex.refreshLibrary(it.key) }.reported("Téléchargements · Plex refreshLibrary") }
        notice = "Analyse de la bibliothèque demandée à Plex."
    }

    suspend fun refreshNow() {
        runCatching { app.deluge.torrents() }.reported("Téléchargements · Deluge torrents").onSuccess { torrents = it; lastTorrents = it; error = null }.onFailure { error = it.readable() }
    }

    // Interrogation de Deluge toutes les 3 s, seulement quand l'écran est visible (pas en arrière-plan).
    var unfinished by remember { mutableStateOf(emptySet<String>()) }
    WhileVisibleEffect(settings.delugeUrl, settings.delugePassword) {
        if (!settings.delugeReady) return@WhileVisibleEffect
        while (true) {
            runCatching { app.deluge.torrents() }.reported("Téléchargements · Deluge torrents")
                .onSuccess { list ->
                    // Un téléchargement vient de se terminer : Plex doit analyser ses dossiers pour le voir.
                    if (list.any { it.isComplete && it.id in unfinished }) scanLibraries()
                    unfinished = list.filterNot { it.isComplete }.map { it.id }.toSet()
                    torrents = list
                    lastTorrents = list
                    error = null
                }
                .onFailure { error = it.readable() }
            delay(3000)
        }
    }

    scaffold(Routes.DOWNLOADS, true) {
        val list = torrents
        when {
            !settings.delugeReady -> CenterMessage("Renseigne l'adresse de Deluge dans Réglages pour suivre les téléchargements.")
            // La boucle ci-dessus redemande déjà toute seule.
            list == null && error != null -> FailureMessage("Deluge ne répond pas. ${error!!}", autoRetry = false) { scope.launch { refreshNow() } }
            list == null -> CardListSkeleton(96.dp, Modifier.padding(top = 126.dp))
            else -> {
                val pad = LocalScreenPadding.current
                val shown = when (filter) {
                    DownFilter.EN_COURS -> list.filter { !it.isComplete }
                    DownFilter.TERMINES -> list.filter { it.isComplete }
                    DownFilter.TOUS -> list
                }
                Column(Modifier.fillMaxSize()) {
                    SummaryBar(list, onScan = { scope.launch { scanLibraries() } }, note = error?.let { "Deluge ne répond pas : dernier état connu. $it" } ?: notice, noteIsError = error != null, pad = pad)
                    FilterTabs(
                        filter, onSelect = { filter = it }, pad = pad,
                        counts = mapOf(
                            DownFilter.EN_COURS to list.count { !it.isComplete },
                            DownFilter.TERMINES to list.count { it.isComplete },
                            DownFilter.TOUS to list.size,
                        ),
                    )
                    LazyColumn(
                        contentPadding = PaddingValues(start = pad, end = pad, top = 8.dp, bottom = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (shown.isEmpty()) {
                            item(key = "empty") {
                                Text(if (error != null) "Impossible de savoir où en sont les téléchargements." else if (filter == DownFilter.EN_COURS) "Aucun téléchargement en cours." else "Rien à afficher ici.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.padding(top = 12.dp))
                            }
                        }
                        items(shown, key = { it.id }) { torrent -> TorrentCard(torrent, replaced = isReplaced(torrent, list), onClick = { selectedId = torrent.id }) }
                    }
                }

                selectedId?.let { id ->
                    list.firstOrNull { it.id == id }?.let { torrent ->
                        TorrentSheet(
                            torrent = torrent,
                            replaced = replacementOf(torrent, list) != null,
                            indexerReady = settings.indexerReady,
                            findOther = { app.otherVersions.find(settings, torrent, list) },
                            onFound = { replacement = torrent to it; selectedId = null },
                            onDismiss = { selectedId = null },
                            onAction = { act ->
                                scope.launch {
                                    runCatching {
                                        when (act) {
                                            SheetAction.PAUSE -> app.deluge.pause(id)
                                            SheetAction.RESUME -> app.deluge.resume(id)
                                            SheetAction.RECHECK -> app.deluge.recheck(id)
                                            SheetAction.REMOVE -> app.deluge.remove(id, false)
                                            SheetAction.REMOVE_DATA -> app.deluge.remove(id, true)
                                        }
                                    }.onFailure { error = it.readable() }
                                    if (act == SheetAction.REMOVE || act == SheetAction.REMOVE_DATA) selectedId = null
                                    delay(400)
                                    refreshNow()
                                }
                            },
                        )
                    }
                }

                replacement?.let { (torrent, release) ->
                    DownloadDialog(
                        release, settings, onDismiss = { replacement = null },
                        note = "L'ancienne version sera mise en pause. Elle reste dans Deluge, rien n'est effacé.",
                        onAdded = {
                            replacement = null
                            scope.launch {
                                runCatching { app.deluge.pause(torrent.id) }.onFailure { error = it.readable() }
                                delay(400)
                                refreshNow()
                            }
                        },
                    )
                }
            }
        }
    }
}

/** En pause parce qu'une autre version du même contenu a pris la suite. */
private fun isReplaced(torrent: Torrent, list: List<Torrent>) = torrent.state == "Paused" && !torrent.isComplete && replacementOf(torrent, list) != null

/** Ce qui bloque ce téléchargement, en clair, ou null si tout va bien. */
internal fun failureLabel(torrent: Torrent): String? = when (failureOf(torrent)) {
    DownloadFailure.REFUSED -> "Retiré du tracker"
    DownloadFailure.STALLED -> (torrent.idleTime / 3600).let { if (it < 48) "Rien reçu depuis $it h" else "Rien reçu depuis ${it / 24} jours" }
    null -> null
}

/** Dernière réponse de Deluge pendant la session, pour réafficher l'écran sans attendre. */
private var lastTorrents: List<Torrent>? = null

/** Barre de résumé : débits cumulés ↓ / ↑ et bouton d'analyse de la bibliothèque Plex. */
@Composable
private fun SummaryBar(list: List<Torrent>, onScan: () -> Unit, note: String?, noteIsError: Boolean, pad: Dp) {
    val down = list.sumOf { it.downloadRate }
    val up = list.sumOf { it.uploadRate }
    val active = list.count { !it.isComplete }
    // Sur la télé, l'horloge occupe le coin haut droit : on lui laisse sa gouttière pour que le bouton
    // d'actualisation ne passe pas dessous.
    val endPad = if (LocalIsPhone.current) pad else ClockGutter
    Row(
        Modifier.fillMaxWidth().padding(start = pad, end = endPad, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Palette.Surface).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            RatePill("↓", down, Palette.Beacon)
            RatePill("↑", up, Palette.Good)
            Spacer(Modifier.weight(1f))
            Text(
                if (noteIsError) "état inconnu" else if (active > 0) "$active en cours" else "tout est à jour",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }
        FocusBox(onClick = onScan, focusedScale = 1.04f, shape = CircleShape) { focused ->
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(if (focused) Palette.Focus else Palette.Surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Refresh, "Actualiser la bibliothèque Plex", tint = if (focused) Palette.OnFocus else Palette.Text, modifier = Modifier.size(22.dp))
            }
        }
    }
    note?.takeIf { it.isNotBlank() }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = if (noteIsError) Palette.Danger else Palette.Good, modifier = Modifier.padding(start = pad, end = pad, bottom = 4.dp))
    }
}

@Composable
private fun RatePill(arrow: String, bytesPerSec: Long, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(arrow, style = MaterialTheme.typography.titleMedium, color = color)
        Text(
            if (bytesPerSec > 0) "${formatSize(bytesPerSec)}/s" else "—",
            style = MaterialTheme.typography.titleMedium,
            color = if (bytesPerSec > 0) Palette.Text else Palette.Muted,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun FilterTabs(current: DownFilter, onSelect: (DownFilter) -> Unit, counts: Map<DownFilter, Int>, pad: Dp) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = pad, end = pad, top = 2.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DownFilter.entries.forEach { f ->
            val selected = f == current
            FocusBox(onClick = { onSelect(f) }, focusedScale = 1.03f, shape = CircleShape) { focused ->
                Row(
                    Modifier.clip(CircleShape)
                        .background(if (selected) Palette.Beacon else if (focused) Palette.Raised else Palette.Surface)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(f.label, style = MaterialTheme.typography.labelLarge, color = if (selected) Palette.OnBeacon else Palette.Text, fontWeight = FontWeight.SemiBold)
                    Text("${counts[f] ?: 0}", style = MaterialTheme.typography.labelMedium, color = if (selected) Palette.OnBeacon.copy(alpha = 0.7f) else Palette.Muted)
                }
            }
        }
    }
}

/** Carte de torrent de la liste : la jauge, sélectionnable à la télécommande. */
@Composable
private fun TorrentCard(torrent: Torrent, replaced: Boolean, onClick: () -> Unit) {
    FocusBox(onClick = onClick, focusedScale = 1.01f, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { focused ->
        TorrentGauge(torrent, focused, replaced)
    }
}

private fun accentOf(torrent: Torrent) =
    if (torrent.isComplete) Palette.Good else if (torrent.state == "Error" || failureOf(torrent) != null) Palette.Danger else Palette.Beacon

/** Fond d'une carte de torrent : toute la carte sert de jauge, teintée jusqu'à l'avancement, avec un liseré vif. */
@Composable
private fun GaugeBox(torrent: Torrent, focused: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val accent = accentOf(torrent)
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (focused) Palette.Raised else Palette.Surface)) {
        val frac = (torrent.progress / 100f).coerceIn(0f, 1f)
        if (!torrent.isComplete && frac > 0f) {
            Row(Modifier.matchParentSize()) {
                Box(
                    Modifier.weight(frac).fillMaxHeight()
                        .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.08f)))),
                )
                Box(Modifier.width(2.5.dp).fillMaxHeight().background(accent))
                if (frac < 1f) Spacer(Modifier.weight(1f - frac))
            }
        }
        content()
    }
}

/** Avancement d'un torrent sur une fiche : la jauge de « Mes téléchargements », resserrée sur deux lignes. */
@Composable
internal fun CompactTorrentGauge(torrent: Torrent, modifier: Modifier = Modifier) {
    GaugeBox(torrent, focused = false, modifier.widthIn(max = 520.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(torrent.name, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    if (torrent.isComplete) downloadStateLabel(torrent) else "${torrent.progress.toInt()} %",
                    style = MaterialTheme.typography.bodyMedium, color = accentOf(torrent), fontWeight = FontWeight.Bold,
                )
            }
            Text(compactSubtitle(torrent), style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** La même jauge pour une colonne étroite, sous l'affiche d'une fiche : le nom passe sur deux lignes, le débit dessous. */
@Composable
internal fun NarrowTorrentGauge(torrent: Torrent, modifier: Modifier = Modifier) {
    GaugeBox(torrent, focused = false, modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(torrent.name, style = MaterialTheme.typography.bodySmall, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (torrent.isComplete) {
                Text(downloadStateLabel(torrent), style = MaterialTheme.typography.bodyMedium, color = accentOf(torrent), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatSize(torrent.totalSize), style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${torrent.progress.toInt()} %", style = MaterialTheme.typography.bodyMedium, color = accentOf(torrent), fontWeight = FontWeight.Bold)
                    // À droite, ce qui compte le plus : la panne, sinon l'état, sinon le temps restant.
                    val status = failureLabel(torrent) ?: downloadStateLabel(torrent).takeIf { torrent.state != "Downloading" } ?: formatEta(torrent.etaSeconds)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                val rate = "${formatSize(torrent.downloadRate)}/s".takeIf { torrent.downloadRate > 0 }
                Text(listOfNotNull(received(torrent), rate).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun compactSubtitle(t: Torrent): String =
    if (t.isComplete) {
        formatSize(t.totalSize)
    } else {
        listOfNotNull(
            failureLabel(t) ?: downloadStateLabel(t).takeIf { t.state != "Downloading" },
            received(t),
            "${formatSize(t.downloadRate)}/s".takeIf { t.downloadRate > 0 },
            formatEta(t.etaSeconds).takeIf { it.isNotBlank() },
        ).joinToString("  ·  ")
    }

/** Avancement d'un torrent dans « Mes téléchargements », avec % / débit / état à droite. */
@Composable
private fun TorrentGauge(torrent: Torrent, focused: Boolean, replaced: Boolean) {
    val accent = accentOf(torrent)
    GaugeBox(torrent, focused) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(torrent.name, style = MaterialTheme.typography.bodyLarge, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(cardSubtitle(torrent), style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                failureLabel(torrent)?.let { Text("$it  ·  Autre version à essayer", style = MaterialTheme.typography.bodySmall, color = Palette.Danger, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                torrent.trackerHost.takeIf { it.isNotBlank() }?.let { host ->
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text(host, style = MaterialTheme.typography.labelMedium, color = accent, maxLines = 1)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (torrent.isComplete) {
                    Text(downloadStateLabel(torrent), style = MaterialTheme.typography.titleSmall, color = accent, fontWeight = FontWeight.Bold)
                    Text("ratio ${"%.2f".format(torrent.ratio)}", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                } else {
                    Text("${torrent.progress.toInt()} %", style = MaterialTheme.typography.titleMedium, color = accent, fontWeight = FontWeight.Bold)
                    formatEta(torrent.etaSeconds).takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                    }
                    if (torrent.state != "Downloading") {
                        Text(if (replaced) "Remplacé" else downloadStateLabel(torrent), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                    }
                    if (torrent.downloadRate > 0) {
                        Text("↓ ${formatSize(torrent.downloadRate)}/s", style = MaterialTheme.typography.bodySmall, color = Palette.Text)
                    }
                }
            }
        }
    }
}

private fun received(t: Torrent) = "${formatSize(t.downloadedBytes).ifBlank { "0" }} / ${formatSize(t.totalSize)}"

private fun cardSubtitle(t: Torrent): String =
    if (t.isComplete) {
        formatSize(t.totalSize)
    } else {
        listOfNotNull(
            received(t),
            "${t.seeds} sources",
            "${t.peers} pairs".takeIf { t.peers > 0 },
        ).joinToString("  ·  ")
    }

private enum class SheetAction { PAUSE, RESUME, RECHECK, REMOVE, REMOVE_DATA }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TorrentSheet(
    torrent: Torrent,
    replaced: Boolean,
    indexerReady: Boolean,
    findOther: suspend () -> Release?,
    onFound: (Release) -> Unit,
    onDismiss: () -> Unit,
    onAction: (SheetAction) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var searchNote by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmRemove by remember { mutableStateOf(false) }
    val accent = accentOf(torrent)
    // Autre version à proposer : c'est alors le premier bouton, celui que la télécommande trouve sélectionné.
    val failure = failureLabel(torrent)?.takeIf { indexerReady && !replaced }
    val paused = torrent.state == "Paused"

    // La poignée ne sert qu'au doigt : à la télécommande, elle prendrait la sélection à la place des boutons.
    val isPhone = LocalIsPhone.current
    val firstFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState, containerColor = Palette.Surface,
        dragHandle = if (isPhone) ({ BottomSheetDefaults.DragHandle() }) else null,
    ) {
        LaunchedEffect(confirmRemove) {
            if (!isPhone) (if (confirmRemove) confirmFocus else firstFocus).requestWhenReady()
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = if (isPhone) 0.dp else 24.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(torrent.name, style = MaterialTheme.typography.titleLarge, color = Palette.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.clip(CircleShape).background(accent.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                    Text(downloadStateLabel(torrent), style = MaterialTheme.typography.labelLarge, color = accent)
                }
                Text(received(torrent), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                Spacer(Modifier.weight(1f))
                Text(
                    buildString {
                        append("${torrent.progress.toInt()} %")
                        if (!torrent.isComplete) formatEta(torrent.etaSeconds).takeIf { it.isNotBlank() }?.let { append("  ·  $it") }
                    },
                    style = MaterialTheme.typography.titleSmall, color = Palette.Text, fontWeight = FontWeight.Bold,
                )
            }

            ProgressLine((torrent.progress / 100f).coerceIn(0f, 1f), Modifier.clip(CircleShape), height = 8.dp)

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCell("↓", if (torrent.downloadRate > 0) "${formatSize(torrent.downloadRate)}/s" else "—")
                StatCell("↑", if (torrent.uploadRate > 0) "${formatSize(torrent.uploadRate)}/s" else "—")
                StatCell("Sources", "${torrent.seeds}/${torrent.totalSeeds}")
                StatCell("Pairs", "${torrent.peers}/${torrent.totalPeers}")
                StatCell("Ratio", "%.2f".format(torrent.ratio))
            }

            if (torrent.state == "Error" && torrent.message.isNotBlank() && torrent.message != "OK") {
                Text("La seedbox signale : ${torrent.message}", style = MaterialTheme.typography.bodyMedium, color = Palette.Danger)
            }
            if (replaced && !torrent.isComplete) {
                Text("Une autre version a pris la suite.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            } else if (failure != null) {
                Text(searchNote ?: "$failure.", style = MaterialTheme.typography.bodyMedium, color = Palette.Danger)
                PillButton(
                    if (searching) "Recherche en cours" else "Essayer une autre version",
                    {
                        if (!searching) {
                            searching = true
                            scope.launch {
                                runCatching { findOther() }.reported("Téléchargements · autre version")
                                    .onSuccess { if (it != null) onFound(it) else searchNote = "Pas d'autre version convenable pour l'instant." }
                                    .onFailure { searchNote = "Recherche impossible. ${it.readable()}" }
                                searching = false
                            }
                        }
                    },
                    icon = Icons.Default.Search, modifier = Modifier.fillMaxWidth().focusRequester(firstFocus),
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(
                    if (paused) "Reprendre" else "Pause",
                    { onAction(if (paused) SheetAction.RESUME else SheetAction.PAUSE) },
                    icon = if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    modifier = Modifier.weight(1f).then(if (failure == null) Modifier.focusRequester(firstFocus) else Modifier),
                )
                PillButton("Revérifier", { onAction(SheetAction.RECHECK) }, icon = Icons.Default.Refresh, modifier = Modifier.weight(1f))
            }

            if (!confirmRemove) {
                PillButton("Retirer de Deluge", { confirmRemove = true }, icon = Icons.Default.Delete, danger = true, modifier = Modifier.fillMaxWidth())
            } else {
                Text("Retirer ce torrent ?", style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Retirer", { onAction(SheetAction.REMOVE) }, danger = true, modifier = Modifier.weight(1f).focusRequester(confirmFocus))
                    PillButton("Retirer + fichiers", { onAction(SheetAction.REMOVE_DATA) }, danger = true, modifier = Modifier.weight(1f))
                    PillButton("Annuler", { confirmRemove = false }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RowScope.StatCell(label: String, value: String) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Palette.Raised).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(value, style = MaterialTheme.typography.bodyLarge, color = Palette.Text, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.Muted, textAlign = TextAlign.Center, maxLines = 1)
    }
}

fun downloadStateLabel(torrent: Torrent) = when (torrent.state) {
    "Downloading" -> "Téléchargement"
    "Seeding" -> "En partage"
    "Paused" -> if (torrent.isComplete) "Terminé" else "En pause"
    "Queued" -> "En file d'attente"
    "Checking" -> "Vérification"
    "Moving" -> "Déplacement"
    "Error" -> "Erreur"
    else -> torrent.state
}
