package io.github.gmalfray.homing.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

/**
 * Dicte un titre avec la reconnaissance vocale intégrée (micro de la télécommande), en français, et
 * écrit le texte en direct dans le champ (résultats partiels), sans l'overlay du système qui, lui,
 * masquait l'écran et ne rendait le texte qu'à la fin. Repli sur l'overlay système si la
 * reconnaissance intégrée n'est pas disponible sur l'appareil.
 */
@Composable
internal fun VoiceSearchButton(
    onResult: (String) -> Unit,
    onFinal: (String) -> Unit = {},
    onListening: (Boolean) -> Unit = {},
    launcher: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var listening by remember { mutableStateOf(false) }
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }

    fun spoken(results: Bundle?): String? =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true; onListening(true) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false; onListening(false) }
            override fun onError(error: Int) { listening = false; onListening(false) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
            // Au fil des mots : on remplit le champ en direct.
            override fun onPartialResults(partialResults: Bundle?) { spoken(partialResults)?.let(onResult) }
            override fun onResults(results: Bundle?) { listening = false; onListening(false); spoken(results)?.let { onResult(it); onFinal(it) } }
        })
        onDispose { recognizer?.destroy() }
    }

    // Repli : l'ancien overlay système, seulement si la reconnaissance intégrée manque.
    val fallback = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!text.isNullOrBlank()) { onResult(text); onFinal(text) }
    }

    fun listenIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    }

    fun start() {
        if (recognizer == null) {
            runCatching { fallback.launch(listenIntent().putExtra(RecognizerIntent.EXTRA_PROMPT, "Dites un titre")) }
            return
        }
        if (listening) recognizer.stopListening() else runCatching { recognizer.startListening(listenIntent()) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start()
    }

    FocusBox(
        onClick = {
            when {
                recognizer == null -> start()
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> start()
                else -> permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        modifier = modifier,
        shape = CircleShape,
        focusedScale = if (launcher) 1.08f else 1.12f,
        focusBorderColor = if (launcher) Color.Transparent else Palette.Beacon,
    ) { focused ->
        val circle = when {
            listening -> Palette.Danger // à l'écoute : repère d'enregistrement
            launcher -> if (focused) TvPalette.Focus else TvPalette.Veil
            focused -> Palette.Focus
            else -> Palette.Surface
        }
        Box(Modifier.size(if (launcher) 56.dp else 60.dp).background(circle, CircleShape), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Default.Mic,
                contentDescription = "Recherche vocale",
                tint = if (listening || focused) (if (launcher) TvPalette.OnFocus else Palette.OnBeacon) else Palette.Text,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}
