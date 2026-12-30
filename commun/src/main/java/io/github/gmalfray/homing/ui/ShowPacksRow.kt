package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.data.deluge.Torrent
import io.github.gmalfray.homing.data.indexer.Release
import io.github.gmalfray.homing.data.indexer.RecommendPrefs
import io.github.gmalfray.homing.data.indexer.recommendedRelease
import io.github.gmalfray.homing.data.tracking.ShowPack
import io.github.gmalfray.homing.data.tracking.ShowProgress
import io.github.gmalfray.homing.data.tracking.showEpisodes
import io.github.gmalfray.homing.data.tracking.showPacks
import io.github.gmalfray.homing.formatSize

/** Hauteur du bloc « Télécharger » d'une série : boutons, cartes et marges. */
internal val PACKS_ROW_HEIGHT = 200.dp

/** Un lot à proposer : sa meilleure version et ce qu'il faut savoir avant de l'envoyer. */
internal data class PackOffer(val pack: ShowPack, val release: Release, val note: String?)

/** Ce qu'on peut télécharger d'une série, réparti par bouton. */
internal data class ShowOffers(val whole: List<PackOffer>, val seasons: List<PackOffer>, val episodes: List<PackOffer>) {
    fun of(choice: PackChoice) = when (choice) {
        PackChoice.WHOLE -> whole
        PackChoice.SEASONS -> seasons
        PackChoice.EPISODES -> episodes
    }

    val all get() = whole + seasons + episodes
    val isEmpty get() = all.isEmpty()

    companion object {
        val NONE = ShowOffers(emptyList(), emptyList(), emptyList())
    }
}

internal enum class PackChoice(val label: String) { WHOLE("Série entière"), SEASONS("Saisons"), EPISODES("Épisodes") }

/**
 * Série, saisons et épisodes à proposer. Ce qui est déjà au complet dans la bibliothèque n'y est pas ; ce qui y est
 * en partie, ou déjà sur la seedbox, est signalé : rien n'est téléchargé deux fois sans le savoir.
 */
internal fun showOffers(releases: List<Release>, seasonCount: Int?, progress: ShowProgress?, torrents: List<Torrent>, prefs: RecommendPrefs = RecommendPrefs()): ShowOffers {
    val names = torrents.map { it.asRelease() }
    val sent = showPacks(names, seasonCount) + showEpisodes(names)
    fun offers(packs: List<ShowPack>) = packs.mapNotNull { pack ->
        if (progress?.hasAll(pack) == true) return@mapNotNull null
        val release = recommendedRelease(pack.versions, prefs) ?: return@mapNotNull null
        val note = when {
            sent.any { it.contains(pack) } -> "Déjà sur la seedbox"
            pack.episodes == null && progress?.hasSome(pack.seasons) == true -> "En partie dans ta biblio"
            else -> null
        }
        PackOffer(pack, release, note)
    }
    val (whole, seasons) = offers(showPacks(releases, seasonCount)).partition { it.pack.seasons == null }
    return ShowOffers(whole, seasons, offers(showEpisodes(releases)))
}

/** Un torrent vu comme une release, pour lire dans son nom ce qu'il contient. */
internal fun Torrent.asRelease() = Release(name, id, 0L, 0, 0, null, null, false)

/**
 * Bloc « Télécharger » d'une série : un bouton par sorte de lot disponible, et les cartes du choix fait. [notice]
 * confirme un envoi sous les boutons. [choicesFocus] désigne les boutons : la télécommande y entre par le choix fait.
 */
@Composable
internal fun ShowPacksRow(
    offers: ShowOffers,
    modifier: Modifier = Modifier,
    choicesFocus: FocusRequester = remember { FocusRequester() },
    notice: String? = null,
    onPick: (Release) -> Unit,
) {
    val choices = PackChoice.entries.filter { offers.of(it).isNotEmpty() }
    var picked by rememberSaveable { mutableStateOf<PackChoice?>(null) }
    val choice = picked?.takeIf { it in choices } ?: PackChoice.SEASONS.takeIf { it in choices } ?: choices.firstOrNull() ?: return
    val currentFocus = remember { FocusRequester() }
    Column(modifier) {
        Row(
            Modifier
                .focusRequester(choicesFocus)
                .focusProperties { onEnter = { currentFocus.requestFocus() } }
                .focusGroup()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = LocalScreenPadding.current),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!LocalIsPhone.current) Text("Télécharger", style = MaterialTheme.typography.titleLarge, color = Palette.Text, modifier = Modifier.padding(end = 8.dp))
            choices.forEach { entry ->
                val count = offers.of(entry).size
                PillButton(
                    if (entry == PackChoice.WHOLE) entry.label else "${entry.label} ($count)",
                    { picked = entry },
                    // Rien à gauche du premier bouton : le focus partirait ailleurs dans la page.
                    (if (entry == choices.first()) Modifier.focusProperties { left = FocusRequester.Cancel } else Modifier)
                        .then(if (entry == choice) Modifier.focusRequester(currentFocus) else Modifier),
                    selected = entry == choice,
                )
            }
        }
        notice?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Good, modifier = Modifier.padding(start = LocalScreenPadding.current, top = 6.dp))
        }
        LazyRow(
            state = key(choice) { rememberLazyListState() },
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(offers.of(choice), key = { it.pack.label }) { offer ->
                // Depuis une carte de droite, Haut passerait par-dessus les boutons, rangés à gauche.
                Box(Modifier.focusProperties { up = choicesFocus }) { PackCard(offer) { onPick(offer.release) } }
            }
        }
    }
}

@Composable
private fun PackCard(offer: PackOffer, onClick: () -> Unit) {
    FocusBox(onClick = onClick, focusedScale = 1.04f, modifier = Modifier.width(260.dp)) { focused ->
        Column(
            Modifier.fillMaxWidth().background(if (focused) Palette.Raised else Palette.Surface).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    offer.pack.label, style = MaterialTheme.typography.titleMedium, color = Palette.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.Download, contentDescription = "Télécharger", tint = if (focused) Palette.Focus else Palette.Muted, modifier = Modifier.size(20.dp))
            }
            val release = offer.release
            val sources = if (release.seeders > 1) "${release.seeders} sources" else if (release.seeders == 1) "1 source" else "aucune source"
            Text(
                listOfNotNull(formatSize(release.sizeBytes).takeIf { release.sizeBytes > 0 }, sources).joinToString("  ·  "),
                style = MaterialTheme.typography.bodyMedium, color = Palette.Text, maxLines = 1,
            )
            // Toujours une ligne, même vide : les cartes gardent toutes la même hauteur.
            Text(releaseSummary(release), style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(offer.note.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Palette.Beacon, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
