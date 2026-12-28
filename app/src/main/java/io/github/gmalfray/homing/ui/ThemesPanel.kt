package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.gmalfray.homing.data.search.MovieGenres
import io.github.gmalfray.homing.data.search.themeNames
import kotlinx.coroutines.launch

/** Les thèmes choisis en quelques mots : « Fantastique, Science-fiction », ou « Animation, Aventure et 3 autres ». */
internal fun themesSummary(themes: Set<Int>): String {
    val names = themeNames(themes)
    return when {
        names.isEmpty() -> "Aucun thème choisi"
        names.size <= 3 -> names.joinToString(", ")
        else -> "${names[0]}, ${names[1]} et ${names.size - 2} autres"
    }
}

/** Choix des thèmes de « Ma sélection ». Enregistré à la fermeture, par le bouton comme par Retour. */
@Composable
internal fun ThemesPanel(themes: Set<Int>, onClose: () -> Unit) {
    val app = LocalApp.current
    // Un tableau : un ensemble ne se garde pas quand le téléphone tourne.
    var chosen by rememberSaveable { mutableStateOf(themes.toIntArray()) }
    fun close() {
        // Hors de l'écran, qui se ferme : l'enregistrement ne doit pas être coupé.
        if (chosen.toSet() != themes) app.scope.launch { app.settings.update { it.copy(themes = chosen.toSet()) } }
        onClose()
    }
    val first = remember { FocusRequester() }
    val content: @Composable ColumnScope.() -> Unit = {
        Text("Quels thèmes aimes-tu ?", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
        Text(
            "L'accueil propose chaque jour d'autres titres bien notés parmi ces thèmes, une rangée pour les films et une pour les séries. " +
                "Histoire, horreur, musique, romance et thriller n'existent que pour les films.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Muted,
        )
        FlowRow(
            Modifier.focusRequester(first).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MovieGenres.forEach { (id, name) ->
                val selected = id in chosen
                FilterChip(name, selected, leadingCheck = true) { chosen = if (selected) (chosen.toSet() - id).toIntArray() else chosen + id }
            }
        }
        PillButton("Terminé", ::close, selected = true)
    }
    if (LocalIsPhone.current) {
        Dialog(onDismissRequest = ::close) {
            Column(
                Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(18.dp)).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
        return
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.96f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
        LaunchedEffect(Unit) { first.requestWhenReady() }
    }
}
