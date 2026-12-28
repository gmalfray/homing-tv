package io.github.gmalfray.homing.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.gmalfray.homing.iconOf
import io.github.gmalfray.homing.data.launcher.LaunchApp
import io.github.gmalfray.homing.data.media.NowPlayingInfo
import java.util.Locale

/** Convertit un Drawable (bannière ou icône d'app) en ImageBitmap pour l'afficher dans Compose. */
internal fun Drawable.toImageBitmap(maxW: Int = 320, maxH: Int = 320): ImageBitmap {
    (this as? BitmapDrawable)?.bitmap?.let { return it.asImageBitmap() }
    val w = intrinsicWidth.takeIf { it > 0 } ?: maxW
    val h = intrinsicHeight.takeIf { it > 0 } ?: maxH
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bmp.asImageBitmap()
}

/**
 * Couleur dominante d'une icône d'app : moyenne de ses pixels opaques (grille d'échantillons). Sert de **fond
 * plein** à une tuile 16:9 pour une app sans bannière TV (façon Google TV : tuile couleur de la marque + logo
 * entier centré). La tuile paraît pleine, le focus l'épouse, et le logo n'est jamais rogné. null si tout est
 * transparent.
 */
private fun Drawable.tileBackgroundColor(): Color? {
    val bmp = (this as? BitmapDrawable)?.bitmap ?: run {
        val w = intrinsicWidth.takeIf { it > 0 } ?: return null
        val h = intrinsicHeight.takeIf { it > 0 } ?: return null
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, w, h)
        draw(Canvas(b))
        b
    }
    val w = bmp.width
    val h = bmp.height
    if (w < 2 || h < 2) return null
    val stepX = (w / 16).coerceAtLeast(1)
    val stepY = (h / 16).coerceAtLeast(1)
    var r = 0L
    var g = 0L
    var b = 0L
    var n = 0L
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val p = bmp.getPixel(x, y)
            if (android.graphics.Color.alpha(p) > 180) {
                r += android.graphics.Color.red(p)
                g += android.graphics.Color.green(p)
                b += android.graphics.Color.blue(p)
                n++
            }
            x += stepX
        }
        y += stepY
    }
    return if (n == 0L) null else Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
}

// --- Barre d'actions système (recherche Google, paramètres, profil) ---

@Composable
fun SystemBar(
    onSearch: (() -> Unit)?,
    onSettings: (() -> Unit)?,
    onProfile: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onSearch != null) TvIconButton(Icons.Default.Search, "Rechercher", onSearch)
        if (onSettings != null) TvIconButton(Icons.Default.Settings, "Paramètres", onSettings)
        if (onProfile != null) TvIconButton(Icons.Default.PersonOutline, "Profil Google", onProfile)
    }
}

// --- Rangée « Applications » (épinglées) ---

private val APP_TILE_SHAPE = RoundedCornerShape(12.dp)

/**
 * Visuel d'une app, façon launcher Google/Free : tuile 16:9 **remplie bord à bord**. Bannière TV si l'app
 * en a une (cas le plus courant : Apple TV, Disney+, france.tv…), sinon l'icône posée au centre d'une tuile
 * pleine (pas de libellé). La tuile a toujours un fond visible, donc le cadre de focus épouse la tuile et
 * jamais un logo plus petit qu'elle.
 */
@Composable
private fun AppTileArt(app: LaunchApp, modifier: Modifier = Modifier) {
    val banner = app.banner
    val icon = app.icon
    // Bannière TV (cas courant) : c'est l'artwork 16:9 prévu pour ça (fond + logo), affiché sans rognage.
    // Sinon (rare) : l'icône entière centrée sur une tuile de la couleur dominante de l'icône, façon Google TV.
    val tileBg = remember(app.packageName) { if (banner != null) null else icon?.tileBackgroundColor() }
    Box(modifier.clip(APP_TILE_SHAPE).background(tileBg ?: Palette.Raised), contentAlignment = Alignment.Center) {
        when {
            banner != null ->
                Image(banner.toImageBitmap(), contentDescription = app.label, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            icon != null ->
                Image(icon.toImageBitmap(), contentDescription = app.label, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxHeight(0.62f).aspectRatio(1f))
            else ->
                Text(app.label, style = MaterialTheme.typography.labelMedium, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
        }
    }
}

// --- Applications favorites compactes, dans la barre du haut ---

private val TOP_APP_SHAPE = RoundedCornerShape(10.dp)
private val TOP_APP_SIZE = 44.dp

/** Bande compacte d'applis favorites posée dans la barre du haut, près des onglets. */
@Composable
fun TopBarApps(
    apps: List<LaunchApp>,
    movingPkg: String?,
    firstFocus: FocusRequester,
    onLaunch: (LaunchApp) -> Unit,
    onStartMove: (LaunchApp) -> Unit,
    onMoveLeft: (LaunchApp) -> Unit,
    onMoveRight: (LaunchApp) -> Unit,
    onEndMove: () -> Unit,
    onAdd: () -> Unit,
    onOpenHoming: () -> Unit,
) {
    val moveFocus = remember { FocusRequester() }
    val movingIndex = apps.indexOfFirst { it.packageName == movingPkg }
    LaunchedEffect(movingPkg, movingIndex) {
        if (movingPkg != null && movingIndex >= 0) runCatching { moveFocus.requestFocus() }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.focusGroup(),
    ) {
        TopHomingIcon(onOpenHoming, firstFocus)
        apps.forEach { app ->
            TopAppIcon(
                app = app,
                moving = app.packageName == movingPkg,
                focusRequester = if (app.packageName == movingPkg) moveFocus else null,
                onLaunch = { onLaunch(app) },
                onStartMove = { onStartMove(app) },
                onMoveLeft = { onMoveLeft(app) },
                onMoveRight = { onMoveRight(app) },
                onEndMove = onEndMove,
            )
        }
        TopAddIcon(onAdd)
    }
}

@Composable
private fun TopAppArt(app: LaunchApp) {
    Box(Modifier.fillMaxSize().clip(TOP_APP_SHAPE).background(Palette.Raised), contentAlignment = Alignment.Center) {
        val icon = app.icon
        val banner = app.banner
        when {
            icon != null -> Image(icon.toImageBitmap(), contentDescription = app.label, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.dp))
            banner != null -> Image(banner.toImageBitmap(), contentDescription = app.label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> Text(app.label.take(1).uppercase(Locale.FRENCH), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
        }
    }
}

@Composable
private fun TopAppIcon(
    app: LaunchApp,
    moving: Boolean,
    focusRequester: FocusRequester?,
    onLaunch: () -> Unit,
    onStartMove: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onEndMove: () -> Unit,
) {
    val keyMod = if (moving) {
        Modifier.onPreviewKeyEvent { e ->
            val center = e.key == Key.DirectionCenter || e.key == Key.Enter
            when {
                center && e.type == KeyEventType.KeyUp -> true
                center && e.type == KeyEventType.KeyDown -> { if (e.nativeKeyEvent.repeatCount == 0) onEndMove(); true }
                e.type != KeyEventType.KeyDown -> false
                e.key == Key.DirectionLeft -> { onMoveLeft(); true }
                e.key == Key.DirectionRight -> { onMoveRight(); true }
                e.key == Key.Back -> { onEndMove(); true }
                e.key == Key.DirectionUp || e.key == Key.DirectionDown -> { onEndMove(); false }
                else -> false
            }
        }
    } else {
        Modifier
    }
    FocusBox(
        onClick = onLaunch,
        onLongClick = onStartMove,
        shape = TOP_APP_SHAPE,
        focusBorderColor = if (moving) Palette.Beacon else TvPalette.Focus,
        modifier = (if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .size(TOP_APP_SIZE).then(keyMod),
    ) { _ ->
        TopAppArt(app)
    }
}

@Composable
private fun TopHomingIcon(onClick: () -> Unit, focusRequester: FocusRequester) {
    val context = LocalContext.current
    val festivity = LocalFestiveDay.current?.festivity
    val homing = remember(festivity) {
        val pm = context.packageManager
        val self = context.packageName
        LaunchApp(
            packageName = self,
            label = "Homing",
            banner = runCatching { pm.getApplicationBanner(self) }.getOrNull(),
            icon = runCatching { context.getDrawable(iconOf(festivity)) }.getOrNull(),
        )
    }
    FocusBox(
        onClick = onClick,
        shape = TOP_APP_SHAPE,
        focusBorderColor = TvPalette.Focus,
        modifier = Modifier.focusRequester(focusRequester).size(TOP_APP_SIZE),
    ) { _ ->
        TopAppArt(homing)
    }
}

@Composable
private fun TopAddIcon(onClick: () -> Unit) {
    FocusBox(onClick = onClick, shape = TOP_APP_SHAPE, focusBorderColor = TvPalette.Focus) { focused ->
        Box(
            Modifier.size(TOP_APP_SIZE).clip(TOP_APP_SHAPE).background(if (focused) TvPalette.VeilFocused else TvPalette.VeilFaint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Add, contentDescription = "Ajouter une application", tint = if (focused) TvPalette.Focus else Palette.Muted, modifier = Modifier.size(22.dp))
        }
    }
}

// --- Lecteur « en cours de lecture » (Spotify, YouTube Music…) ---

/** Petit équaliseur animé : montre que la lecture est en cours. */
@Composable
private fun EqualizerBars(color: Color, modifier: Modifier = Modifier, height: Dp = 16.dp) {
    val transition = rememberInfiniteTransition(label = "eq")
    val durations = listOf(420, 680, 520, 600)
    Row(modifier.height(height), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        durations.forEach { d ->
            val h = transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(d), RepeatMode.Reverse),
                label = "bar",
            )
            Box(Modifier.width(3.dp).fillMaxHeight(h.value).clip(RoundedCornerShape(1.dp)).background(color))
        }
    }
}

/** Lecteur média compact, posé en haut à droite (sous l'horloge) plutôt qu'en pleine rangée. */
@Composable
fun MiniPlayer(
    info: NowPlayingInfo,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Raised.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Night), contentAlignment = Alignment.Center) {
            val art = info.art
            if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Default.MusicNote, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(20.dp))
            // L'equaliseur anime la pochette tant que ca joue ; en pause il quitte la composition,
            // ce qui coupe l'animation d'elle-meme.
            if (info.isPlaying) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                ) { EqualizerBars(Color.White, height = 11.dp) }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(max = 150.dp)) {
            Text(info.title, style = MaterialTheme.typography.titleSmall, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            info.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (info.hasPrev) TvIconButton(Icons.Default.SkipPrevious, "Précédent", onPrev, size = 36.dp, iconSize = 20.dp, onFocus = onFocus)
            TvIconButton(if (info.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (info.isPlaying) "Pause" else "Lecture", onPlayPause, size = 36.dp, iconSize = 20.dp, onFocus = onFocus)
            if (info.hasNext) TvIconButton(Icons.Default.SkipNext, "Suivant", onNext, size = 36.dp, iconSize = 20.dp, onFocus = onFocus)
        }
    }
}

/** Place occupée par [EnablePlayerCard], marges comprises. */
internal val ENABLE_CARD_HEIGHT = 60.dp

/** Carton d'une ligne sous les applis favorites, tant que l'accès au lecteur n'est pas donné. */
@Composable
fun EnablePlayerCard(onEnable: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = LocalScreenPadding.current)
            .fillMaxWidth()
            .height(ENABLE_CARD_HEIGHT)
            .padding(vertical = 4.dp)
            .background(Palette.Raised.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.MusicNote, contentDescription = null, tint = Palette.Beacon, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            "Contrôler la musique (Spotify…) depuis l'accueil",
            style = MaterialTheme.typography.titleSmall,
            color = Palette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        PillButton("Activer", onEnable)
    }
}

// --- Sélecteur d'applications à épingler ---

@Composable
fun AppPickerDialog(
    all: List<LaunchApp>,
    pinned: Set<String>,
    onToggle: (String) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Palette.Night.copy(alpha = 0.97f)).padding(40.dp)) {
            Column(Modifier.fillMaxSize()) {
                Text("Épingler des applications", style = MaterialTheme.typography.headlineSmall, color = Palette.Text, modifier = Modifier.padding(bottom = 4.dp))
                Text("Choisis les applications affichées sur l'accueil (OK pour épingler/retirer).", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(bottom = 18.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(168.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    gridItems(all, key = { it.packageName }) { app ->
                        PickerAppCard(app, selected = app.packageName in pinned, onClick = { onToggle(app.packageName) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerAppCard(app: LaunchApp, selected: Boolean, onClick: () -> Unit) {
    FocusBox(onClick = onClick, shape = APP_TILE_SHAPE, modifier = Modifier.fillMaxWidth()) { _ ->
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AppTileArt(app, Modifier.fillMaxSize())
            if (selected) {
                Box(Modifier.fillMaxSize().clip(APP_TILE_SHAPE).background(Palette.Night.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Palette.Beacon), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Check, contentDescription = "Épinglée", tint = Palette.OnBeacon, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

// --- Tiroir « Applications » : toutes les apps installées, OK pour lancer, appui long pour le menu ---

/**
 * Les apps de [hidden] sont rangées derrière une case « Masquées », en fin de grille, absente s'il
 * n'y en a aucune.
 */
@Composable
fun AppDrawerDialog(
    all: List<LaunchApp>,
    pinned: Set<String>,
    hidden: Set<String>,
    onLaunch: (String) -> Unit,
    onMenu: (LaunchApp) -> Unit,
    onClose: () -> Unit,
) {
    var showHidden by remember { mutableStateOf(false) }
    val (hiddenApps, visibleApps) = remember(all, hidden) { all.partition { it.packageName in hidden } }
    // Une case par app, et null pour la case « Masquées ».
    val cells: List<LaunchApp?> = remember(visibleApps, hiddenApps, showHidden) {
        visibleApps + (if (hiddenApps.isEmpty()) emptyList() else listOf(null)) + (if (showHidden) hiddenApps else emptyList())
    }
    // Case dont le menu a été ouvert : si l'app la quitte (masquée, désinstallée), le focus va à celle qui prend sa place.
    var menuIndex by remember { mutableIntStateOf(-1) }
    var menuPkg by remember { mutableStateOf<String?>(null) }
    val menuFocus = remember { FocusRequester() }
    // Le nom est sous la tuile, hors du focus : la grille défile assez pour le montrer aussi.
    val scrollSpec = LocalBringIntoViewSpec.current
    val labelHeight = with(LocalDensity.current) { 36.dp.toPx() }
    val withLabel = remember(scrollSpec, labelHeight) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                scrollSpec.calculateScrollDistance(offset, size + labelHeight, containerSize)
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Palette.Night.copy(alpha = 0.97f)).padding(40.dp)) {
            Column(Modifier.fillMaxSize()) {
                Text("Applications", style = MaterialTheme.typography.headlineSmall, color = Palette.Text, modifier = Modifier.padding(bottom = 4.dp))
                Text("OK pour lancer, appui long pour les favoris, masquer, arrêter ou désinstaller.", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(bottom = 18.dp))
                CompositionLocalProvider(LocalBringIntoViewSpec provides withLabel) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(150.dp),
                        // Place pour le cadre de la tuile sélectionnée, sinon rogné sur les bords.
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        gridItemsIndexed(cells, key = { _, it -> it?.packageName ?: HIDDEN_APPS_KEY }) { index, app ->
                            val focus = if (index == menuIndex.coerceAtMost(cells.lastIndex)) Modifier.focusRequester(menuFocus) else Modifier
                            if (app == null) {
                                HiddenAppsCard(hiddenApps.size, open = showHidden, onClick = { showHidden = !showHidden }, modifier = focus)
                            } else {
                                DrawerAppCard(
                                    app,
                                    pinned = app.packageName in pinned,
                                    onClick = { onLaunch(app.packageName) },
                                    onMenu = { menuIndex = index; menuPkg = app.packageName; onMenu(app) },
                                    modifier = focus,
                                    dimmed = app.packageName in hidden,
                                )
                            }
                        }
                    }
                }
            }
        }
        LaunchedEffect(cells) {
            if (hiddenApps.isEmpty()) showHidden = false
            if (menuPkg != null && cells.getOrNull(menuIndex)?.packageName != menuPkg) {
                menuPkg = null
                menuFocus.requestWhenReady()
            }
        }
    }
}

private const val HIDDEN_APPS_KEY = "hidden-apps"

/** Case de fin de grille : montre ou range les applications masquées. */
@Composable
private fun HiddenAppsCard(count: Int, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(Modifier.fillMaxWidth()) {
        FocusBox(onClick = onClick, shape = APP_TILE_SHAPE, modifier = modifier.fillMaxWidth()) { _ ->
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Palette.Raised), contentAlignment = Alignment.Center) {
                Icon(
                    if (open) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = if (open) "Ranger les applications masquées" else "Voir les applications masquées",
                    tint = Palette.Muted,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Text("Masquées ($count)", style = MaterialTheme.typography.labelMedium, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun DrawerAppCard(app: LaunchApp, pinned: Boolean, onClick: () -> Unit, onMenu: () -> Unit, modifier: Modifier = Modifier, dimmed: Boolean = false) {
    // Grisé posé sur le contenu, pas sur la case : il rognerait le cadre de sélection, qui déborde.
    val fade = Modifier.alpha(if (dimmed) 0.55f else 1f)
    Column(Modifier.fillMaxWidth()) {
        FocusBox(onClick = onClick, onLongClick = onMenu, shape = APP_TILE_SHAPE, modifier = modifier.fillMaxWidth()) { _ ->
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(fade)) {
                AppTileArt(app, Modifier.fillMaxSize())
                if (pinned) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape).background(Palette.Beacon),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Épinglée aux favoris", tint = Palette.OnBeacon, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Text(app.label, style = MaterialTheme.typography.labelMedium, color = if (pinned) Palette.Beacon else Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = fade.padding(top = 6.dp))
    }
}
