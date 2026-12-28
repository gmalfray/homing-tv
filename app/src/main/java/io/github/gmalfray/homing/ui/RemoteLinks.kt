package io.github.gmalfray.homing.ui

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.data.remote.RemoteLink
import io.github.gmalfray.homing.data.remote.TvControlsService
import io.github.gmalfray.homing.data.remote.TvRemote
import io.github.gmalfray.homing.data.remote.cleanPairingCode
import io.github.gmalfray.homing.data.remote.newPairingCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Nom donné à l'appareil dans les réglages d'Android, sinon son modèle. */
private fun deviceName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.ifBlank { null } ?: Build.MODEL

private const val LINKS_MAX = 10

private val CODE_KEYBOARD = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)

private suspend fun HomingApp.keepLink(link: RemoteLink) {
    // La même télé reliée de nouveau remplace l'ancienne liaison. Côté télé, deux téléphones peuvent porter le même nom.
    settings.update { s -> s.copy(remoteLinks = (s.remoteLinks.filter { isTv || it.name != link.name } + link).takeLast(LINKS_MAX), tvControls = true) }
}

/** Télé : montre un code et attend qu'un téléphone le renvoie. */
@Composable
internal fun PhoneLinkDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    var code by remember { mutableStateOf(newPairingCode()) }
    var linked by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) { close.requestWhenReady() }
    LaunchedEffect(Unit) {
        while (linked == null) {
            val link = try {
                app.hearing { TvRemote().pair(code, deviceName(context)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                failure = "La télé n'arrive pas à écouter le réseau : ${e.readable()}"
                break
            }
            // Trop de codes faux : un autre le remplace.
            if (link == null) code = newPairingCode() else { app.keepLink(link); linked = link.name }
        }
    }
    LinkDialog("Relier un téléphone", onDismiss) {
        val name = linked
        when {
            name != null -> Text("$name est relié. Lance une vidéo sur la télé, puis allume l'écran du téléphone : les commandes y sont.", style = MaterialTheme.typography.bodyLarge, color = Palette.Text)
            failure != null -> Text(failure.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = Palette.Danger)
            else -> {
                Text(
                    "Sur le téléphone, connecté au même Wi-Fi, ouvre Homing, puis Réglages, « Commander la télé », et saisis ce code\u00A0:",
                    style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
                )
                Text(code.chunked(4).joinToString(" "), style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 6.sp), color = Palette.Beacon, maxLines = 1, softWrap = false)
            }
        }
        PillButton(if (name != null) "Terminé" else "Annuler", onDismiss, Modifier.focusRequester(close))
    }
}

/** Téléphone : saisie du code montré par la télé. */
@Composable
internal fun TvLinkDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun link() {
        val code = cleanPairingCode(typed)
        if (code == null) { problem = "Le code a 8 lettres et chiffres."; return }
        searching = true
        problem = null
        scope.launch {
            val link = TvControlsService.pair(context, code, deviceName(context))
            searching = false
            if (link == null) problem = "Aucune télé n'a reconnu ce code. Vérifie qu'il est toujours affiché, et que les deux appareils sont sur le même Wi-Fi."
            else { app.keepLink(link); onDismiss() }
        }
    }
    LinkDialog("Relier une télé", onDismiss) {
        Text("Sur la télé, ouvre Homing, puis Réglages, Lecture, « Relier un téléphone ». Un code s'affiche.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        EditField("Code affiché par la télé", typed, keyboard = CODE_KEYBOARD) { typed = it.uppercase() }
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Danger) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(if (searching) "Recherche…" else "Relier", { link() }, enabled = !searching)
            PillButton("Annuler", onDismiss)
        }
    }
}

@Composable
internal fun ForgetLinkDialog(name: String, onDismiss: () -> Unit, onForget: () -> Unit) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancel.requestWhenReady() }
    LinkDialog("Oublier $name\u00A0?", onDismiss) {
        Text("Il faudra un nouveau code pour relier cet appareil.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Oublier", onForget, danger = true)
            PillButton("Annuler", onDismiss, Modifier.focusRequester(cancel))
        }
    }
}

@Composable
private fun LinkDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            content()
        }
    }
}
