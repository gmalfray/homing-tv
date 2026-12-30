package io.github.gmalfray.homing.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.gmalfray.homing.HomeRole
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.SetupStep
import io.github.gmalfray.homing.data.media.RemoteKeysService
import io.github.gmalfray.homing.imposedHome
import kotlinx.coroutines.launch

/** Launcher ou app seule : Homing comme écran d'accueil de la télé, tant qu'un autre peut prendre le relais. */
@Composable
internal fun HomeRolePanel(settings: AppSettings) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val role = remember { HomeRole(context.applicationContext) }
    // Relu à chaque retour sur l'écran : le choix a pu changer dans les réglages d'Android.
    var refresh by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    // La relecture peut remplacer l'interrupteur par un bouton : la sélection doit alors rester dans le panneau.
    var keepFocus by remember { mutableStateOf(false) }
    val controls = remember { FocusRequester() }
    LifecycleResumeEffect(role) {
        keepFocus = focused
        refresh++
        onPauseOrDispose { }
    }
    val offered = remember(refresh) { role.offered }
    val current = remember(refresh) { role.current }
    val others = remember(refresh) { role.others() }
    val imposed = imposedHome(others)
    // Homing passe devant l'accueil imposé, par le service qui écoute la touche Accueil.
    val replacing = imposed != null && settings.homeOverride
    val allowed = remember(refresh) { RemoteKeysService.connected }
    // Nommé seulement quand il n'y a pas de doute sur l'écran d'accueil utilisé.
    val next = imposed ?: others.singleOrNull()
    var message by remember { mutableStateOf<String?>(null) }
    // Le panneau entier reste visible : l'explication d'un refus s'affiche sous l'interrupteur.
    val whole = remember { BringIntoViewRequester() }
    LaunchedEffect(focused, refresh) {
        withFrameNanos { }
        if (keepFocus && !focused) runCatching { controls.requestFocus() }
        keepFocus = false
        if (!focused) return@LaunchedEffect
        whole.bringIntoView()
    }
    // Réglages rouverts après le passage en app seule : on revient sur l'interrupteur qu'on vient de changer.
    LaunchedEffect(Unit) {
        if (!app.showHomeRole) return@LaunchedEffect
        app.showHomeRole = false
        // Après l'enveloppe, qui place d'abord la sélection en haut de l'écran.
        repeat(5) { withFrameNanos { } }
        runCatching { controls.requestFocus() }
    }
    Box(Modifier.bringIntoViewRequester(whole).onFocusChanged { focused = it.hasFocus }) {
        Panel(
            "Écran d'accueil",
            when {
                current -> "Homing est l'écran d'accueil de ta télé."
                replacing && allowed -> "Homing est l'écran d'accueil de ta télé, à la place de ${imposed?.label}."
                replacing -> "Il reste une étape : active « Homing : touches de la télécommande » dans les réglages d'Android, rubrique Accessibilité."
                !offered || imposed != null -> next?.let { "L'écran d'accueil de ta télé est ${it.label}. Homing s'ouvre comme une app." } ?: "Homing s'ouvre comme une app."
                else -> "Un autre écran d'accueil est utilisé. Choisis Homing pour le remplacer."
            },
            message,
        ) {
            Column(Modifier.focusRequester(controls).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (imposed != null) {
                    // Un seul bouton, dont le texte change : la sélection y reste.
                    PillButton(if (replacing) "Revenir à ${imposed.label}" else "Remplacer ${imposed.label} par Homing", {
                        if (!replacing) role.offer()
                        scope.launch {
                            app.settings.update { it.copy(homeOverride = !replacing) }
                            refresh++
                        }
                    })
                    if (replacing && !allowed) {
                        PillButton("Ouvrir les réglages d'Android", {
                            if (!role.openAccessibility()) message = "Ouvre les réglages d'Android depuis l'accueil de l'appareil."
                        })
                    }
                } else {
                    SettingToggle("Utiliser Homing comme écran d'accueil", offered, {
                        message = when {
                            !offered -> { role.offer(); null }
                            role.withdrawFrom(activity) -> null
                            else -> "Impossible pour l'instant : ta télé n'a pas d'autre écran d'accueil. Réactive d'abord celui d'origine."
                        }
                        refresh++
                    })
                }
                if (imposed == null && offered && !current) {
                    PillButton("Choisir l'écran d'accueil", {
                        if (!role.openChooser()) message = "Appuie sur la touche Accueil de la télécommande, puis choisis Homing si la télé te le demande."
                    })
                }
            }
        }
    }
}

/** Homing en écran d'accueil ou en app, puis la ville de la météo. Le choix s'applique en continuant. */
@Composable
internal fun HomeStep(settings: AppSettings, onNext: () -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val role = remember { HomeRole(context.applicationContext) }
    // Relu à chaque retour sur l'écran : l'autorisation a pu être donnée dans les réglages d'Android.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(role) {
        refresh++
        onPauseOrDispose { }
    }
    val others = remember(refresh) { role.others() }
    val imposed = imposedHome(others)
    val current = remember(refresh) { role.current }
    val allowed = remember(refresh) { RemoteKeysService.connected }
    var asHome by rememberSaveable { mutableStateOf(if (imposed != null) settings.homeOverride else role.offered) }
    var message by remember { mutableStateOf<String?>(null) }
    var editCity by remember { mutableStateOf(false) }
    val focus = rememberFirstFocus()
    // La ville est seule au bout de sa ligne : sans ces chemins, Haut et Bas sauteraient la ville ou le bouton d'Android.
    val city = remember { FocusRequester() }
    val android = remember { FocusRequester() }
    val androidButton = Modifier.focusRequester(android).focusProperties { down = city }
    val needsAccess = asHome && imposed != null && !allowed
    val needsChoice = others.isNotEmpty() && asHome && imposed == null && !current

    fun apply() {
        scope.launch {
            if (asHome) role.offer()
            if (imposed != null) app.settings.update { it.copy(homeOverride = asHome) }
            else if (!asHome && role.offered) {
                // Ouvert par le launcher, Homing doit se rouvrir dans une tâche neuve : il y reprend au récapitulatif.
                val reopens = activity?.isTaskRoot == false
                if (reopens) app.settings.update { it.copy(setupStep = SetupStep.SUMMARY) }
                if (role.withdrawFrom(activity) && reopens) return@launch
            }
            onNext()
        }
    }

    if (editCity) CityDialog(settings.weatherCity) { editCity = false }
    StepFrame(SetupStep.HOME, actions = {
        PillButton("Retour", onBack, Modifier.focusProperties { up = city })
        NextButton("Continuer", { apply() }, Modifier.focusRequester(focus).focusProperties { up = city })
    }) {
        // Sans autre écran d'accueil sur l'appareil, il n'y a pas de choix à faire.
        if (others.isEmpty()) StepTitle("Ton écran d'accueil")
        else {
            StepTitle("Veux-tu faire de Homing ton écran d'accueil ?")
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                HomeCard("Oui", "La touche Accueil de la télécommande ouvre Homing.", asHome, Modifier.weight(1f)) {
                    asHome = true
                    role.offer()
                    refresh++
                }
                HomeCard("Non", "Homing reste une app, à ouvrir comme les autres.", !asHome, Modifier.weight(1f)) { asHome = false }
            }
            if (needsAccess) {
                Note("Il reste une étape : active « Homing : touches de la télécommande » dans les réglages d'Android, rubrique Accessibilité.")
                PillButton("Ouvrir les réglages d'Android", {
                    if (!role.openAccessibility()) message = "Ouvre les réglages d'Android depuis l'accueil de l'appareil."
                }, androidButton)
            } else if (needsChoice) {
                PillButton("Choisir l'écran d'accueil", {
                    if (!role.openChooser()) message = "Appuie sur la touche Accueil de la télécommande, puis choisis Homing si la télé te le demande."
                }, androidButton)
            }
            message?.let { Note(it) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ville de la météo", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            PillButton(settings.weatherCity.ifBlank { "Choisir une ville" }, { editCity = true }, Modifier.focusRequester(city).focusProperties {
                down = focus
                if (needsAccess || needsChoice) up = android
            })
        }
    }
}

/** Ce que fait vraiment la touche Accueil, et non ce qui a été demandé : une étape peut rester à faire dans Android. */
@Composable
internal fun homeSummary(settings: AppSettings): Pair<Boolean, String> {
    val context = LocalContext.current
    val role = remember { HomeRole(context.applicationContext) }
    val imposed = remember { imposedHome(role.others()) }
    return when {
        role.current || (imposed != null && settings.homeOverride && RemoteKeysService.connected) -> true to "La touche Accueil ouvre Homing"
        imposed != null && settings.homeOverride -> false to "Active « Homing : touches de la télécommande » dans Accessibilité"
        imposed != null || !role.offered -> true to "Homing s'ouvre comme une app"
        else -> false to "Pas encore réglé : utilise « Choisir l'écran d'accueil » dans les Réglages"
    }
}
