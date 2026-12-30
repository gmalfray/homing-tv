package io.github.gmalfray.homing.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

// Textes longs : à la télécommande, une page ne défile que si quelque chose y prend le focus.

/**
 * Zone de texte défilante. Elle prend le focus, puis Haut et Bas la font défiler ; arrivée au bout, la touche
 * repart vers les boutons voisins.
 */
@Composable
internal fun Modifier.remoteScroll(state: ScrollState): Modifier {
    if (LocalIsPhone.current) return verticalScroll(state)
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { SCROLL_STEP.toPx() }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    return border(2.dp, if (focused) Palette.Focus else Color.Transparent, shape)
        .onFocusChanged { focused = it.isFocused }
        .onKeyEvent { event ->
            val distance = when {
                event.type != KeyEventType.KeyDown -> null
                event.key == Key.DirectionDown && state.canScrollForward -> step
                event.key == Key.DirectionUp && state.canScrollBackward -> -step
                else -> null
            } ?: return@onKeyEvent false
            scope.launch { state.animateScrollBy(distance) }
            true
        }
        .focusable()
        .verticalScroll(state)
        .padding(12.dp)
}

private val SCROLL_STEP = 140.dp

/**
 * Texte limité à [maxLines] lignes. S'il est coupé, il devient sélectionnable et OK l'ouvre en entier ; sinon il
 * reste un simple texte, que la télécommande saute. [fitHeight] : le parent borne la hauteur, le texte se coupe aussi
 * à la dernière ligne entière qui y tient, « Lire la suite » comprise.
 */
@Composable
internal fun ExpandableText(
    title: String,
    text: String,
    maxLines: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Palette.Text.copy(alpha = 0.80f),
    onFocus: () -> Unit = {},
    fitHeight: Boolean = false,
) {
    var cut by remember(text, maxLines) { mutableStateOf(false) }
    var open by remember(text) { mutableStateOf(false) }
    if (!cut) {
        Text(text, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) cut = true }, modifier = modifier)
    } else {
        // Décalé de sa marge intérieure : le texte reste aligné sur le reste de la fiche.
        FocusBox({ open = true }, modifier.offset(x = -READ_PADDING), RoundedCornerShape(12.dp), focusedScale = 1f, onFocus = onFocus) { focused ->
            Column(Modifier.background(if (focused) Palette.Raised.copy(alpha = 0.6f) else Color.Transparent).padding(horizontal = READ_PADDING, vertical = 4.dp)) {
                Text(text, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = if (fitHeight) Modifier.weight(1f, fill = false) else Modifier)
                Text("Lire la suite", style = MaterialTheme.typography.labelLarge, color = if (focused) Palette.Text else Palette.Muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
    if (open) ReadingDialog(title, text) { open = false }
}

private val READ_PADDING = 10.dp

/** Un texte en entier, à faire défiler. [action] s'ajoute à côté de « Fermer ». */
@Composable
internal fun ReadingDialog(title: String, text: String, action: (@Composable () -> Unit)? = null, onClose: () -> Unit) {
    val reading = remember { FocusRequester() }
    LaunchedEffect(Unit) { reading.requestWhenReady() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 760.dp).fillMaxWidth().heightIn(max = 480.dp)
                .background(Palette.Surface, RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Une position par texte : passer d'une langue à l'autre repart du début.
            val scroll = remember(text) { ScrollState(0) }
            Column(Modifier.weight(1f, fill = false).focusRequester(reading).remoteScroll(scroll)) {
                Text(text, style = MaterialTheme.typography.bodyLarge, color = Palette.Text.copy(alpha = 0.9f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Fermer", onClose)
                action?.invoke()
            }
        }
    }
}
