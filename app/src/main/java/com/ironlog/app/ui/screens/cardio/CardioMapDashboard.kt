package com.ironlog.app.ui.screens.cardio

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.draw.drawBehind

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import com.ironlog.app.navigation.LiquidGlassBackground
import com.ironlog.app.ui.theme.LocalLiquidGlassEnabled
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text

private val LocalCardioGlass = staticCompositionLocalOf<HazeState?> { null }

/**
 * Floating map material. Pills and circles reuse the protected navigation renderer (capsule only);
 * larger rounded cards use a plain backdrop blur so the capsule lens is never stretched over a card.
 */
@Composable
internal fun CardioMapGlass(modifier: Modifier = Modifier, shape: Shape = CircleShape,
    content: @Composable BoxScope.() -> Unit) {
    val c = useTheme()
    val haze = LocalCardioGlass.current
    val capsule = shape == CircleShape
    Box(modifier) {
        if (haze != null && LocalLiquidGlassEnabled.current) {
            if (capsule) LiquidGlassBackground(haze, c, position = 0f, target = 0, tabCount = 1, press = 0f)
            else Box(Modifier.matchParentSize().clip(shape).hazeEffect(haze, HazeStyle(
                backgroundColor = c.card, tint = HazeTint(c.card.copy(alpha = .78f)), blurRadius = 14.dp,
                noiseFactor = 0f, fallbackTint = HazeTint(c.card))))
        } else Box(Modifier.matchParentSize().background(c.card, if (capsule) RoundedCornerShape(999.dp) else shape))
        CompositionLocalProvider(LocalContentColor provides c.text) { content() }
    }
}

/**
 * ShiftCamp layout: back · headline pill · menu across the top; a compact credit box bottom-left;
 * an idle start control, or one floating summary card holding the live numbers and actions.
 * The map keeps one composition and camera while options and credits open above it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardioMapDashboard(
    title: String,
    distance: String,
    summary: String,
    status: String,
    onBack: () -> Unit,
    map: @Composable (PaddingValues, Int) -> Unit,
    actions: @Composable () -> Unit,
    options: @Composable ColumnScope.() -> Unit,
    onDetails: (() -> Unit)? = null,
    headlineLabel: String = title.uppercase(),
    idle: Boolean = false,
    headlineValue: String = distance,
    statLines: List<String> = emptyList(),
    safeDrawingInsets: WindowInsets = WindowInsets.safeDrawing,
    overview: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = useTheme()
    val density = LocalDensity.current
    var menu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    var detailsTab by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    var topHeight by remember { mutableIntStateOf(0) }
    val haze = remember { HazeState() }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var restoreFocus by remember { mutableStateOf(false) }
    val openDetails = { detailsTab = 0; if (onDetails != null) onDetails() else details = true }
    LaunchedEffect(restoreFocus, menu, details, credits) {
        if (restoreFocus && !menu && !details && !credits) { focus.requestFocus(); restoreFocus = false }
    }
    BackHandler(menu) { menu = false; restoreFocus = true }
    CompositionLocalProvider(LocalCardioGlass provides haze) {
    BoxWithConstraints(Modifier.fillMaxSize().testTag("cardio-dashboard")) {
        val short = maxHeight < 480.dp
        val compact = short && maxWidth < 400.dp
        val bottom = with(density) { bottomHeight.toDp() }
        val top = with(density) { topHeight.toDp() }
        val safe = safeDrawingInsets.asPaddingValues()
        val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
        map(PaddingValues(start = 20.dp + safe.calculateStartPadding(direction), top = top + 16.dp,
            end = 20.dp + safe.calculateEndPadding(direction), bottom = bottom + 16.dp), retry)
        }
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().testTag("dashboard-top-chrome")
            .onSizeChanged { topHeight = it.height }
            .windowInsetsPadding(safeDrawingInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            CardioMapGlass {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            }
            CardioMapGlass(Modifier.padding(horizontal = 8.dp).weight(1f, false).widthIn(min = 132.dp, max = 220.dp)
                .testTag("dashboard-headline").clickable(onClickLabel = "Open activity details") { openDetails() }) {
                Column(Modifier.align(Alignment.Center).padding(horizontal = 20.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(headlineLabel, style = MaterialTheme.typography.labelSmall, color = c.subtext,
                        letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(headlineValue, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = c.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box {
                CardioMapGlass {
                    IconButton(onClick = { menu = true }, modifier = Modifier
                        .then(Modifier.focusRequester(focus)).semantics { stateDescription = if(menu) "Expanded" else "Collapsed" }) {
                        Icon(Icons.Default.MoreVert, "Map options")
                    }
                }
                DropdownMenu(menu, onDismissRequest = { menu = false; restoreFocus = true }) {
                    DropdownMenuItem(text = { Text("Activity details & settings") }, onClick = { menu = false; openDetails() })
                    DropdownMenuItem(text = { Text("Map credits") }, onClick = { menu = false; credits = true })
                    DropdownMenuItem(text = { Text("Reload map") }, onClick = { retry++; menu = false; restoreFocus = true })
                }
            }
        }
        // Owner request: live stats float bottom-left as plain text, no panel. A soft shadow keeps them
        // legible over light and dark map tiles without adding a background shape.
        val darkMap = rememberCardioMapDark()
        CardioMapSystemBars(darkMap)
        val mapText = if (darkMap) Color.White else Color(0xFF15151A)
        val mapSubtext = mapText.copy(alpha = .78f)
        val halo = Shadow(if (darkMap) Color.Black.copy(alpha = .9f) else Color.White, Offset(0f, 1f), 8f)
        val statsText: @Composable () -> Unit = {
            // CLAUDE-PHONE-017: a soft, edge-less radial scrim anchored bottom-left lifts the plain text off busy
            // tiles (streets, satellite). No shape, no border, fades to fully transparent: still map-first.
            val scrim = if (darkMap) Color.Black.copy(alpha = CARDIO_STATS_SCRIM_ALPHA) else Color.White.copy(alpha = CARDIO_STATS_SCRIM_ALPHA)
            Column(Modifier.testTag("dashboard-summary")
                .drawBehind {
                    // Draw the whole quarter-circle (beyond the column's own box) so the gradient always reaches
                    // transparent: no visible top/right edge that would read as a panel (phone pass finding).
                    val radius = maxOf(size.width, size.height) * 1.15f
                    val center = Offset(0f, size.height * 0.6f)
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            colors = listOf(scrim, scrim.copy(alpha = scrim.alpha * 0.55f), Color.Transparent),
                            center = center,
                            radius = radius,
                        ),
                        topLeft = Offset(0f, center.y - radius),
                        size = androidx.compose.ui.geometry.Size(radius, radius * 2f),
                    )
                }
                .padding(start = 20.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(distance, color = mapText, fontSize = if (short) 26.sp else 34.sp, fontWeight = FontWeight.Bold,
                    style = TextStyle(shadow = halo), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(summary, color = mapText, style = MaterialTheme.typography.titleSmall.copy(shadow = halo),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                statLines.forEach { line ->
                    Text(line, color = mapText, style = MaterialTheme.typography.bodyMedium.copy(shadow = halo),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(status, color = mapSubtext, style = MaterialTheme.typography.labelMedium.copy(shadow = halo),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text("Details", color = mapText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge.copy(shadow = halo, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                    modifier = Modifier.heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) { openDetails() }
                        .wrapContentHeight(Alignment.CenterVertically))
            }
        }
        val availableBottom = (maxHeight - top - 8.dp).coerceAtLeast(0.dp)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().testTag("dashboard-bottom-chrome")
            .then(if (short) Modifier.heightIn(max = availableBottom) else Modifier)
            .onSizeChanged { bottomHeight = it.height }
            .windowInsetsPadding(safeDrawingInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (short) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { statsText() }
                Column(Modifier.weight(if (compact) 1.8f else 1f).padding(end = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) { actions() }
            } else {
                statsText()
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { actions() }
            }
        }
        // Owner choice: full map credits live under the menu (Map options → Map credits), not on the map.
    }
    }
    if (details || credits) ModalBottomSheet(onDismissRequest = { details = false; credits = false; restoreFocus = true },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card,
        modifier = Modifier.testTag("cardio-details-sheet")) {
        // Constrain the content, never the modal host: its anchors use the full window height.
        // A height-limited host shifts short sheets upward and can place Settings behind system bars.
        Column(Modifier.fillMaxWidth()
            .heightIn(max = (with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * .70f - 48.dp).coerceAtLeast(120.dp))
            .padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if(credits) "Map credits" else title, style = MaterialTheme.typography.titleLarge,
                    color = c.text, modifier = Modifier.weight(1f))
                TextButton(onClick = { details = false; credits = false; restoreFocus = true }) { Text("Close") }
            }
            if (!credits) TabRow(detailsTab, containerColor = Color.Transparent, contentColor = c.accent) {
                listOf("Overview", "Settings").forEachIndexed { index, label ->
                    Tab(detailsTab == index, { detailsTab = index }, selectedContentColor = c.accent,
                        unselectedContentColor = c.subtext, text = { Text(label, style = MaterialTheme.typography.labelLarge) })
                }
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (credits) CardioMapCredits()
                else if (detailsTab == 1) options()
                else {
                    if (overview != null) overview() else {
                        Text(distance, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                        Text(summary, style = MaterialTheme.typography.bodyLarge, color = c.text)
                        statLines.forEach { Text(it, color = c.subtext, style = MaterialTheme.typography.bodyMedium) }
                    }
                    Text(status, color = c.subtext, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun CardioMapCredits() {
    val uri = LocalUriHandler.current
    val c = useTheme()
    Text("Map rendering by MapLibre. Basemap provided by OpenFreeMap, with OpenMapTiles and © OpenStreetMap contributors. Map tiles require a network connection; recording stays on your device.", color = c.subtext)
    listOf("OpenFreeMap" to "https://openfreemap.org/", "OpenMapTiles" to "https://openmaptiles.org/", "OpenStreetMap contributors & license" to "https://www.openstreetmap.org/copyright", "MapLibre" to "https://maplibre.org/").forEach { (name, link) ->
        TextButton(onClick = { uri.openUri(link) }) { Text(name) }
    }
}

/** Peak opacity of the floating-stats scrim at the bottom-left corner; fades to 0. */
internal const val CARDIO_STATS_SCRIM_ALPHA = 0.55f
