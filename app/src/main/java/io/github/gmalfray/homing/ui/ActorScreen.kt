package io.github.gmalfray.homing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.isoDate
import io.github.gmalfray.homing.longDate
import java.time.LocalDate
import java.time.Period

/**
 * Naissance et, s'il y a lieu, décès, à partir des dates TMDb (yyyy-MM-dd). L'âge suit la dernière des deux dates :
 * âge actuel d'une personne vivante, âge au décès sinon. Null sans date de naissance lisible.
 */
internal fun lifeLines(birthday: String?, deathday: String?, today: LocalDate = LocalDate.now()): String? {
    val birth = isoDate(birthday) ?: return null
    val death = isoDate(deathday)
    val age = Period.between(birth, death ?: today).years.takeIf { it > 0 }?.let { " ($it\u00A0ans)" }.orEmpty()
    val born = "Naissance : ${longDate(birth)}"
    return if (death == null) born + age else "$born\nDécès : ${longDate(death)}$age"
}

/**
 * Page d'un acteur façon Plex : photo, repères biographiques et filmographie. Chaque titre ouvre la
 * fiche TMDb correspondante, qui gère ensuite la bibliothèque et le repli sur l'indexeur.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ActorScreen(
    settings: AppSettings,
    name: String,
    onOpenTitle: (MediaKind, Int) -> Unit,
) {
    val app = LocalApp.current
    val followed = rememberFollowed()
    val model: ActorViewModel = viewModel(key = "actor:$name") { ActorViewModel(app, name) }
    val credits = model.state.credits
    val inLibrary = model.state.inLibrary.orEmpty()
    LaunchedEffect(name, settings.tmdbReady) { model.load(settings) }

    val isPhone = LocalIsPhone.current
    // Sur téléphone, l'écran n'a pas de barre d'app : on ajoute l'inset de la barre d'état pour que le
    // portrait et le nom ne passent pas sous l'horloge (edge-to-edge forcé en targetSdk 36).
    val topInset = if (isPhone) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
    val topPadding = (if (isPhone) 16.dp else 40.dp) + topInset
    val p = model.state.person
    if (p == null) {
        val error = model.state.error
        if (error == null) ActorSkeleton(isPhone, name, topPadding) else FailureMessage(error) { model.load(settings) }
        return
    }

    val role = if (p.department == "Directing") "Réalisation" else "Acteur"
    val birthLine = lifeLines(p.birthday, p.deathday)
    // Le contenu prend le focus a l'ouverture, sinon la fleche de retour en surimpression le capte (TV). Au
    // retour d'une fiche, il revient sur le titre d'ou l'on vient.
    val contentFocus = remember { FocusRequester() }
    val returnFocus = rememberReturnFocus()
    LaunchedEffect(name) { if (!returnFocus.awaitRestored()) contentFocus.requestWhenReady() }
    // Le focus de depart tombe sur la filmographie, en bas : la page ne defile qu'au premier appui sur la
    // telecommande, pour que le portrait et le nom restent entiers a l'ouverture.
    val userMoved = remember { mutableStateOf(false) }
    val defaultSpec = LocalBringIntoViewSpec.current
    val scrollSpec = remember(defaultSpec) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (userMoved.value) defaultSpec.calculateScrollDistance(offset, size, containerSize) else 0f
        }
    }
    // La fleche de retour (en surimpression) renvoie ici sur Bas/Droite, pour ne pas y rester coince.
    val detailTarget = LocalDetailFocusTarget.current
    DisposableEffect(contentFocus) {
        detailTarget?.value = contentFocus
        onDispose { if (detailTarget?.value == contentFocus) detailTarget.value = null }
    }
    val listState = rememberLazyListState()
    HideClockWhen { listState.canScrollBackward }
    // Rien n'est focalisable au-dessus de la filmographie : Haut mène à la flèche de retour, hors de la page.
    // La page remonte alors avec elle, sinon le portrait et le nom resteraient hors de l'écran.
    val arrow = LocalBackArrowLink.current
    LaunchedEffect(arrow?.focused) {
        if (!isPhone && arrow?.focused == true) listState.animateScrollToItem(0)
    }
    CompositionLocalProvider(LocalReturnFocus provides returnFocus, LocalBringIntoViewSpec provides scrollSpec) {
    LazyColumn(state = listState, modifier = Modifier.onPreviewKeyEvent { userMoved.value = true; false }.focusRequester(contentFocus).focusGroup(), contentPadding = PaddingValues(top = topPadding, bottom = 40.dp)) {
        item("head") {
            val pad = LocalScreenPadding.current
            if (isPhone) {
                // Téléphone : le titre prend toute la largeur (plus de « Sofia Bou… » tronqué) et la bio se
                // déroule sous le portrait, comme le synopsis des fiches de média.
                Column(Modifier.padding(horizontal = pad)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        AsyncImage(
                            model = TmdbClient.poster(p.profilePath, "w342"),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(140.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(Palette.Raised),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.headlineMedium, color = Palette.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(role, style = MaterialTheme.typography.titleMedium, color = Palette.Beacon, modifier = Modifier.padding(top = 6.dp))
                            birthLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(top = 12.dp)) }
                            p.placeOfBirth?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                    if (!p.biography.isNullOrBlank()) {
                        ExpandableText(p.name, p.biography, maxLines = 8, modifier = Modifier.padding(top = 18.dp), color = Palette.Muted)
                    }
                }
            } else {
                // Le portrait laisse sa place à la flèche de retour, posée par-dessus la page.
                Row(Modifier.padding(start = pad + BACK_ARROW_GUTTER, end = pad), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    AsyncImage(
                        model = TmdbClient.poster(p.profilePath, "w342"),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(200.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(Palette.Raised),
                    )
                    Column(Modifier.fillMaxWidth(0.8f)) {
                        Text(p.name, style = MaterialTheme.typography.displaySmall, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(role, style = MaterialTheme.typography.titleMedium, color = Palette.Beacon, modifier = Modifier.padding(top = 6.dp))
                        birthLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(top = 12.dp)) }
                        p.placeOfBirth?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(top = 2.dp))
                        }
                        if (!p.biography.isNullOrBlank()) {
                            ExpandableText(p.name, p.biography, maxLines = 6, modifier = Modifier.padding(top = 16.dp), color = Palette.Muted)
                        }
                    }
                }
            }
        }
        if (credits.isNotEmpty()) {
            item("filmo") {
                Box(Modifier.padding(top = 24.dp)) {
                    TmdbRow(
                        "Filmographie",
                        credits,
                        badgeOf = { unverifiedBadge(it.id in inLibrary, settings.indexerReady, followed(it.kind, it.id)) },
                    ) { onOpenTitle(it.kind, it.id) }
                }
            }
        } else {
            item("empty") {
                Text("Pas de filmographie trouvée.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.padding(start = LocalScreenPadding.current, top = 24.dp))
            }
        }
    }
    }
}
