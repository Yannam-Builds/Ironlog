package com.ironlog.app.ui.screens.plans

import androidx.core.graphics.toColorInt
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.core.content.FileProvider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.export.readUtf8Document
import com.ironlog.app.data.export.MAX_JSON_BACKUP_DOCUMENT_BYTES
import com.ironlog.app.data.plan.PlanJsonCodec
import com.ironlog.app.ui.components.PageHeader
import com.ironlog.app.ui.components.InlineDisclosure
import com.ironlog.app.ui.components.IronLogDropdownMenu
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.UiPlan
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogThemeTokens
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.PlansViewModel
import com.ironlog.app.ui.viewmodel.StatsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlansScreen(
    vm: PlansViewModel = viewModel(),
    statsVm: StatsViewModel = viewModel(),
    onOpenPlan: (String) -> Unit = {},
    onStartWorkout: (planId: String, dayId: String) -> Unit = { _, _ -> },
    onOpenProgramPicker: () -> Unit = {},
    onOpenAIPlan: () -> Unit = {},
) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rawPlans by vm.plans.collectAsStateWithLifecycle()
    val statsState by statsVm.state.collectAsStateWithLifecycle()
    val history = statsState.history

    // Local state for dragging overrides.
    // Keep this stable across upstream emissions so reorder interaction doesn't snap/reset.
    var orderedIds by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(rawPlans) {
        val rawIds = rawPlans.map { it.id }
        orderedIds = when {
            orderedIds.isEmpty() -> rawIds
            else -> {
                val existing = orderedIds.filter { it in rawIds }
                val added = rawIds.filter { it !in existing }
                existing + added
            }
        }
    }
    val plans = remember(rawPlans, orderedIds) {
        if (orderedIds.isEmpty()) rawPlans
        else orderedIds.mapNotNull { id -> rawPlans.find { it.id == id } }
    }

    var showImport by remember { mutableStateOf(false) }
    // CLAUDE-PHONE-002: Back first collapses the import panel, only while Plans is the visible tab page.
    androidx.activity.compose.BackHandler(
        enabled = showImport && com.ironlog.app.navigation.LocalTabPageIsCurrent.current,
    ) { showImport = false }
    var showQrScan by rememberSaveable { mutableStateOf(false) }
    var qrSharePlan by remember { mutableStateOf<UiPlan?>(null) }
    var importing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var planToDelete by remember { mutableStateOf<UiPlan?>(null) }

    // File picker for plan import
    val planImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) { importing = false; return@rememberLauncherForActivityResult }
        scope.launch(Dispatchers.IO) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { readUtf8Document(it, MAX_JSON_BACKUP_DOCUMENT_BYTES, "Plan file") }
                    ?: error("Could not open plan file")
            }.getOrElse { e ->
                withContext(Dispatchers.Main) { status = "Could not read file: ${e.message}"; importing = false }
                return@launch
            }
            val result = runCatching {
                val decoded = PlanJsonCodec.decodeWithReport(text)
                vm.importPlansNow(decoded.plans, decoded.skipped)
            }
            withContext(Dispatchers.Main) {
                importing = false
                result
                    .onFailure { status = "Import failed: ${it.message}" }
                    .onSuccess { imported ->
                        if (imported.imported == 0) {
                            status = "No valid plans found (${imported.skipped} skipped)."
                        } else {
                            showImport = false
                            status = buildString {
                                append("Imported ${imported.imported} plan(s) and ${imported.importedExercises} exercise(s)")
                                if (imported.createdCustomExercises > 0) append("; added ${imported.createdCustomExercises} custom")
                                if (imported.unresolved > 0) append("; ${imported.unresolved} unresolved")
                                if (imported.skipped > 0) append("; ${imported.skipped} skipped")
                                append('.')
                            }
                        }
                    }
            }
        }
    }

    var showNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    var showRenamePlan by remember { mutableStateOf<UiPlan?>(null) }
    var renameVal by remember { mutableStateOf("") }

    val lazyListState = rememberLazyListState()
    var reorderPersistJob by remember { mutableStateOf<Job?>(null) }
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        // Offsets before plan items:
        // 1) PageHeader item
        // 2) Header-actions/import/status item
        val offset = 2
        val fromIdx = from.index - offset
        val toIdx = to.index - offset
        if (fromIdx in orderedIds.indices && toIdx in orderedIds.indices) {
            orderedIds = orderedIds.toMutableList().apply { add(toIdx, removeAt(fromIdx)) }
            reorderPersistJob?.cancel()
            reorderPersistJob = scope.launch {
                delay(220)
                vm.reorderPlans(orderedIds)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 120.dp),
            verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(12.dp)
        ) {
            // FIXED: 6 — PageHeader for tab screen
            item {
                PageHeader(
                    eyebrow = "Training",
                    title = "Plans",
                    subtitle = "${plans.size} program${if (plans.size == 1) "" else "s"}",
                )
            }
            // Header actions
            item {
                Column(verticalArrangement = appSpacedBy(10.dp), modifier = Modifier.appPadding(bottom = 4.dp)) {
                    OutlinedButton(onClick = onOpenProgramPicker, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.LibraryBooks, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Browse programs")
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stackActions = maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.3f
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (stackActions) 1 else 2,
                        horizontalArrangement = appSpacedBy(8.dp)) {
                        TextButton(onClick = { showImport = !showImport }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { stateDescription = if (showImport) "Expanded" else "Collapsed" }) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showImport) "Hide import options" else "Import plan")
                        }
                        TextButton(onClick = onOpenAIPlan, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create with AI")
                        }
                    }
                    }
                }

                if (showImport) {
                    Spacer(Modifier.height(appGapDp(10.dp)))
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !importing,
                        onClick = {
                            importing = true
                            try { planImportPicker.launch(arrayOf("application/json", "text/plain", "*/*")) }
                            catch (failure: Exception) { importing = false; status = failure.message ?: "Could not open file picker." }
                        },
                    ) { Text(if (importing) "IMPORTING…" else "PICK JSON FILE") }
                    TextButton(enabled = !importing, onClick = { showQrScan = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Scan plan QR")
                    }
                }

                if (status.isNotBlank()) {
                    Text(status, color = c.accent, modifier = Modifier.padding(vertical = 8.dp))
                }
            }

            if (plans.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = appSpacedBy(8.dp)
                    ) {
                          Icon(Icons.AutoMirrored.Outlined.List, null, tint = c.muted, modifier = Modifier.size(24.dp))
                        Text("No plans yet", color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.section.fontSize.sp)
                        Text(
                            "Browse a program above, import one, or create a routine with AI.",
                            color = c.muted,
                            fontSize = IronLogType.body.fontSize.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            items(plans, key = { it.id }) { plan ->
                ReorderableItem(reorderState, key = plan.id) { isDragging ->
                    PlanCard(
                        plan = plan,
                        history = history,
                        isDragging = isDragging,
                        onOpen = { onOpenPlan(plan.id) },
                        onRename = { showRenamePlan = plan; renameVal = plan.name },
                        onDelete = { planToDelete = plan },
                        onDuplicate = { vm.duplicatePlan(plan) },
                        onSetActive = { vm.setActivePlan(plan.id) },
                        onShareQr = { qrSharePlan = plan },
                        onShare = {
                            scope.launch {
                                try {
                                    val uri = withContext(Dispatchers.IO) {
                                        val json = PlanJsonCodec.encode(plan).toString(2)
                                        val directory = java.io.File(context.filesDir, "plan_exports").apply { mkdirs() }
                                        val file = java.io.File(directory, "ironlog-plan-${java.util.UUID.randomUUID()}.json").apply { writeText(json) }
                                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    }
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        clipData = android.content.ClipData.newUri(context.contentResolver, "Plan JSON", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share ${plan.name}"))
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { status = failure.message ?: "Could not share the plan file." }
                            }
                        },
                        onStart = { dayId -> onStartWorkout(plan.id, dayId) },
                        modifier = Modifier.draggableHandle(),
                    )
                }
            }

            // Footer
            item {
                DashedNewPlanButton(c) { showNew = true }
            }
        }
    }

    // Delete Plan Confirmation Dialog
    planToDelete?.let { plan ->
        AlertDialog(
            onDismissRequest = { planToDelete = null },
            title = { Text("Delete \"${plan.name}\"?", color = c.text) },
            text = { Text("This will permanently delete the plan and all its days. This cannot be undone.", color = c.subtext) },
            confirmButton = {
                TextButton(onClick = {
                    vm.removePlan(plan.id)
                    planToDelete = null
                }) {
                    Text("Delete", color = c.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { planToDelete = null }) {
                    Text("Cancel", color = c.muted)
                }
            },
            containerColor = c.card,
        )
    }

    if (showNew) {
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("New plan", color = c.text) },
            text = { OutlinedTextField(newName, { newName = it }, label = { Text("Plan name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(enabled = newName.isNotBlank(), onClick = {
                vm.addPlan(newName.trim()); newName = ""; showNew = false
            }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancel") } },
            containerColor = c.card,
        )
    }
    showRenamePlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { showRenamePlan = null },
            title = { Text("Rename plan", color = c.text) },
            text = { OutlinedTextField(renameVal, { renameVal = it }, label = { Text("Plan name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(enabled = renameVal.isNotBlank(), onClick = {
                vm.renamePlan(plan.id, renameVal.trim()); showRenamePlan = null
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showRenamePlan = null }) { Text("Cancel") } },
            containerColor = c.card,
        )
    }
    qrSharePlan?.let { plan -> PlanQrShareSheet(plan, onDismiss = { qrSharePlan = null }) }
    if (showQrScan) {
        PlanQrScanScreen(onDismiss = { showQrScan = false }, onImport = { plan ->
            check(!importing) { "Another plan import is still running." }
            importing = true
            try {
                val result = vm.importPlansNow(listOf(plan))
                check(result.imported == 1) { "Plan could not be imported. Review the QR code and try again." }
                status = buildString {
                    append("Imported ${result.imported} plan and ${result.importedExercises} exercises")
                    if (result.createdCustomExercises > 0) append("; added ${result.createdCustomExercises} custom")
                    if (result.unresolved > 0) append("; ${result.unresolved} unresolved")
                    if (result.skipped > 0) append("; ${result.skipped} skipped")
                    append('.')
                }
                showQrScan = false
                showImport = false
            } finally { importing = false }
        })
    }

}

@Composable
private fun PlanCard(
    plan: UiPlan,
    modifier: Modifier = Modifier,
    history: List<HistoryEntry> = emptyList(),
    isDragging: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onShareQr: () -> Unit,
    onDuplicate: () -> Unit = {},
    onSetActive: () -> Unit = {},
    onStart: (dayId: String) -> Unit = {},
) {
    val c = useTheme()
    var expandedMenu by remember { mutableStateOf(false) }
    var showDayPicker by remember { mutableStateOf(false) }
    // CLAUDE-PHONE-002: an open session picker is dismissed by Back before the tab-root policy applies.
    androidx.activity.compose.BackHandler(
        enabled = showDayPicker && com.ironlog.app.navigation.LocalTabPageIsCurrent.current,
    ) { showDayPicker = false }
    val exCount = plan.days.sumOf { it.exercises.count { !it.isWarmup } }
    // GAP-19: plan session stats — count sessions matching any day in this plan
    val planDayIds = remember(plan.days) { plan.days.map { it.id }.toSet() }
    val planSessions = remember(history, planDayIds) {
        history.filter { it.planDayUid != null && it.planDayUid in planDayIds }
    }
    val sessionCount = planSessions.size
    val lastUsedDaysAgo = remember(planSessions) {
        if (planSessions.isEmpty()) null
        else {
            val latestMs = planSessions.maxOfOrNull {
                com.ironlog.app.domain.gamification.parseHistoryInstant(it.date)?.toEpochMilli() ?: return@remember null
            } ?: return@remember null
            val diffDays = ((System.currentTimeMillis() - latestMs) / (1000L * 60 * 60 * 24)).toInt()
            diffDays
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (isDragging) c.surface else c.card)
            .border(
                width = 1.dp,
                color = when {
                    isDragging -> c.accent
                    plan.isActive -> c.accentBorder
                    else -> c.cardBorder
                },
                shape = RoundedCornerShape(20.dp),
            ),
    ) {
        Column(Modifier.appPadding(16.dp), verticalArrangement = appSpacedBy(12.dp)) {
            // The title opens editing; the separate Start action starts a session.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(12.dp)) {
                // Plan info — fills remaining space
                Column(Modifier.weight(1f).clickable(onClickLabel = "Edit plan", onClick = onOpen)) {
                    Text(
                        plan.name,
                        color = c.text,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = IronLogType.section.fontSize.sp,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (plan.isActive) {
                        Text(
                            "Active program",
                            color = c.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp,
                            modifier = Modifier.appPadding(top = 2.dp),
                        )
                    }
                    Text(
                        "${plan.days.size} days · $exCount exercises",
                        color = c.subtext,
                        fontSize = IronLogType.meta.fontSize.sp,
                        modifier = Modifier.appPadding(top = 2.dp),
                    )
                    // GAP-19: session stats sub-label
                    val statsLabel = if (sessionCount == 0) {
                        "No sessions yet"
                    } else {
                        val lastLabel = when {
                            lastUsedDaysAgo == null -> ""
                            lastUsedDaysAgo == 0 -> " · last used today"
                            lastUsedDaysAgo == 1 -> " · last used yesterday"
                            else -> " · last used $lastUsedDaysAgo days ago"
                        }
                        "$sessionCount session${if (sessionCount == 1) "" else "s"}$lastLabel"
                    }
                    Text(
                        statsLabel,
                        color = c.muted,
                        fontSize = IronLogType.micro.fontSize.sp,
                        modifier = Modifier.appPadding(top = 1.dp),
                    )
                }
                // 3-dot menu
                Box {
                    IconButton(onClick = { expandedMenu = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${plan.name}", tint = c.muted, modifier = Modifier.size(22.dp))
                    }
                IronLogDropdownMenu(expandedMenu, { expandedMenu = false }) {
                        DropdownMenuItem(text = { Text("Edit Plan", color = c.text) }, onClick = { expandedMenu = false; onOpen() })
                        DropdownMenuItem(text = { Text("Rename", color = c.text) }, onClick = { expandedMenu = false; onRename() })
                        if (!plan.isActive) {
                            DropdownMenuItem(text = { Text("Set as Active", color = c.text) }, onClick = { expandedMenu = false; onSetActive() })
                        }
                        DropdownMenuItem(text = { Text("Duplicate", color = c.text) }, onClick = { expandedMenu = false; onDuplicate() })
                        DropdownMenuItem(text = { Text("Share JSON", color = c.text) }, onClick = { expandedMenu = false; onShare() })
                        DropdownMenuItem(text = { Text("Share QR", color = c.text) }, onClick = { expandedMenu = false; onShareQr() })
                        DropdownMenuItem(text = { Text("Delete", color = c.danger) }, onClick = { expandedMenu = false; onDelete() })
                    }
                }
                // Drag handle
                Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Menu, contentDescription = "Drag to reorder ${plan.name}", tint = c.muted, modifier = Modifier.size(22.dp))
                }
            }

            // Colored day chips
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = appSpacedBy(6.dp), verticalArrangement = appSpacedBy(6.dp)) {
                plan.days.forEach { d ->
                    val safeColorStr = if (d.color.startsWith("#") && d.color.length == 7) d.color else "#E53935"
                    val parsedColor = Color(safeColorStr.toColorInt())
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(parsedColor.copy(alpha = 0.16f))
                            .border(1.dp, parsedColor.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                            .appPadding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(d.name, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.eyebrow.fontSize.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // START button
            if (plan.days.size == 1) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accent)
                        .clickable { onStart(plan.days.first().id) }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(6.dp)) {
                        Icon(Icons.Outlined.PlayArrow, null, tint = c.textOnAccent, modifier = Modifier.size(14.dp))
                        Text("Start workout", color = c.textOnAccent, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.meta.fontSize.sp, letterSpacing = 0.sp)
                    }
                }
            } else if (plan.days.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (showDayPicker) c.accent.copy(alpha = 0.85f) else c.accent)
                        .semantics { stateDescription = if (showDayPicker) "Expanded" else "Collapsed" }
                        .clickable { showDayPicker = !showDayPicker }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(6.dp)) {
                        Icon(Icons.Outlined.PlayArrow, null, tint = c.textOnAccent, modifier = Modifier.size(14.dp))
                        Text(
                            if (showDayPicker) "CHOOSE SESSION ▲" else "START WORKOUT ▼",
                            color = c.textOnAccent,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = IronLogType.meta.fontSize.sp,
                            letterSpacing = 0.sp,
                        )
                    }
                }
                InlineDisclosure(expanded = showDayPicker) {
                    Column(verticalArrangement = appSpacedBy(6.dp)) {
                        plan.days.forEach { day ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.accent.copy(alpha = 0.08f))
                                    .border(1.dp, c.accent.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                                    .clickable { onStart(day.id); showDayPicker = false }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(8.dp)) {
                                    Icon(Icons.Outlined.PlayArrow, null, tint = c.accent, modifier = Modifier.size(13.dp))
                                    Text(day.name, color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.body.fontSize.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                }
                                Text("${day.exercises.count { !it.isWarmup }} exercises", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashedNewPlanButton(c: IronLogThemeTokens, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.accentSoft)
            .clickable(onClick = onClick)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Draw dashed border natively using Modifier.drawBehind if wanted, or just standard border
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(8.dp)) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
            Text("New plan", color = c.accent, fontWeight = FontWeight.Bold, fontSize = IronLogType.meta.fontSize.sp, letterSpacing = 0.sp)
        }
    }
}

