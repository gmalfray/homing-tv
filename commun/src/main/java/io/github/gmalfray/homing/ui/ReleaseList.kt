package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.releaseGroup
import io.github.gmalfray.homing.data.tracking.contentLabel
import io.github.gmalfray.homing.formatSize
import kotlinx.coroutines.launch

// Palette des étiquettes façon C411 : une couleur par type d'attribut.
private val TagGreen = Color(0xFF7FD6A4) // langue
private val TagViolet = Color(0xFFB794F6) // résolution
private val TagBlue = Color(0xFF5BA8F0) // source / type
private val TagPink = Color(0xFFF06BB0) // HDR
private val TagGold = Color(0xFFFFB23E) // audio
private val TagGray = Color(0xFF9AA3BD) // codec

private data class RTag(val text: String, val color: Color)

/** Une étiquette colorée façon C411 : texte de la couleur du type, sur un fond translucide. */
@Composable
private fun Chip(tag: RTag) {
    Box(
        Modifier.background(tag.color.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(tag.text, style = MaterialTheme.typography.labelMedium, color = tag.color, maxLines = 1)
    }
}

/** Colonne de droite d'une ligne C411 : taille, seeders / leechers, et la flèche de téléchargement ([arrow]). */
@Composable
private fun ReleaseStats(release: Release, focused: Boolean, arrow: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(formatSize(release.sizeBytes), style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${release.seeders}", style = MaterialTheme.typography.bodyMedium, color = if (release.seeders > 0) Palette.Good else Palette.Muted)
            Text(" / ", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            Text("${release.leechers}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
        if (arrow) Icon(
            Icons.Default.Download,
            contentDescription = "Télécharger",
            tint = if (focused) Palette.Focus else Palette.Muted,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * Une ligne de résultat d'indexeur, présentée façon C411 : étiquettes colorées, poids et sources. [sent] : cette
 * version est déjà dans Deluge.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleaseRow(release: Release, sent: Boolean = false, onClick: () -> Unit) {
    val tags = remember(release) { releaseTags(release) }
    val group = remember(release.title) { releaseGroup(release.title) }
    FocusBox(onClick = onClick, focusedScale = 1.01f, modifier = Modifier.fillMaxWidth().padding(horizontal = LocalScreenPadding.current, vertical = 5.dp)) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) Palette.Raised else Palette.Surface, RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (sent) Chip(RTag("Déjà sur la seedbox", Palette.Beacon))
                    tags.forEach { Chip(it) }
                    if (release.freeleech) Chip(RTag("Freeleech", TagGreen))
                }
                (group ?: release.title).let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            ReleaseStats(release, focused)
        }
    }
}

/**
 * Met en avant la release conseillée au-dessus de la liste : ses étiquettes, ses infos et un bouton
 * pour la télécharger tout de suite, sans avoir à parcourir tous les résultats de l'indexeur.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecommendedCard(release: Release, buttonFocus: FocusRequester = remember { FocusRequester() }, onDownload: () -> Unit) {
    val tags = remember(release) { releaseTags(release) }
    val group = remember(release.title) { releaseGroup(release.title) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = LocalScreenPadding.current, vertical = 8.dp)
            .background(Palette.Raised, RoundedCornerShape(16.dp))
            .border(1.dp, Palette.Beacon, RoundedCornerShape(16.dp))
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Recommandé", style = MaterialTheme.typography.labelLarge, color = Palette.Beacon)
            group?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Palette.Muted) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { Chip(it) }
            if (release.freeleech) Chip(RTag("Freeleech", TagGreen))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            // Sur téléphone, la flèche n'a pas la place à côté du bouton, qui dit déjà la même chose.
            Row(Modifier.weight(1f)) { ReleaseStats(release, focused = false, arrow = !LocalIsPhone.current) }
            PillButton("Télécharger", onDownload, Modifier.focusRequester(buttonFocus), icon = Icons.Default.Download)
        }
    }
}

/** Étiquettes d'une release ; pour une série, ce qu'elle contient (saison, épisode) vient en premier. */
private fun releaseTags(release: Release): List<RTag> {
    val content = if (release.isShow) contentLabel(release.title) else null
    return listOfNotNull(content?.let { RTag(it, Palette.Text) }) + releaseTags(release.title)
}

/** L'essentiel d'une release en une ligne : langue, résolution, source. */
internal fun releaseSummary(release: Release): String = releaseTags(release.title).take(3).joinToString("  ·  ") { it.text }

/** Décompose le titre d'une release en étiquettes colorées façon C411 (langue, résolution, source…). */
private fun releaseTags(title: String): List<RTag> {
    val t = " ${title.uppercase().replace('.', ' ').replace('_', ' ')} "
    fun has(vararg keys: String) = keys.any { t.contains(" $it ") || t.contains(it) }
    val tags = mutableListOf<RTag>()

    val vf = when {
        has("VFF", "TRUEFRENCH") -> "VFF"
        has("VFI") -> "VFI"
        has("VFQ") -> "VFQ"
        has("VF2") -> "VF2"
        has("VOF") -> "VOF"
        else -> null
    }
    val lang = when {
        Regex("\\bMULTI").containsMatchIn(t) -> "MULTi" + (vf?.let { ".$it" } ?: "")
        vf != null -> vf
        has("VOSTFR") -> "VOSTFR"
        has("VOST") -> "VOST"
        has("FRENCH", "VF") -> "VF"
        has("ENGLISH") -> "VO"
        else -> null
    }
    lang?.let { tags += RTag(it, TagGreen) }

    when {
        has("2160P", "4K", "UHD") -> "2160p"
        has("1080P") -> "1080p"
        has("720P") -> "720p"
        has("576P") -> "576p"
        has("480P") -> "480p"
        else -> null
    }?.let { tags += RTag(it, TagViolet) }

    when {
        has("REMUX", "BDREMUX") -> "Remux"
        has("BLURAY", "BLU-RAY", "BDRIP", "BRRIP") -> "BluRay"
        has("WEB-DL", "WEBDL", "WEB DL") -> "WEB-DL"
        has("WEBRIP") -> "WEBRip"
        has("WEB") -> "WEB"
        has("HDTV") -> "HDTV"
        has("HDLIGHT") -> "HDLight"
        has("DVDRIP", "DVD") -> "DVD"
        has("ISO") -> "ISO"
        else -> null
    }?.let { tags += RTag(it, TagBlue) }

    when {
        has("DV", "DOVI", "DOLBY VISION") -> "DV"
        has("HDR10+", "HDR10PLUS") -> "HDR10+"
        has("HDR10") -> "HDR10"
        has("HDR") -> "HDR"
        else -> null
    }?.let { tags += RTag(it, TagPink) }

    val chan = Regex("\\b[0-9][._][0-9]\\b").find(title)?.value?.replace('_', '.')
    val audio = when {
        has("TRUEHD", "TRUE-HD") -> "TrueHD"
        has("ATMOS") -> "Atmos"
        has("DTS-HD MA", "DTSHD MA", "DTS-HD") -> "DTS-HD"
        has("DTS") -> "DTS"
        has("EAC3", "E-AC3", "DDP", "DD+") -> "E-AC3"
        has("AC3", "DD") -> "AC3"
        has("AAC") -> "AAC"
        has("FLAC") -> "FLAC"
        else -> null
    }
    audio?.let { tags += RTag(listOfNotNull(it, chan).joinToString(" "), TagGold) }

    when {
        has("H265", "H 265", "HEVC", "X265") -> "H.265"
        has("H264", "H 264", "AVC", "X264") -> "H.264"
        else -> null
    }?.let { tags += RTag(it, TagGray) }

    return tags
}

/**
 * Confirme et envoie un torrent à Deluge, en choisissant le dossier films ou séries. [owned] : rappel affiché en
 * tête quand on a déjà ce titre ou cette version. [note] : ce que l'envoi entraîne, au-dessus des boutons.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadDialog(release: Release, settings: AppSettings, onDismiss: () -> Unit, onAdded: (torrentId: String) -> Unit, owned: String? = null, note: String? = null) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var asShow by remember { mutableStateOf(release.isShow) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val tags = remember(release) { releaseTags(release) }
    val group = remember(release.title) { releaseGroup(release.title) }
    // Le bouton « Télécharger » prend le focus dès l'ouverture : deux OK suffisent (ouvrir la fiche puis
    // valider), sans navigation. Changer la catégorie reste possible en remontant sur les pastilles.
    val downloadFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { downloadFocus.requestFocus() } }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            Modifier.width(640.dp).background(Palette.Surface, RoundedCornerShape(20.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Envoyer à la seedbox", style = MaterialTheme.typography.headlineMedium, color = Palette.Text)
            owned?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Palette.Beacon) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { Chip(it) }
                if (release.freeleech) Chip(RTag("Freeleech", TagGreen))
            }
            Text(group ?: release.title, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DialogStat("Taille", formatSize(release.sizeBytes), Palette.Text)
                DialogStat("Sources", "${release.seeders}", if (release.seeders > 0) Palette.Good else Palette.Muted)
                DialogStat("Pairs", "${release.leechers}", Palette.Muted)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text("Ranger dans", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                PillButton("Films", { asShow = false }, selected = !asShow)
                PillButton("Séries", { asShow = true }, selected = asShow)
            }
            val path = if (asShow) settings.showsPath else settings.moviesPath
            Text(
                if (path.isBlank()) "Aucun dossier défini pour cette catégorie : Deluge utilisera son dossier par défaut." else path,
                style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
            )
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Text) }
            error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Danger) }
            val send: @Composable (Modifier) -> Unit = { width ->
                PillButton(if (busy) "Envoi en cours" else "Télécharger", modifier = width.focusRequester(downloadFocus), icon = Icons.Default.Download, onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        runCatching {
                            val torrent = app.indexer.downloadTorrent(release)
                            val name = release.title.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120) + ".torrent"
                            app.deluge.addTorrent(name, torrent, path.takeIf { it.isNotBlank() })
                        }.onSuccess { onAdded(it) }.onFailure { error = it.readable() }
                        busy = false
                    }
                }, enabled = !busy)
            }
            // Au téléphone, côte à côte, le libellé serait coupé.
            if (LocalIsPhone.current) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    send(Modifier.fillMaxWidth())
                    PillButton("Annuler", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    send(Modifier.weight(1f))
                    PillButton("Annuler", onDismiss, enabled = !busy)
                }
            }
        }
    }
}

/** Petite tuile de statistique du dialogue d'envoi (taille, sources, pairs). */
@Composable
private fun DialogStat(label: String, value: String, valueColor: Color) {
    Column(
        Modifier.background(Palette.Raised, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = MaterialTheme.typography.bodyLarge, color = valueColor, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.Muted, maxLines = 1)
    }
}
