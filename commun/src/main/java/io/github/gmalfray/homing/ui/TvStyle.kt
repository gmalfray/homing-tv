package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Couleurs du style télé, celui du launcher : fond quasi noir, sélection blanche, commandes translucides.
 * Les textes et l'ambre (marque et états) restent ceux de [Palette].
 */
object TvPalette {
    val Background = Color(0xFF0B0B0D)

    /** Carte dont l'image n'est pas encore chargée. */
    val Card = Color(0xFF1B1C20)

    /** Contour ou remplissage de l'élément sélectionné, et ce qui s'écrit dessus. */
    val Focus = Color.White
    val OnFocus = Color(0xFF101114)

    /** Remplissage translucide des commandes : au repos, sélectionnées sans être pleines, et discrètes. */
    val Veil = Color.White.copy(alpha = 0.12f)
    val VeilFocused = Color.White.copy(alpha = 0.16f)
    val VeilFaint = Color.White.copy(alpha = 0.06f)
}

/** Bouton rond du style télé : translucide au repos, blanc quand il est sélectionné. */
@Composable
internal fun TvIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    onFocus: () -> Unit = {},
) {
    FocusBox(onClick = onClick, modifier = modifier, onFocus = onFocus, shape = CircleShape, focusedScale = 1.08f, focusBorderColor = Color.Transparent) { focused ->
        Box(
            Modifier.size(size).background(if (focused) TvPalette.Focus else TvPalette.Veil),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (focused) TvPalette.OnFocus else Palette.Text, modifier = Modifier.size(iconSize))
        }
    }
}

/** Pastille du style télé, avec son libellé : translucide au repos, blanche quand elle est sélectionnée. */
@Composable
internal fun TvPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    FocusBox(onClick = onClick, modifier = modifier, shape = CircleShape, focusedScale = 1.04f, focusBorderColor = Color.Transparent) { focused ->
        val foreground = if (focused) TvPalette.OnFocus else Palette.Text
        Row(
            Modifier.background(if (focused) TvPalette.Focus else TvPalette.Veil).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(18.dp))
            Text(text, color = foreground, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
