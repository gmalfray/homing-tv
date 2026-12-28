package io.github.gmalfray.homing.ui

import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.gmalfray.homing.data.launcher.SystemNotice
import io.github.gmalfray.homing.data.launcher.SystemNotices

// --- Notifications du système : cloche de la barre du haut et liste ---

/** Cloche de la barre du haut, avec le nombre de notifications. Le nombre est dans le bouton : il ne prend pas de place. */
@Composable
internal fun NotificationBell(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        TvIconButton(Icons.Default.Notifications, if (count == 1) "1 notification" else "$count notifications", onClick)
        Box(
            // Au-dessus du bouton, que la sélection fait passer au premier plan.
            Modifier.align(Alignment.TopEnd).zIndex(2f).widthIn(min = 16.dp).background(Palette.Beacon, CircleShape).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (count > 9) "9+" else "$count", style = MaterialTheme.typography.labelSmall, color = Palette.OnBeacon, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * Liste des notifications en cours. [notices] vaut null tant qu'Android ne les transmet pas. Sans l'accès
 * ([accessGranted]), le panneau dit quoi faire ; [onRequestAccess] est null si l'appareil n'a pas l'écran pour.
 */
@Composable
internal fun NotificationsDialog(
    notices: List<SystemNotice>?,
    accessGranted: Boolean,
    onRequestAccess: (() -> Unit)?,
    onOpen: (SystemNotice) -> Unit,
    onDismiss: (List<SystemNotice>) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val list = notices.orEmpty().takeIf { accessGranted }.orEmpty()
    val clearable = list.filter { it.dismissible }
    val focus = remember { FocusRequester() }
    // Ligne qu'on vient d'effacer : le focus va à celle qui prend sa place, au lieu de remonter en tête.
    var erased by remember { mutableIntStateOf(-1) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.96f)).ignoreHeldOk(),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(24.dp)) {
                Text("Notifications", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
                val message = when {
                    !accessGranted && onRequestAccess != null -> "Pour les voir ici, autorise Homing à lire les notifications."
                    !accessGranted -> "Homing n'a pas encore le droit de les lire. Sur cet appareil, il se donne depuis un ordinateur : " +
                        "suis le guide docs/launcher-freebox.md, sur github.com/gmalfray/homing-tv."
                    notices == null -> "Android n'a pas encore transmis les notifications à Homing."
                    list.isEmpty() -> "Aucune notification pour le moment."
                    clearable.isEmpty() -> "OK pour ouvrir."
                    else -> "OK pour ouvrir, appui long pour effacer."
                }
                Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                if (list.isEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!accessGranted && onRequestAccess != null) TvPill("Autoriser", onRequestAccess, Modifier.focusRequester(focus))
                        TvPill("Fermer", onClose, if (accessGranted || onRequestAccess == null) Modifier.focusRequester(focus) else Modifier)
                    }
                } else {
                    LazyColumn(
                        // Quatre lignes et le début de la suivante : on voit que la liste continue.
                        Modifier.heightIn(max = 330.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(list, key = { _, it -> it.key }) { index, notice ->
                            NoticeRow(
                                notice,
                                onClick = { onOpen(notice) },
                                onLongClick = {
                                    if (notice.dismissible) { erased = index; onDismiss(listOf(notice)) }
                                    else Toast.makeText(context, "Android ne permet pas d'effacer celle-ci", Toast.LENGTH_SHORT).show()
                                },
                                modifier = if (index == erased.coerceIn(0, list.lastIndex)) Modifier.focusRequester(focus) else Modifier,
                            )
                        }
                    }
                    if (clearable.size > 1) TvPill("Tout effacer", { erased = 0; onDismiss(clearable) }, Modifier.padding(top = 14.dp))
                }
            }
        }
        LaunchedEffect(list.isEmpty()) { focus.requestWhenReady() }
        LaunchedEffect(list.map { it.key }) {
            if (erased >= 0) { focus.requestWhenReady(); erased = -1 }
        }
    }
}

@Composable
private fun NoticeRow(notice: SystemNotice, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, onLongClick = onLongClick, shape = shape, focusedScale = 1f, focusBorderColor = TvPalette.Focus, modifier = modifier.fillMaxWidth()) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) TvPalette.VeilFocused else TvPalette.VeilFaint).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                val icon = remember(notice.icon) { notice.icon?.toImageBitmap() }
                if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Default.Notifications, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                val age = remember(notice.postedAt) {
                    DateUtils.getRelativeTimeSpanString(notice.postedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                }
                Text("${notice.app} · $age", style = MaterialTheme.typography.labelMedium, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(notice.title, style = MaterialTheme.typography.titleMedium, color = Palette.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                notice.text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}
