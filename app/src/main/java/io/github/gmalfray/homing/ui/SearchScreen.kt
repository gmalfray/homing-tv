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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.gmalfray.homing.Routes
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.plex.PlexClient
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.search.seasonalPick
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun SearchScreen(
    settings: AppSettings,
    scaffold: NavScaffoldFn,
    onOpen: (String) -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
    onOpenSeason: () -> Unit,
) {
    scaffold(Routes.SEARCH, false) {
        SearchPanel(settings = settings, onOpen = onOpen, onOpenDiscover = onOpenDiscover, onOpenSeason = onOpenSeason)
    }
}

/**
 * Corps de la recherche : champ, dictée vocale et résultats (bibliothèque Plex + fiches TMDb à
 * télécharger), commun à l'écran de l'app et au launcher. Avec [launcher], il en prend l'habillage : pastilles
 * translucides, focus blanc, horloge sur la ligne du champ et cartes paysage ; [onFocusBackdrop] donne alors le
 * grand visuel du titre sélectionné.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SearchPanel(
    settings: AppSettings,
    onOpen: (String) -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
    onOpenSeason: () -> Unit,
    modifier: Modifier = Modifier,
    launcher: Boolean = false,
    onFocusBackdrop: (String?) -> Unit = {},
) {
    val app = LocalApp.current
    val followed = rememberFollowed()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    // Au retour d'une fiche, les résultats sont repris aussitôt : le focus y retrouve l'affiche ouverte.
    val restored = remember { app.titleSearch.lastResults(query.trim(), settings) }
    // Vrai pour la seule première passe : ensuite, toute frappe relance la recherche.
    var justRestored by remember { mutableStateOf(restored != null) }
    var libraryResults by remember { mutableStateOf(restored?.library) }
    var tmdbResults by remember { mutableStateOf(restored?.tmdb) }
    // Numéro de la recherche affichée par chaque rangée : une recherche, même déjà faite, y repart du début.
    // Au retour d'une fiche le texte n'a pas changé, donc le numéro non plus, et les rangées gardent leur place.
    var lastSearch by rememberSaveable { mutableStateOf("") }
    var searchNumber by rememberSaveable { mutableIntStateOf(0) }
    var libraryNumber by rememberSaveable { mutableIntStateOf(0) }
    var tmdbNumber by rememberSaveable { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    // Services qui n'ont pas répondu à la dernière recherche : leur silence n'est pas « rien trouvé ».
    var plexDown by remember { mutableStateOf(false) }
    var tmdbDown by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val voiceFocus = remember { FocusRequester() }
    val libraryFocus = remember { FocusRequester() }
    var tmdbFocused by remember { mutableStateOf(false) }

    val history by remember { app.searchHistory.flow }.collectAsStateWithLifecycle(initialValue = emptyList())
    // Écriture dans la portée de l'app : cet écran peut disparaître dès qu'un résultat est ouvert.
    fun saveSearch(text: String) { app.scope.launch { app.searchHistory.add(text) } }

    // Rien de tapé : un bouton ouvre la sélection du moment.
    val season = remember { seasonalPick(LocalDate.now()) }

    LaunchedEffect(settings.plexServerUrl, settings.plexServerToken) { app.titleSearch.prepare(settings) }

    // Au fil de la frappe (ou après la dictée) : bibliothèque Plex d'abord, puis fiches TMDb à ouvrir.
    LaunchedEffect(query, attempt) {
        val wanted = query.trim()
        val alreadyShown = justRestored && wanted == lastSearch
        justRestored = false
        if (wanted.length < 2) {
            libraryResults = null
            tmdbResults = null
            plexDown = false
            tmdbDown = false
            searching = false
            lastSearch = ""
            return@LaunchedEffect
        }
        // Résultats déjà à l'écran, au retour d'une fiche : rien à redemander.
        if (alreadyShown) return@LaunchedEffect
        searching = true
        delay(400)
        if (wanted != lastSearch) {
            lastSearch = wanted
            searchNumber++
        }
        app.titleSearch.search(wanted, settings).collect { results ->
            val onTmdb = tmdbFocused
            libraryNumber = searchNumber
            libraryResults = results.library
            plexDown = results.plexDown
            tmdbDown = results.tmdbDown
            // En attendant TMDb, sa rangée précédente reste en place : pas de clignotement à chaque lettre.
            results.tmdb?.let { tmdbNumber = searchNumber; tmdbResults = it }
            searching = !results.done
            // La carte sélectionnée a pu passer dans la rangée de la bibliothèque : la sélection l'y suit.
            if (onTmdb && results.library.isNotEmpty()) {
                repeat(2) { withFrameNanos { } }
                if (!tmdbFocused || tmdbResults.orEmpty().all { inLibrary(it, results.library) }) libraryFocus.requestWhenReady()
            }
        }
    }

    // Plex de retour : la recherche affichée est refaite, pour retrouver ce que la bibliothèque possède.
    var retryFocused by remember { mutableStateOf(false) }
    AutoRetry(plexDown && !searching) {
        if (runCatching { app.plex.libraries() }.isSuccess) {
            if (retryFocused) voiceFocus.requestFocus()
            attempt++
        }
    }

    // On arrive avec le micro sélectionné : OK de la télécommande = dicter tout de suite.
    val returnFocus = LocalReturnFocus.current
    LaunchedEffect(Unit) { if (returnFocus?.awaitRestored() != true) runCatching { voiceFocus.requestFocus() } }
    var voiceListening by remember { mutableStateOf(false) }

    LazyColumn(modifier = modifier, contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "field") {
                Column(Modifier.padding(start = LocalScreenPadding.current, end = LocalScreenPadding.current, top = if (launcher) 22.dp else 24.dp, bottom = 12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        VoiceSearchButton(onResult = { query = it }, onFinal = { saveSearch(it) }, onListening = { voiceListening = it }, launcher = launcher, modifier = Modifier.focusRequester(voiceFocus))
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text("Un film, une série") },
                            textStyle = MaterialTheme.typography.titleLarge,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { saveSearch(query); keyboard?.hide() }),
                            colors = if (launcher) {
                                OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = TvPalette.Focus,
                                    unfocusedBorderColor = Color.Transparent,
                                    cursorColor = TvPalette.Focus,
                                    focusedContainerColor = TvPalette.VeilFocused,
                                    unfocusedContainerColor = TvPalette.Veil,
                                )
                            } else {
                                OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Palette.Focus,
                                    unfocusedBorderColor = Palette.Line,
                                    cursorColor = Palette.Focus,
                                    focusedContainerColor = Palette.Surface,
                                    unfocusedContainerColor = Palette.Surface,
                                )
                            },
                            shape = if (launcher) CircleShape else RoundedCornerShape(14.dp),
                            // Sur Android TV, le clavier à l'écran ne s'ouvre pas tout seul : on le
                            // demande dès que le champ prend le focus.
                            modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) keyboard?.show() },
                        )
                        if (launcher) LauncherClock()
                    }
                    Text(
                        when {
                            voiceListening -> "À l'écoute… dicte ton titre, il s'écrit en direct."
                            searching -> "Recherche en cours…"
                            LocalIsPhone.current -> "Touche le micro pour dicter ton titre."
                            else -> "OK pour dicter. Pour taper, va sur le champ : le clavier s'ouvre."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (voiceListening || searching) Palette.Beacon else Palette.Muted,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }

            if (query.trim().length < 2 && season != null && settings.tmdbReady) {
                item(key = "season") {
                    val placed = Modifier.padding(start = LocalScreenPadding.current, top = 4.dp, bottom = 20.dp)
                    if (launcher) TvPill(season.invitation, onOpenSeason, placed, Icons.Default.Celebration)
                    else PillButton(season.invitation, onOpenSeason, placed, icon = Icons.Default.Celebration)
                }
            }

            if (query.trim().length < 2 && history.isNotEmpty()) {
                item(key = "history") {
                    // La puce choisie disparaît avec la rangée : on rend d'abord le focus au micro, juste au-dessus.
                    RecentSearches(
                        history,
                        launcher = launcher,
                        onPick = { voiceFocus.requestFocus(); query = it; saveSearch(it) },
                        onClear = { voiceFocus.requestFocus(); app.scope.launch { app.searchHistory.clear() } },
                    )
                }
            }

            val lib = libraryResults
            // Ce que la bibliothèque a déjà est dans sa rangée, et n'est pas répété parmi les titres à télécharger.
            val tmdb = tmdbResults?.filterNot { inLibrary(it, lib.orEmpty()) }
            if (plexDown && !searching && !(lib.isNullOrEmpty() && tmdb.isNullOrEmpty())) {
                item(key = "plexDown") {
                    StatusNote(
                        "Plex ne répond pas : certains de ces titres sont peut-être déjà dans ta bibliothèque.",
                        Modifier.padding(start = LocalScreenPadding.current, bottom = 14.dp),
                    )
                }
            }
            if (!lib.isNullOrEmpty()) {
                item(key = "library:$libraryNumber") {
                    val open: (PlexItem) -> Unit = { saveSearch(query); onOpen(it.ratingKey) }
                    Box(Modifier.focusRequester(libraryFocus).focusGroup()) {
                        if (launcher) {
                            LandscapeRow(
                                "Dans ta bibliothèque", lib, settings,
                                onOpen = open,
                                onFocus = { onFocusBackdrop(PlexClient.imageUrl(settings, it.backdropPath, 1280, 720)) },
                                cornerOf = { it.year?.toString() },
                                // Le titre en toutes lettres : un logo en langue originale ne dirait pas pourquoi il sort ici.
                                showLogos = false,
                            )
                        } else {
                            PosterRow("Dans ta bibliothèque", lib, settings, onOpen = open)
                        }
                    }
                }
            }
            if (!tmdb.isNullOrEmpty()) {
                item(key = "tmdb:$tmdbNumber") {
                    val title = if (lib.isNullOrEmpty() || plexDown) "Films et séries" else "À télécharger"
                    // Plex en panne : on ne sait pas ce qui manque, donc rien n'est annoncé « à télécharger ».
                    val badgeOf: (TmdbItem) -> LibraryBadge? = { unverifiedBadge(owned = false, settings.indexerReady && !plexDown, followed(it.kind, it.id)) }
                    val open: (TmdbItem) -> Unit = { saveSearch(query); onOpenDiscover(it.kind, it.id) }
                    Box(Modifier.onFocusChanged { tmdbFocused = it.hasFocus }) {
                        if (launcher) {
                            TmdbLandscapeRow(
                                title, tmdb,
                                onOpen = open,
                                onFocus = { onFocusBackdrop(TmdbClient.backdrop(it.backdropPath)) },
                                cornerOf = { it.year?.toString() },
                                badgeOf = badgeOf,
                                showLogos = false,
                            )
                        } else {
                            TmdbRow(title, tmdb, badgeOf = badgeOf, onOpen = open)
                        }
                    }
                }
            }
            if ((lib != null || tmdb != null) && !searching && lib.isNullOrEmpty() && tmdb.isNullOrEmpty()) {
                item(key = "empty") {
                    Column(Modifier.padding(horizontal = LocalScreenPadding.current, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (plexDown || tmdbDown) {
                            Text("La recherche n'a pas pu se faire.", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                            Text(
                                if (plexDown && tmdbDown) "Ni Plex ni TMDb ne répondent : vérifie la connexion." else "${if (plexDown) "Plex" else "TMDb"} ne répond pas pour le moment.",
                                style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
                            )
                            // Rend d'abord le focus au micro : le bouton s'efface pendant la recherche.
                            PillButton("Réessayer", { voiceFocus.requestFocus(); attempt++ }, Modifier.onFocusChanged { retryFocused = it.isFocused })
                        } else {
                            Text("Rien trouvé pour « ${query.trim()} ».", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                        }
                        if (!settings.tmdbReady) {
                            Text("Ajoute ta clé API TMDb dans Réglages pour chercher des films et séries à télécharger.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                        }
                    }
                }
            }
        }
}

/** Vrai si [title] est l'un de ceux trouvés dans la bibliothèque : même identifiant, sinon même titre à un an près. */
internal fun inLibrary(title: TmdbItem, library: List<PlexItem>): Boolean {
    val type = if (title.kind == MediaKind.TV) "show" else "movie"
    val name = normalizeTitle(title.displayTitle)
    return library.any { owned ->
        val gap = owned.year?.let { a -> title.year?.let { b -> kotlin.math.abs(a - b) } }
        owned.type == type && (owned.tmdbId == title.id || normalizeTitle(owned.displayTitle) == name && (gap == null && owned.tmdbId == null || gap != null && gap <= 1))
    }
}

/**
 * Recherche ouverte depuis la loupe du launcher : même fond que l'accueil, qui reste en place à l'ouverture
 * ([backdropUrl], le visuel du bandeau) puis suit le titre sélectionné dans les résultats.
 */
@Composable
internal fun LauncherSearch(
    settings: AppSettings,
    backdropUrl: String?,
    onOpen: (String) -> Unit,
    onOpenDiscover: (MediaKind, Int) -> Unit,
    onOpenSeason: () -> Unit,
) {
    var focused by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(backdropUrl) }
    // Comme sur l'accueil : le fond attend que la sélection se pose, pour ne rien charger en défilement rapide.
    LaunchedEffect(focused) {
        if (focused != null) {
            delay(140)
            shown = focused
        }
    }
    Box(Modifier.fillMaxSize()) {
        LauncherBackdrop(shown)
        // Voile de plus que sur l'accueil : ici le texte et les cartes couvrent tout l'écran, partie claire comprise.
        Box(Modifier.fillMaxSize().background(TvPalette.Background.copy(alpha = 0.45f)))
        SearchPanel(
            settings = settings,
            onOpen = onOpen,
            onOpenDiscover = onOpenDiscover,
            onOpenSeason = onOpenSeason,
            launcher = true,
            onFocusBackdrop = { focused = it },
        )
    }
}

/** Recherches récentes, en puces à relancer d'un appui, avec de quoi tout effacer au bout de la rangée. */
@Composable
private fun RecentSearches(queries: List<String>, launcher: Boolean, onPick: (String) -> Unit, onClear: () -> Unit) {
    // En descendant du champ, on arrive sur la recherche la plus récente et non sur la puce la mieux alignée.
    val first = remember { FocusRequester() }
    val Chip: @Composable (String, ImageVector, Modifier, () -> Unit) -> Unit = { text, icon, modifier, onClick ->
        if (launcher) TvPill(text, onClick, modifier, icon) else PillButton(text, onClick, modifier, icon = icon)
    }
    Column(Modifier.padding(bottom = 20.dp)) {
        Text(
            "Recherches récentes",
            style = if (launcher) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            color = Palette.Text,
            modifier = Modifier.padding(start = LocalScreenPadding.current, bottom = 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = LocalScreenPadding.current, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down) runCatching { first.requestFocus() } } }.focusGroup(),
        ) {
            itemsIndexed(queries, key = { _, text -> "q:$text" }) { i, text ->
                Chip(text, Icons.Default.History, if (i == 0) Modifier.focusRequester(first) else Modifier) { onPick(text) }
            }
            item(key = "clear") { Chip("Effacer l'historique", Icons.Default.Delete, Modifier, onClear) }
        }
    }
}

/**
 * Dicte un titre avec la reconnaissance vocale intégrée (micro de la télécommande), en français, et
 * écrit le texte en direct dans le champ (résultats partiels), sans l'overlay du système qui, lui,
 * masquait l'écran et ne rendait le texte qu'à la fin. Repli sur l'overlay système si la
 * reconnaissance intégrée n'est pas disponible sur l'appareil.
 */
@Composable
private fun VoiceSearchButton(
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
