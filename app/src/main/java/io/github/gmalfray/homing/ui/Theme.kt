package io.github.gmalfray.homing.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.R

/** Une balise ambre dans un ciel de nuit : c'est elle qui marque l'élément sélectionné. */
object Palette {
    /**
     * Vrai sur une télé : la sélection à la télécommande est blanche, comme dans le launcher. Fixé au démarrage,
     * avant tout affichage (voir HomingApp) ; un appareil ne change pas de nature en cours de route.
     */
    var television = false

    private fun pick(phone: Color, tv: Color) = if (television) tv else phone

    /** Fonds quasi noirs, communs à la télé et au téléphone. */
    val Night = TvPalette.Background
    val Surface = Color(0xFF18191D)
    val Raised = Color(0xFF26282D)
    val Line = Color(0xFF3A3C43)
    val Text = Color(0xFFEEF0F7)
    val Muted = Color(0xFF9AA3BD)

    /** Ambre : la marque et les états (en cours, choisi). La sélection à la télécommande, c'est [Focus]. */
    val Beacon = Color(0xFFFFB23E)
    val OnBeacon = Color(0xFF1A1204)

    /** Élément visé par la télécommande, et ce qui s'écrit dessus. */
    val Focus get() = pick(Beacon, TvPalette.Focus)
    val OnFocus get() = pick(OnBeacon, TvPalette.OnFocus)
    val Danger = Color(0xFFFF7A6B)
    val Good = Color(0xFF7FD6A4)
    val Followed = Color(0xFF6FB7FF)
}

private fun bricolage(weight: Int) = Font(
    R.font.bricolage_grotesque,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Display = FontFamily(bricolage(500), bricolage(700), bricolage(800))

private fun dmSans(weight: Int) = Font(
    R.font.dm_sans,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Police de corps : DM Sans, lisible et moderne, qui se marie avec Bricolage des titres (résumés, libellés, listes). */
val Body = FontFamily(dmSans(400), dmSans(500), dmSans(600), dmSans(700))

val LocalApp = staticCompositionLocalOf<HomingApp> { error("HomingApp absent") }

/**
 * Cible de focus vers laquelle la flèche de retour (en surimpression, hors du contenu) renvoie quand on
 * appuie sur Bas ou Droite. Chaque fiche empilée y inscrit le focus de son contenu le temps qu'elle est
 * à l'écran : sans ça, le focus peut rester piégé sur la flèche (le D-pad vers le bas ne tombe que sur
 * l'affiche, non focusable, et ne trouve aucune cible).
 */
val LocalDetailFocusTarget = staticCompositionLocalOf<MutableState<FocusRequester?>?> { null }

/**
 * Lien entre la flèche de retour et ce qui est à sa droite sur la même ligne (onglets de saison d'une série).
 * [right] : où va Droite depuis la flèche ; null, c'est le contenu de la fiche ([LocalDetailFocusTarget]).
 * [arrow] : la flèche elle-même, null quand elle n'est pas à l'écran. [focused] : elle a le focus.
 */
class BackArrowLink {
    var right by mutableStateOf<FocusRequester?>(null)
    var arrow by mutableStateOf<FocusRequester?>(null)
    var focused by mutableStateOf(false)
}

val LocalBackArrowLink = staticCompositionLocalOf<BackArrowLink?> { null }

/**
 * Pages défilées, dont le contenu passerait sous l'horloge et la flèche de retour en surimpression : tant qu'il y
 * en a une, elles s'effacent. Chaque page s'y inscrit avec [HideClockWhen].
 */
val LocalClockCovers = staticCompositionLocalOf<SnapshotStateList<Any>?> { null }

/**
 * À poser sur la première rangée d'une page : sur télé, le focus qui y remonte laisse la page décalée de sa marge
 * du haut. On la ramène tout en haut, une fois passé le défilement automatique du focus.
 */
@Composable
fun Modifier.returnsToTop(list: LazyListState): Modifier {
    if (LocalIsPhone.current) return this
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, list) {
        if (focused) repeat(6) {
            delay(40)
            if (list.canScrollBackward) list.scrollToItem(0)
        }
    }
    return onFocusChanged { focused = it.hasFocus }
}

/** Efface l'horloge et la flèche de retour sur télé, ou met un fond derrière la flèche sur téléphone, tant que [scrolled] est vrai et que l'écran appelant est affiché. */
@Composable
fun HideClockWhen(scrolled: () -> Boolean) {
    val covers = LocalClockCovers.current ?: return
    val current by rememberUpdatedState(scrolled)
    val self = remember { Any() }
    LaunchedEffect(covers) {
        snapshotFlow { current() }.collect { if (it) { if (self !in covers) covers.add(self) } else covers.remove(self) }
    }
    DisposableEffect(covers) { onDispose { covers.remove(self) } }
}

@Composable
fun HomingTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Beacon,
            onPrimary = Palette.OnBeacon,
            background = Palette.Night,
            onBackground = Palette.Text,
            surface = Palette.Surface,
            onSurface = Palette.Text,
            surfaceVariant = Palette.Raised,
            onSurfaceVariant = Palette.Muted,
            outline = Palette.Line,
            error = Palette.Danger,
        ),
        typography = base.copy(
            displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, lineHeight = 48.sp),
            headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
            headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
            titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
            titleMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 22.sp),
            bodyLarge = base.bodyLarge.copy(fontFamily = Body, fontSize = 17.sp, lineHeight = 26.sp),
            bodyMedium = base.bodyMedium.copy(fontFamily = Body, fontSize = 15.sp, lineHeight = 22.sp),
            bodySmall = base.bodySmall.copy(fontFamily = Body),
            labelLarge = base.labelLarge.copy(fontFamily = Body, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            labelMedium = base.labelMedium.copy(fontFamily = Body),
            labelSmall = base.labelSmall.copy(fontFamily = Body),
        ),
        content = content,
    )
}
