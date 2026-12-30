package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HomeRowPrefs
import io.github.gmalfray.homing.data.plex.PlexDirectory
import io.github.gmalfray.homing.data.search.SeasonalPick
import io.github.gmalfray.homing.data.search.seasonalPick
import kotlinx.coroutines.launch
import java.time.LocalDate

// Identifiants de rangées de l'accueil, stables entre les sessions.
const val RAIL_DECK = "deck"
const val RAIL_WATCHLIST = "watchlist"
const val RAIL_SEASON = "season"
const val RAIL_THEMED_FILMS = "themed_films"
const val RAIL_THEMED_SHOWS = "themed_shows"
const val RAIL_TOP = "top"
const val RAIL_NOUVEAUTES = "nouveautes"
const val RAIL_LIVE = "live"
const val RAIL_UPCOMING = "upcoming"
const val RAIL_RELEASES = "releases"
const val RAIL_TRENDING = "trending"
const val RAIL_CINEMA = "cinema"
/** Nom de la rangée du direct, le même dans la rangée, le bandeau et « Organiser l'accueil ». */
internal const val LIVE_TITLE = "En ce moment à la TV"
/** Nom de la rangée de la watchlist Plex, le même que l'écran qui la montre en entier. */
internal const val WATCHLIST_TITLE = "Ma liste"
/** Films du moment de l'année ([SeasonalPick]), à suivre du nom de la sélection : « C'est de saison · Sélection de Noël ». */
internal const val SEASON_TITLE = "C'est de saison"
/** Nom fixe de cette rangée dans « Organiser l'accueil », où elle reste à ranger toute l'année. */
internal const val SEASON_SETTING = "Actualité"
/** Films et séries choisis selon les thèmes de [AppSettings.themes] : une rangée chacun. */
internal const val THEMES_TITLE = "Ma sélection"
internal const val THEMED_FILMS_TITLE = "$THEMES_TITLE de films"
internal const val THEMED_SHOWS_TITLE = "$THEMES_TITLE de séries"
/** Toutes les sorties annoncées : même nom que l'écran qui les montre en entier. */
internal const val RELEASES_TITLE = "Sorties à venir"
/** Prochains épisodes et sorties des seuls titres suivis. */
internal const val UPCOMING_TITLE = "Téléchargements auto à venir"
fun railLib(key: String) = "lib:$key"

/** Une rangée configurable de l'accueil : son id stable et son libellé. */
data class RailInfo(val id: String, val label: String)

/**
 * Toutes les rangées possibles de l'accueil, dans leur ordre naturel (deck, watchlist, films de saison, sélection par thèmes, plus vus, puis bibliothèques,
 * puis découverte). « Téléchargements auto à venir », « Sorties à venir », « Tendances » et « Au cinéma » sont communs à l'app et au launcher ; seule
 * « En ce moment à la TV » reste propre au launcher (API locale Freebox + deep link Oqee).
 */
fun allRails(libraries: List<PlexDirectory>, launcherExtras: Boolean = false): List<RailInfo> = buildList {
    if (launcherExtras) add(RailInfo(RAIL_NOUVEAUTES, "Nouveautés"))
    add(RailInfo(RAIL_DECK, "Reprendre"))
    add(RailInfo(RAIL_WATCHLIST, WATCHLIST_TITLE))
    add(RailInfo(RAIL_SEASON, SEASON_SETTING))
    add(RailInfo(RAIL_THEMED_FILMS, THEMED_FILMS_TITLE))
    add(RailInfo(RAIL_THEMED_SHOWS, THEMED_SHOWS_TITLE))
    add(RailInfo(RAIL_TOP, "Les plus vus"))
    libraries.forEach { add(RailInfo(railLib(it.key), "Ajouts récents · ${it.title}")) }
    if (launcherExtras) add(RailInfo(RAIL_LIVE, LIVE_TITLE))
    add(RailInfo(RAIL_UPCOMING, UPCOMING_TITLE))
    add(RailInfo(RAIL_RELEASES, RELEASES_TITLE))
    add(RailInfo(RAIL_TRENDING, "Tendances cette semaine"))
    add(RailInfo(RAIL_CINEMA, "Au cinéma en ce moment"))
}

internal fun seasonRailTitle(pick: SeasonalPick?): String = if (pick == null) SEASON_TITLE else "$SEASON_TITLE · ${pick.title}"

/**
 * Ordre complet (masquées comprises) : ordre choisi d'abord, puis les rangées inconnues à la suite. Les films de saison
 * et « Ma sélection » font exception : sur un accueil organisé avant leur arrivée, ils passent après « Ma liste », sans quoi
 * la fête serait finie, ou les thèmes choisis sans effet visible, avant qu'on descende jusqu'à eux.
 */
fun fullRailOrder(all: List<RailInfo>, prefs: HomeRowPrefs?): List<String> {
    val ids = all.map { it.id }
    val wanted = prefs?.order?.filter { it in ids } ?: emptyList()
    val order = (wanted + ids.filter { it !in wanted }).toMutableList()
    // De la dernière à la première : chacune passe devant la précédente.
    for (id in listOf(RAIL_THEMED_SHOWS, RAIL_THEMED_FILMS, RAIL_SEASON)) {
        if (wanted.isNotEmpty() && id !in wanted && order.remove(id)) {
            order.add(order.indexOf(RAIL_WATCHLIST).takeIf { RAIL_WATCHLIST in wanted }?.plus(1) ?: 1, id)
        }
    }
    return order
}

/** Ids des rangées À AFFICHER, dans l'ordre choisi et sans les masquées. */
fun orderedRailIds(all: List<RailInfo>, prefs: HomeRowPrefs?): List<String> {
    if (prefs == null) return all.map { it.id }
    val hidden = prefs.hidden.toSet()
    return fullRailOrder(all, prefs).filter { it !in hidden }
}

/** L'aperçu (bande-annonce, ou direct d'une chaîne) démarre-t-il de lui-même dans le bandeau pour cette rangée ? Oui tant qu'on ne l'a pas coupé. */
fun autoTrailer(railId: String?, prefs: HomeRowPrefs?): Boolean = prefs == null || railId !in prefs.noTrailer

@Composable
fun HomeConfigScreen(
    settings: AppSettings,
    libraries: List<PlexDirectory>,
    scaffold: NavScaffoldFn,
    forLauncher: Boolean = false,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val all = allRails(libraries, launcherExtras = forLauncher)
    val byId = all.associateBy { it.id }
    val season = remember { seasonalPick(LocalDate.now()) }
    // L'accueil de l'app et celui du launcher ont chacun leur propre liste de rangées.
    val prefs = if (forLauncher) settings.launcherRows else settings.homeRows
    val order = fullRailOrder(all, prefs)
    val hidden = prefs?.hidden?.toSet() ?: emptySet()

    // Seul l'accueil télé joue les bandes-annonces, et pas sur un appareil d'entrée de gamme.
    val trailerSetting = forLauncher && !app.lowEnd

    fun save(newOrder: List<String> = order, newHidden: Set<String> = hidden, newNoTrailer: List<String> = prefs?.noTrailer.orEmpty()) {
        val value = HomeRowPrefs(newOrder, newHidden.toList(), newNoTrailer)
        scope.launch { app.settings.update { if (forLauncher) it.copy(launcherRows = value) else it.copy(homeRows = value) } }
    }
    fun move(id: String, delta: Int) {
        val list = order.toMutableList()
        val i = list.indexOf(id)
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.size) return
        list.removeAt(i)
        list.add(j, id)
        save(newOrder = list)
    }
    fun toggle(id: String) {
        save(newHidden = if (id in hidden) hidden - id else hidden + id)
    }
    fun toggleTrailer(id: String) {
        val off = prefs?.noTrailer.orEmpty()
        save(newNoTrailer = if (id in off) off - id else off + id)
    }

    val phone = LocalIsPhone.current
    val firstRow = remember { FocusRequester() }
    // Le bouton de réinitialisation est au-dessus des rangées mais ne prend pas la sélection à l'ouverture :
    // il ne devient atteignable à la télécommande qu'une fois la sélection posée sur une rangée.
    var rowSelected by remember { mutableStateOf(false) }
    var pickThemes by remember { mutableStateOf(false) }
    if (pickThemes) ThemesPanel(settings.themes, onClose = { pickThemes = false })
    var confirmReset by remember { mutableStateOf(false) }
    if (confirmReset) {
        ConfirmPanel(
            title = "Réinitialiser l'accueil ?",
            message = if (trailerSetting) "L'ordre des rangées, celles que tu as masquées et tes choix de bande-annonce reviendront aux réglages d'origine."
            else "L'ordre des rangées et celles que tu as masquées reviendront aux réglages d'origine.",
            confirmLabel = "Réinitialiser",
            onConfirm = {
                confirmReset = false
                scope.launch {
                    app.settings.update { if (forLauncher) it.copy(launcherRows = null) else it.copy(homeRows = null) }
                    // Le bouton disparaît avec la sélection : on la rend à la première rangée.
                    firstRow.requestWhenReady()
                }
            },
            onClose = { confirmReset = false },
        )
    }

    scaffold(Routes.HOME_CONFIG, true) {
        Column(
            Modifier.fillMaxSize().background(Palette.Night)
                // Sans ça, l'entrée se ferait sur l'élément le plus à gauche : « Mes thèmes », plus bas dans la liste.
                .focusProperties { onEnter = { if (!rowSelected) runCatching { firstRow.requestFocus() } } }
                .focusGroup(),
        ) {
            Column(Modifier.padding(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 16.dp, bottom = 4.dp)) {
                Text(if (forLauncher) "Organiser l'accueil" else "Organiser l'accueil de l'app", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
                Text(
                    "Range les rangées avec les flèches et choisis celles à afficher. Une rangée vide ne s'affiche pas, même cochée." +
                        if (trailerSetting) " L'interrupteur lance ou non l'aperçu tout seul sur la rangée." else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = 12.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("reset") {
                    if (prefs != null) {
                        PillButton("Réinitialiser l'accueil", { confirmReset = true }, Modifier.focusProperties { canFocus = rowSelected })
                    }
                }
                items(order, key = { it }) { id ->
                    val info = byId[id] ?: return@items
                    val visible = id !in hidden
                    val first = order.first() == id
                    val last = order.last() == id
                    val themed = id == RAIL_THEMED_FILMS || id == RAIL_THEMED_SHOWS
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (first) Modifier.focusRequester(firstRow) else Modifier)
                            .onFocusChanged { if (it.hasFocus) rowSelected = true }
                            .background(Palette.Surface.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(info.label, style = MaterialTheme.typography.titleMedium, color = if (visible) Palette.Text else Palette.Muted, maxLines = 2)
                            val state = if (visible) "Affiché" else "Masqué"
                            // Son nom ne dit pas ce qu'elle montre, et hors saison elle n'est pas à l'accueil.
                            val now = when (id) {
                                RAIL_SEASON -> " · ${season?.title ?: "revient à la prochaine fête"}"
                                RAIL_THEMED_FILMS, RAIL_THEMED_SHOWS -> " · ${themesSummary(settings.themes)}"
                                else -> ""
                            }
                            Text(state + now, style = MaterialTheme.typography.bodySmall, color = if (visible) Palette.Beacon else Palette.Muted)
                            if (themed && phone) PillButton("Mes thèmes", { pickThemes = true }, Modifier.padding(top = 8.dp), selected = true)
                        }
                        // À la hauteur des autres boutons : plus bas, la télécommande y passerait en descendant la liste.
                        if (themed && !phone) PillButton("Mes thèmes", { pickThemes = true }, selected = true)
                        if (trailerSetting) {
                            TrailerSwitch(if (id == RAIL_LIVE) "Aperçu auto" else "Bande-annonce auto", checked = autoTrailer(id, prefs), dimmed = !visible) { toggleTrailer(id) }
                        }
                        ArrowButton(Icons.Default.KeyboardArrowUp, enabled = !first) { move(id, -1) }
                        ArrowButton(Icons.Default.KeyboardArrowDown, enabled = !last) { move(id, +1) }
                        PillButton(if (visible) "Affiché" else "Masqué", { toggle(id) }, selected = visible)
                    }
                }
            }
        }
    }
}

/** Interrupteur « Bande-annonce auto » d'une rangée (« Aperçu auto » pour les chaînes). Estompé si la rangée est masquée, mais toujours réglable. */
@Composable
private fun TrailerSwitch(label: String, checked: Boolean, dimmed: Boolean, onToggle: () -> Unit) {
    FocusBox(
        onClick = onToggle,
        modifier = Modifier.semantics(mergeDescendants = true) {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        shape = CircleShape,
        focusedScale = 1.04f,
    ) { focused ->
        Row(
            Modifier.background(if (focused) Palette.Raised else Palette.Surface.copy(alpha = 0.85f)).padding(start = 16.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (focused || (checked && !dimmed)) Palette.Text else Palette.Muted,
                maxLines = 1,
            )
            Box(Modifier.alpha(if (dimmed && !focused) 0.45f else 1f)) { SwitchTrack(checked, focused) }
        }
    }
}

@Composable
private fun ArrowButton(icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    FocusBox(onClick = { if (enabled) onClick() }, shape = CircleShape, focusedScale = 1.05f) { focused ->
        Box(
            Modifier
                .background(if (focused) Palette.Focus else Palette.Raised)
                .padding(10.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = when {
                    focused -> Palette.OnFocus
                    enabled -> Palette.Text
                    else -> Palette.Muted.copy(alpha = 0.4f)
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
