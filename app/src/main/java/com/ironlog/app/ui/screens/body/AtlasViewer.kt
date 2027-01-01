package com.ironlog.app.ui.screens.body

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keep GPU resources in the viewer. Recovery can reuse the decoded mesh until the user leaves. */
@Composable
internal fun AtlasViewer(
    dataset: BodyMapDataset, readiness: Map<String, Double>, painFlags: Set<String>,
    initialBack: Boolean, initialId: String?, heat: Boolean = false, onDetails: (AtlasMuscle) -> Unit, onDismiss: () -> Unit,
    decodedMesh: MutableState<AtlasGlMesh?> = remember { mutableStateOf(null) },
) {
    val c = useTheme()
    val context = LocalContext.current.applicationContext
    val flagged = remember(painFlags) { bodyPainRegions(painFlags) }
    var selectedId by rememberSaveable { mutableStateOf(initialId) }
    val selected = dataset.muscles[selectedId]
    var mode by rememberSaveable { mutableStateOf("3D") }
    val orbit = mode == "3D"
    val camera = rememberSaveable(stateSaver = AtlasCamera.Saver) {
        mutableStateOf(AtlasCamera(selected?.yaw?.toFloat() ?: if (initialBack) 180f else 0f))
    }
    var failed by remember { mutableStateOf(false) }
    fun fallback() {
        failed = true
        mode = if (initialBack) "Back" else "Front"
        camera.value = AtlasCamera()
    }
    LaunchedEffect(context, decodedMesh) {
        if (decodedMesh.value != null) return@LaunchedEffect
        try {
            decodedMesh.value = withContext(Dispatchers.IO) {
                context.assets.open("ironlog/atlas/figure.bin").use { AtlasGlMesh.load(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            timber.log.Timber.e(e, "Could not load 3D surfaces")
            fallback()
        }
    }
    val side = if (mode == "Back") dataset.back else dataset.front
    fun choose(m: AtlasMuscle) {
        selectedId = m.id
        if (!orbit && side.pieces.none { it.muscle?.id == m.id }) {
            mode = if (mode == "Front") "Back" else "Front"
        }
        camera.value = AtlasCamera(if (orbit) m.yaw.toFloat() else 0f)
    }
    // Reuse the activity window. Creating a second window here stalls the first GL frame.
    BackHandler(onBack = onDismiss)
    val focus = LocalFocusManager.current
    LaunchedEffect(focus) { focus.clearFocus() }
    Box(Modifier.fillMaxSize().semantics { paneTitle = "Muscle map" }) {
        Column(Modifier.fillMaxSize().background(c.card).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).selectableGroup(), horizontalArrangement = Arrangement.Center) {
                    for (tab in if (failed) listOf("Front", "Back") else listOf("Front", "Back", "3D")) {
                        val active = tab == mode
                        Box(
                            Modifier.weight(1f, fill = false).heightIn(min = 48.dp).clip(CircleShape)
                                .background(if (active) c.accentSoft else c.card)
                                .selectable(active, role = Role.Tab) {
                                    val yaw = when {
                                        tab != "3D" -> 0f
                                        selected != null -> selected.yaw.toFloat()
                                        mode == "Back" -> 180f
                                        else -> 0f
                                    }
                                    camera.value = AtlasCamera(yaw)
                                    mode = tab
                                    val pieces = if (tab == "Back") dataset.back.pieces else dataset.front.pieces
                                    if (tab != "3D" && pieces.none { it.muscle?.id == selectedId }) selectedId = null
                                }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center,
                        ) {
                            Text(tab, color = if (active) c.accent else c.subtext, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close muscle map", tint = c.text) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val landscape = maxWidth > maxHeight && maxWidth >= 500.dp
                val figure: @Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier.clipToBounds().atlasGestures(orbit, camera),
                        contentAlignment = Alignment.Center) {
                        val loaded = decodedMesh.value
                        // Retain one on-demand GL surface for this viewer. A tab change no
                        // longer blocks on joining the GL thread and rebuilding its buffers.
                        if (loaded != null && !failed) {
                            AtlasOrbit(dataset, loaded, readiness, flagged, camera, selectedId, heat, orbit, ::fallback) {
                                if (mode == "3D") selectedId = it
                            }
                        }
                        if (!orbit) {
                            AtlasPlate(side, readiness, painFlags, Modifier.fillMaxSize().background(c.card),
                                camera, selectedId, heat) { selectedId = it?.id }
                        } else if (loaded == null) {
                            CircularProgressIndicator(color = c.accent)
                        }
                    }
                }
                val controls: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (failed) Text("3D unavailable on this device. Both 2D views are available.", color = c.muted)
                        AtlasControls(orbit, camera)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) { MuscleSelector(dataset, selected, ::choose) }
                            if (selected?.key != null) {
                                IconButton(onClick = { onDetails(selected) }) {
                                    Icon(Icons.Outlined.Info, "Recovery details", tint = c.accent)
                                }
                            }
                        }
                        if (selected == null) {
                            Text(if (orbit) "Drag to rotate. Pinch to zoom. Tap a muscle for details."
                                else "Pinch to zoom. Tap a muscle for details.", color = c.subtext)
                        } else {
                            Text(selected.summary(readiness, flagged), color = if (selected.key in flagged) c.danger else c.text)
                            Text(selected.detail, color = c.subtext)
                        }
                    }
                }
                if (landscape) {
                    val controlsWidth = (maxWidth * .48f).coerceIn(264.dp, 360.dp)
                    Row(Modifier.fillMaxSize()) {
                        figure(Modifier.weight(1f).fillMaxHeight())
                        controls(Modifier.width(controlsWidth))
                    }
                } else {
                    // Keep the model still when the selected label and evidence change.
                    val textScale = LocalDensity.current.fontScale.coerceIn(1f, 1.65f)
                    val controlsHeight = minOf(maxHeight * .44f, 194.dp * textScale)
                    Column(Modifier.fillMaxSize()) {
                        figure(Modifier.fillMaxWidth().weight(1f))
                        controls(Modifier.fillMaxWidth().height(controlsHeight))
                    }
                }
            }
        }
    }
}

@Composable
private fun AtlasControls(orbit: Boolean, camera: MutableState<AtlasCamera>) {
    val c = useTheme()
    val canZoomOut by remember(camera) { derivedStateOf { camera.value.scale > 1f } }
    val canZoomIn by remember(camera) { derivedStateOf { camera.value.scale < 5f } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
        if (orbit) {
            IconButton(onClick = { camera.value = camera.value.turn(-45f) }) { Icon(Icons.AutoMirrored.Outlined.RotateLeft, "Rotate left", tint = c.text) }
            IconButton(onClick = { camera.value = camera.value.turn(45f) }) { Icon(Icons.AutoMirrored.Outlined.RotateRight, "Rotate right", tint = c.text) }
        }
        IconButton(onClick = { camera.value = camera.value.magnify(1 / 1.5f) }, enabled = canZoomOut) {
            Icon(Icons.Outlined.Remove, "Zoom out", tint = if (canZoomOut) c.text else c.faint)
        }
        IconButton(onClick = { camera.value = AtlasCamera(camera.value.yaw) }) {
            Icon(Icons.Outlined.FitScreen, "Fit whole body", tint = c.accent)
        }
        IconButton(onClick = { camera.value = camera.value.magnify(1.5f) }, enabled = canZoomIn) {
            Icon(Icons.Outlined.Add, "Zoom in", tint = if (canZoomIn) c.text else c.faint)
        }
    }
}

@Composable
private fun MuscleSelector(dataset: BodyMapDataset, selected: AtlasMuscle?, onSelect: (AtlasMuscle) -> Unit) {
    val c = useTheme()
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.large)
            .background(c.surface).clickable(role = Role.Button) { expanded = true }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(selected?.label ?: "Explore muscles", color = c.text, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.ExpandMore, null, tint = c.accent)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp), containerColor = c.card) {
            dataset.muscles.values.groupBy { it.group }.forEach { (group, muscles) ->
                Text(group, color = c.accent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                muscles.forEach { m ->
                    DropdownMenuItem(text = { Text(m.label, color = if (m == selected) c.accent else c.text) },
                        onClick = { expanded = false; onSelect(m) })
                }
            }
        }
    }
}
