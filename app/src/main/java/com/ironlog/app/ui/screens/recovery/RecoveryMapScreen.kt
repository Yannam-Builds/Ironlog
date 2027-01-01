package com.ironlog.app.ui.screens.recovery

import androidx.compose.runtime.mutableIntStateOf
import com.ironlog.app.domain.intelligence.RecoveryReadinessPolicy

import com.ironlog.app.ui.screens.body.atlasColor
import com.ironlog.app.ui.screens.body.AtlasMuscle
import com.ironlog.app.ui.screens.body.AtlasPlate
import com.ironlog.app.ui.screens.body.AtlasViewer
import com.ironlog.app.ui.screens.body.ATLAS_VIEWBOX
import com.ironlog.app.ui.screens.body.BodyMapDataset
import com.ironlog.app.ui.screens.body.buildDisplayReadiness
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.ironlog.app.ui.theme.IronLogRadius
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.domain.intelligence.ManualRecoveryInput
import com.ironlog.app.domain.intelligence.RecoveryReadinessEngine
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogThemeTokens
import com.ironlog.app.ui.components.ScreenHeader
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.StatsViewModel
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RECOVERY_WINDOWS = listOf("3 days" to 3, "7 days" to 7, "30 days" to 30, "90 days" to 90)
private val LEGEND = listOf(
    "<65% Fatigued" to "danger",
    "65–84% Recovering" to "warning",
    "≥85% Ready" to "success",
    "No data" to "faint",
)

@Composable
fun RecoveryMapScreen(
    vm: StatsViewModel = viewModel(),
    onBack: () -> Unit = {},
    onOpenVolumeAnalytics: () -> Unit = {},
) = Box(Modifier.fillMaxSize()) {
    val c = useTheme()
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val nowEpochMs = com.ironlog.app.ui.state.rememberPresentationTime().value
    val zone = ZoneId.systemDefault()
    val bodyMapDataset = com.ironlog.app.ui.screens.body.rememberBodyMapDataset(context)
    var windowKey by remember { mutableStateOf("30 days") }
    val rangeDays = remember(windowKey) { RECOVERY_WINDOWS.firstOrNull { it.first == windowKey }?.second ?: 30 }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedAtlasId by rememberSaveable { mutableStateOf<String?>(null) }
    var heat by atlasHeatState()
    var showViewer by rememberSaveable { mutableStateOf(false) }
    val decodedMesh = remember { mutableStateOf<com.ironlog.app.ui.screens.body.AtlasGlMesh?>(null) }
    var viewerBack by rememberSaveable { mutableStateOf(false) }
    var viewerId by rememberSaveable { mutableStateOf<String?>(null) }
    fun openMuscle(muscle: AtlasMuscle) {
        selected = muscle.key
        selectedAtlasId = muscle.id
    }
    fun dismissDetails() {
        selected = null
        selectedAtlasId = null
    }
    var muscleSearch by rememberSaveable { mutableStateOf("") }
    val muscleMatches = remember(muscleSearch) {
        val query = muscleSearch.trim()
        com.ironlog.app.ui.screens.body.BODY_REGIONS.filter { query.isEmpty() || it.label.contains(query, ignoreCase = true) }
    }
    var showManualModal by remember { mutableStateOf(false) }
    var savingCheckIn by remember { mutableStateOf(false) }
    var checkInError by remember { mutableStateOf<String?>(null) }


    val scope = rememberCoroutineScope()
    val settingsRepo = remember { com.ironlog.app.data.repository.SettingsRepository() }
    val painRegions = com.ironlog.app.domain.intelligence.RECOVERY_PAIN_REGIONS
    val observedSettings by remember(settingsRepo) {
        settingsRepo.observeStrings(setOf("manual_recovery_input") + painRegions.map { "pain_flag_$it" })
    }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val painFlags = painRegions.filter { observedSettings["pain_flag_$it"] == "true" }.toSet()
    val manualInput = com.ironlog.app.domain.intelligence.RecoveryCheckInCodec.decode(observedSettings["manual_recovery_input"], nowEpochMs)
    // The range filters explanatory history only, never the current recovery calculation.
    val history = state.history
    val cardioSessions = remember { com.ironlog.app.data.repository.recoveryCardioSessions() }.collectAsStateWithLifecycle(initialValue = emptyList()).value
    // Bounded (0.8–1.2×) recovery-speed personalisation from the user's own lift history.
    val recoveryCalibration = remember(history) {
        com.ironlog.app.domain.intelligence.ReadinessCalibrationEngine.halfLifeMultipliers(history)
    }
    val snapshot = remember(history, cardioSessions, painFlags, manualInput, nowEpochMs, zone, recoveryCalibration) {
        RecoveryReadinessEngine.snapshot(history, painFlags, manualInput, nowEpochMs, zone, cardioSessions = cardioSessions,
            halfLifeMultipliers = recoveryCalibration)
    }
    val readiness = snapshot.readiness
    val displayReadiness = remember(snapshot.bodyReadiness) { buildDisplayReadiness(snapshot.bodyReadiness) }
    val recoveryScore = snapshot.score
    val suggestions = remember(readiness, painFlags) {
        if (painFlags.isEmpty()) RecoveryReadinessEngine.suggestions(readiness) else listOf("Review pain flags before training; avoid painful movements.")
    }
    // Keep a finished chart when it scrolls off screen. New inputs get a fresh state
    // so a late background calculation cannot overwrite a newer check-in.
    val trend = remember(history, cardioSessions, painFlags, manualInput, nowEpochMs, zone, recoveryCalibration) {
        mutableStateOf<List<Pair<String, Int?>>?>(null)
    }

    val confidenceLabel = remember(snapshot.workloadEvidence, snapshot.score.hasEvidence, manualInput, snapshot.calibratedRegions) {
        val count = snapshot.workloadEvidence.values.flatten().map { it.workoutId }.distinct().size
        val base = when {
            count >= 16 -> "More recorded history — unvalidated estimate"
            count >= 3 -> "Limited recorded history"
            count > 0 -> "Very limited recorded history"
            else -> if (snapshot.score.hasEvidence) "Prior workload baseline · no recent evidence" else "No mapped workout evidence"
        }
        val withCheckIn = if (manualInput != null) "$base + manual check-in" else base
        if (snapshot.calibratedRegions.isEmpty()) withCheckIn
        else "$withCheckIn · ${snapshot.calibratedRegions.sorted().joinToString()} personalised from your logs"
    }

    if (showManualModal) {
        ManualRecoveryCheckInModal(
            initial = manualInput ?: ManualRecoveryInput(),
            painFlags = com.ironlog.app.ui.screens.body.bodyPainRegions(painFlags),
            painRegions = com.ironlog.app.domain.intelligence.BODY_RECOVERY_GROUPS.keys.toList(),
            saving = savingCheckIn,
            error = checkInError,
            onDismiss = { if (!savingCheckIn) showManualModal = false },
            onSave = { updatedInput, updatedFlags ->
                if (!savingCheckIn) {
                    savingCheckIn = true
                    checkInError = null
                    scope.launch {
                        try {
                            settingsRepo.saveRecoveryCheckIn(updatedInput, updatedFlags)
                            showManualModal = false
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { checkInError = "Could not save the check-in. Your entries are retained; try again." }
                        finally { savingCheckIn = false }
                    }
                }
            },
        )
    }

    val viewerOpen = showViewer && bodyMapDataset != null
    LazyColumn(
        // Leave the list and pager in place in composition, but never draw, hit-test or
        // expose them to accessibility behind the full-screen viewer.
        modifier = Modifier.fillMaxSize().layout { measurable, constraints ->
            val list = measurable.measure(constraints)
            layout(list.width, list.height) { if (!viewerOpen) list.place(0, 0) }
        }.background(c.bg).statusBarsPadding().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader(title = "Recovery Map", onBack = onBack)
        }
        item {
            RecoveryReadinessSummary(recoveryScore, confidenceLabel, painFlags.isNotEmpty()) { showManualModal = true }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Muscle map", color = c.text, fontWeight = FontWeight.Bold)
                    Text("Tap a muscle or explore in 3D.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    RecoveryBodyMap(
                        readiness  = displayReadiness,
                        dataset    = bodyMapDataset,
                        onSelect   = ::openMuscle,
                        heat = heat, onHeatChange = { heat = it },
                        onExplore  = { back ->
                            viewerBack = back
                            viewerId = null
                            showViewer = true
                        },
                        painFlags  = painFlags,
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Muscle details", color = c.text, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = muscleSearch, onValueChange = { muscleSearch = it },
                        label = { Text("Find a muscle") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        trailingIcon = if (muscleSearch.isNotEmpty()) ({
                            androidx.compose.material3.TextButton(onClick = { muscleSearch = "" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear") }
                        }) else null)
                    Text("Detail history", color = c.subtext, fontWeight = FontWeight.Medium)
                    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RECOVERY_WINDOWS.forEach { (label, _) ->
                            androidx.compose.material3.FilterChip(
                                selected = windowKey == label, onClick = { windowKey = label }, label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Detail history: $label" },
                            )
                        }
                    }
                    Text("Filters the exercise evidence in muscle details. Current readiness is unchanged.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    Text("Select a region to see which exercises contributed. Some muscles share a group estimate.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    if (muscleMatches.isEmpty()) Text("No matching muscles. Try another name or clear the search.", color = c.subtext)
                    muscleMatches.forEach { region ->
                        val value = displayReadiness[region.key]
                        val flagged = region.key in com.ironlog.app.ui.screens.body.bodyPainRegions(painFlags)
                        val status = if (flagged) "Pain flagged" else value?.let { "${(it * 100).toInt()}% estimated" } ?: "No data"
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics(mergeDescendants = true) { contentDescription = "${region.label}, $status"; this.selected = selected == region.key }
                                .clickable(onClickLabel = "Open ${region.label} details") { selected = region.key }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(region.label, color = c.text, modifier = Modifier.weight(1f))
                            Text(status, color = if (flagged) c.danger else c.subtext, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        // GAP-15: 14-day readiness trend chart
        item {
            val trend14 = trend.value
            if (trend14 == null) {
                LaunchedEffect(trend) {
                    trend.value = withContext(Dispatchers.Default) {
                        RecoveryReadinessEngine.trend14(history, painFlags, manualInput, nowEpochMs, zone,
                            cardioSessions = cardioSessions, halfLifeMultipliers = recoveryCalibration)
                    }
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Readiness trend — 14 days", color = c.muted,
                        fontSize = IronLogType.eyebrow.fontSize.sp,
                        fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                        letterSpacing = IronLogType.eyebrow.letterSpacing.sp)
                    Text("Reconstructed workload estimate. Only today includes current pain flags and check-in.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    val chartSize = Modifier.fillMaxWidth().height(120.dp)
                    if (trend14 == null) {
                        Box(chartSize, contentAlignment = Alignment.Center) {
                            Text("Calculating trend…", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                        }
                    } else {
                        ReadinessTrendChart(trend14 = trend14, modifier = chartSize)
                    }
                    val today = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(today.minusDays(13).toString().substring(5), color = c.muted, fontSize = IronLogType.micro.fontSize.sp)
                        Text(today.toString().substring(5), color = c.muted, fontSize = IronLogType.micro.fontSize.sp)
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.surface), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Suggestions", color = c.text, fontSize = IronLogType.section.fontSize.sp)
                    if (suggestions.isEmpty()) {
                        Text("Not enough recent data to generate suggestions.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    } else {
                        suggestions.forEach { tip ->
                            Text("- $tip", color = c.subtext, fontSize = IronLogType.body.fontSize.sp)
                        }
                    }
                }
            }
        }
        item {
            androidx.compose.material3.TextButton(onClick = onOpenVolumeAnalytics, modifier = Modifier.fillMaxWidth()) {
                Text("Open volume analytics", color = c.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }

    if (showViewer && bodyMapDataset != null) {
        AtlasViewer(bodyMapDataset, displayReadiness, painFlags, viewerBack, viewerId, heat,
            onDetails = ::openMuscle, onDismiss = { showViewer = false }, decodedMesh = decodedMesh)
    }
    val surface = bodyMapDataset?.muscles?.get(selectedAtlasId)
    if (selected != null || surface != null) {
        val region = selected
        RecoveryRegionSheet(
            region = region,
            surface = surface,
            onExplore = if (surface == null || showViewer) null else ({
                viewerId = surface.id
                dismissDetails()
                showViewer = true
            }),
            readiness = region?.let(displayReadiness::get),
            painFlagged = region in com.ironlog.app.ui.screens.body.bodyPainRegions(painFlags),
            evidence = remember(state.history, cardioSessions, region, rangeDays, nowEpochMs) {
                if (region == null) emptyList() else com.ironlog.app.domain.intelligence.bodyRecoveryEvidenceWindow(state.history, cardioSessions, region, rangeDays, nowEpochMs)
            },
            sourceLabel = confidenceLabel,
            bodyReadiness = snapshot.bodyReadiness,
            onDismiss = ::dismissDetails,
        )
    }
}

@Composable
internal fun RecoveryBodyMap(
    readiness: Map<String, Double>,
    dataset: BodyMapDataset?,
    onSelect: (AtlasMuscle) -> Unit,
    onExplore: (back: Boolean) -> Unit,
    heat: Boolean, onHeatChange: (Boolean) -> Unit,
    painFlags: Set<String> = emptySet(),
) {
    val c = useTheme()
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val sharedAspect = ATLAS_VIEWBOX.width / ATLAS_VIEWBOX.height
    val mapViewportHeight = 432.dp
    if (dataset == null) {
        Box(Modifier.fillMaxWidth().height(mapViewportHeight), contentAlignment = Alignment.Center) {
            Text("Muscle details are also available below.", color = c.muted)
        }
        return
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("Front", "Back").forEachIndexed { index, label ->
                val active = pagerState.currentPage == index
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (active) c.accent.copy(alpha = 0.16f) else c.surface)
                        .border(1.dp, if (active) c.accent.copy(alpha = 0.55f) else c.cardBorder, CircleShape)
                        .heightIn(min = 48.dp)
                        .selectable(selected = active, role = Role.Tab) { scope.launch { pagerState.animateScrollToPage(index) } }
                        .padding(horizontal = 18.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (active) c.accent else c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                }
            }
            Box(
                Modifier.heightIn(min = 48.dp).clip(CircleShape).background(c.surface)
                    .border(1.dp, c.cardBorder, CircleShape)
                    .clickable(onClickLabel = "Explore in 3D", role = Role.Button) { onExplore(pagerState.currentPage == 1) }
                    .padding(horizontal = 18.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("3D", color = c.accent, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(mapViewportHeight)
                .clipToBounds(),
        ) { page ->
            val isFront = page == 0
            val side = if (isFront) dataset.front else dataset.back
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val pageLayout = computeRecoveryMapPageLayout(
                    maxWidthDp = maxWidth.value,
                    maxHeightDp = maxHeight.value,
                    aspect = sharedAspect,
                )
                Box(
                    Modifier
                        .padding(top = pageLayout.topPaddingDp.dp)
                        .size(pageLayout.canvasWidthDp.dp, pageLayout.canvasHeightDp.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AtlasPlate(
                        side, readiness, painFlags, heat = heat,
                        modifier = Modifier.matchParentSize().semantics {
                            contentDescription = if (isFront) "Front muscle map" else "Back muscle map"
                        },
                        onSelect = { it?.let(onSelect) },
                    )
                }
            }
        }
        AtlasLayerControl(heat, onHeatChange)
        if (heat) RecoveryLegendFlow()
    }
}

internal data class RecoveryBodyMapPageLayout(
    val canvasWidthDp: Float,
    val canvasHeightDp: Float,
    val topPaddingDp: Float,
)

internal fun computeRecoveryMapPageLayout(
    maxWidthDp: Float,
    maxHeightDp: Float,
    aspect: Float,
): RecoveryBodyMapPageLayout {
    val topPaddingDp = 12f
    val availableHeightDp = (maxHeightDp - topPaddingDp).coerceAtLeast(1f)
    val widthLimitedHeightDp = (maxWidthDp * 0.80f) / aspect.coerceAtLeast(0.01f)
    val canvasHeightDp = minOf(availableHeightDp, widthLimitedHeightDp, 420f)
    return RecoveryBodyMapPageLayout(
        canvasWidthDp = canvasHeightDp * aspect,
        canvasHeightDp = canvasHeightDp,
        topPaddingDp = topPaddingDp,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecoveryLegendFlow() {
    val c = useTheme()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        LEGEND.forEach { (label, key) ->
            val dotColor = when (key) {
                "danger" -> c.danger
                "warning" -> c.warning
                "success" -> c.success
                else -> c.atlasColor(null, false, true)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(dotColor),
                )
                Text(label, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
            }
        }
    }
}

/**
 * Canvas line chart showing 14-day readiness trend with coloured zone bands:
 *   Red   0–65%  (low)
 *   Yellow 65–85% (moderate)
 *   Green  85–100% (good)
 * Missing-data days are represented as gaps (no interpolation).
 */
@Composable
internal fun ReadinessTrendChart(
    trend14: List<Pair<String, Int?>>,   // Unknown days are gaps, never fabricated zeroes.
    modifier: Modifier = Modifier,
) {
    if (trend14.isEmpty()) return
    val c = useTheme()

    Canvas(modifier = modifier.semantics { contentDescription = readinessTrendDescription(trend14) }) {
        val w = size.width
        val h = size.height
        val padTop = 8f
        val padBottom = 4f
        val chartH = h - padTop - padBottom

        fun yForScore(score: Int) = padTop + chartH * (1f - score / 100f)

        // Zone bands
        drawRect(color = c.danger.copy(alpha = 0.10f),   topLeft = Offset(0f, yForScore(RecoveryReadinessPolicy.RECOVERING)),  size = Size(w, yForScore(0)  - yForScore(RecoveryReadinessPolicy.RECOVERING)))
        drawRect(color = c.warning.copy(alpha = 0.08f),  topLeft = Offset(0f, yForScore(RecoveryReadinessPolicy.READY)),  size = Size(w, yForScore(RecoveryReadinessPolicy.RECOVERING) - yForScore(RecoveryReadinessPolicy.READY)))
        drawRect(color = c.success.copy(alpha = 0.07f),  topLeft = Offset(0f, yForScore(100)), size = Size(w, yForScore(RecoveryReadinessPolicy.READY) - yForScore(100)))

        // Zone divider lines
        drawLine(c.danger.copy(alpha = 0.25f),  Offset(0f, yForScore(RecoveryReadinessPolicy.RECOVERING)), Offset(w, yForScore(RecoveryReadinessPolicy.RECOVERING)),  strokeWidth = 1f)
        drawLine(c.warning.copy(alpha = 0.25f), Offset(0f, yForScore(RecoveryReadinessPolicy.READY)), Offset(w, yForScore(RecoveryReadinessPolicy.READY)), strokeWidth = 1f)

        // Line segments (skip gaps where score == 0 and no history)
        val stepX = w / (trend14.size - 1).coerceAtLeast(1).toFloat()
        val path = Path()
        var penDown = false
        trend14.forEachIndexed { i, (_, score) ->
            if (score == null) { penDown = false; return@forEachIndexed }
            val x = i * stepX
            val y = yForScore(score)
            if (!penDown) {
                path.moveTo(x, y)
                penDown = true
            } else {
                path.lineTo(x, y)
            }
        }
        drawPath(path, color = c.accent, style = Stroke(width = 2.5f, cap = StrokeCap.Round))

        // Dot on each point
        trend14.forEachIndexed { i, (_, score) ->
            if (score == null) return@forEachIndexed
            val x = i * stepX
            val y = yForScore(score)
            val dotColor = when {
                score >= RecoveryReadinessPolicy.READY -> c.success
                score >= RecoveryReadinessPolicy.RECOVERING -> c.warning
                else        -> c.danger
            }
            drawCircle(dotColor, radius = 4f, center = Offset(x, y))
            drawCircle(c.card,    radius = 2f, center = Offset(x, y))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecoveryRegionSheet(
    region: String?,
    surface: AtlasMuscle?,
    onExplore: (() -> Unit)?,
    readiness: Double?,
    painFlagged: Boolean,
    evidence: List<com.ironlog.app.domain.intelligence.RegionWorkloadEvidence>,
    sourceLabel: String,
    bodyReadiness: Map<String, Double> = emptyMap(),
    onDismiss: () -> Unit,
) {
    val c = useTheme()
    val action = when {
        painFlagged -> "Pain flagged: avoid painful movements; readiness is not medical clearance."
        readiness == null -> "Not enough recorded workload to estimate this region."
        readiness >= RecoveryReadinessPolicy.READY / 100.0 -> "Ready"
        readiness >= RecoveryReadinessPolicy.RECOVERING / 100.0 -> "Recovering"
        else -> "Fatigued · consider lighter work"
    }
    val hits = remember(evidence) {
        evidence.groupBy { it.exerciseName }.entries
            .sortedByDescending { it.value.sumOf { row -> row.workingSets * row.contribution } }
            .take(5).map { (name, rows) ->
                if (rows.any { it.cardioMinutes != null }) "$name (${rows.map { it.workoutId }.distinct().size} sessions · ${rows.sumOf { it.cardioMinutes ?: 0.0 }.toInt()} active minutes)"
                else "$name (${rows.map { it.workoutId }.distinct().size} sessions · ${rows.sumOf { it.workingSets }} working sets)"
            }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val displayRegion = com.ironlog.app.ui.screens.body.BODY_REGIONS.firstOrNull { it.key == region }?.label
            Text(surface?.label ?: displayRegion.orEmpty(), color = c.text, fontSize = IronLogType.title.fontSize.sp)
            if (surface != null) {
                Text(surface.detail, color = c.subtext)
                if (onExplore != null) androidx.compose.material3.TextButton(onClick = onExplore) {
                    Text("View in 3D", color = c.accent)
                }
                if (region != null && surface.id != region) {
                    Text("Showing the group estimate for $displayRegion.", color = c.muted)
                }
            }
            if (region == null) {
                Text("No independent workload estimate for this muscle.", color = c.muted)
                return@Column
            }
            Text(readiness?.let { "Estimated readiness ${(it * 100).toInt()}%" } ?: "No data", color = c.subtext)
            Text("Source: $sourceLabel", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
            Text(action, color = c.accent)
            com.ironlog.app.ui.screens.body.NamedMuscleAnatomy(region, bodyReadiness, surface)
            Text("Recent contributing exercises", color = c.muted, fontSize = IronLogType.meta.fontSize.sp, modifier = Modifier.padding(top = 4.dp))
            if (hits.isEmpty()) Text("Not enough recent data.", color = c.muted) else hits.forEach { Text("- $it", color = c.text) }
        }
    }
}

@Composable
internal fun ManualRecoveryCheckInModal(
    initial: ManualRecoveryInput,
    painFlags: Set<String> = emptySet(),
    painRegions: List<String> = emptyList(),
    saving: Boolean = false,
    error: String? = null,
    onDismiss: () -> Unit,
    onSave: (ManualRecoveryInput, Set<String>) -> Unit,
) {
    val c = useTheme()
    var soreness by remember { mutableIntStateOf(initial.soreness) }
    var sleep by remember { mutableIntStateOf(initial.sleepQuality) }
    var energy by remember { mutableIntStateOf(initial.energy) }
    var notes by remember { mutableStateOf(initial.notes) }
    // GAP-20: pain flags editable in this modal
    var localPainFlags by remember { mutableStateOf(painFlags) }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Card(
            colors = CardDefaults.cardColors(containerColor = c.card),
            border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) {
            Column(
                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Recovery check-in", color = c.text, fontSize = IronLogType.title.fontSize.sp)
                error?.let { Text(it, color = c.danger, modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) }

                Text("Soreness: 1 = No soreness · 5 = Severe", color = c.muted)
                ScoreRow(label = "Soreness (1-5)", value = soreness, c = c, enabled = !saving) { soreness = it }
                Text("Sleep and energy: 1 = Poor · 5 = Great", color = c.muted)
                ScoreRow(label = "Sleep (1-5)", value = sleep, c = c, enabled = !saving) { sleep = it }
                ScoreRow(label = "Energy (1-5)", value = energy, c = c, enabled = !saving) { energy = it }

                // GAP-20: Pain flags per muscle region
                if (painRegions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("⚠️ Pain / Injury Flags", color = c.danger, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold)
                        Text("Flagged muscles show 0% readiness regardless of training history.", color = c.muted, fontSize = IronLogType.micro.fontSize.sp)
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            painRegions.forEach { region ->
                                val flagged = region in localPainFlags
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(IronLogRadius.full.dp))
                                        .background(if (flagged) c.danger.copy(alpha = 0.15f) else c.surface)
                                        .border(1.dp, if (flagged) c.danger else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                        .heightIn(min = 48.dp)
                                        .semantics { contentDescription = "Pain flag ${com.ironlog.app.ui.screens.body.BODY_REGIONS.firstOrNull { it.key == region }?.label ?: region}" }
                                        .toggleable(value = flagged, enabled = !saving, role = Role.Checkbox) { checked ->
                                            localPainFlags = if (checked) localPainFlags + region else localPainFlags - region
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        (if (flagged) "⚠ " else "") + (com.ironlog.app.ui.screens.body.BODY_REGIONS.firstOrNull { it.key == region }?.label ?: region),
                                        color = if (flagged) c.danger else c.subtext,
                                        fontSize = IronLogType.meta.fontSize.sp,
                                        fontWeight = if (flagged) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Notes (optional)", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                    OutlinedTextField(
                        value = notes,
                        enabled = !saving,
                        onValueChange = { notes = it },
                        placeholder = { Text("How are you feeling?", color = c.muted) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(
                        onClick = onDismiss,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = c.muted),
                        border = androidx.compose.foundation.BorderStroke(1.dp, c.faint)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onSave(ManualRecoveryInput(soreness, sleep, energy, notes = notes), localPainFlags) },
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent.copy(alpha = 0.15f), contentColor = c.accent),
                        border = androidx.compose.foundation.BorderStroke(1.dp, c.accent)
                    ) {
                        Text(if (saving) "Saving…" else "Save")
                    }
                }
            }
        }
    }
}

// buildDisplayReadiness → BodyMapCanvas.kt

@Composable
private fun ScoreRow(label: String, value: Int, c: IronLogThemeTokens, enabled: Boolean = true, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..5).forEach { i ->
                val active = value == i
                val bg = if (active) c.accent.copy(alpha = 0.15f) else Color.Transparent
                val borderColor = if (active) c.accent else c.faint
                val tc = if (active) c.accent else c.muted
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .background(bg, RoundedCornerShape(8.dp))
                        .border(1.dp, color = borderColor, shape = RoundedCornerShape(8.dp))
                        .semantics { contentDescription = "$label, $i" }
                        .selectable(selected = active, enabled = enabled, role = Role.RadioButton) { onChange(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("$i", color = tc, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
