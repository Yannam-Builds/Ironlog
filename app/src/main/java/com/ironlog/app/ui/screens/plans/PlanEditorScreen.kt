package com.ironlog.app.ui.screens.plans

import androidx.core.graphics.toColorInt
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.LocalContext
import com.ironlog.app.domain.intelligence.CloudAiEngine
import com.ironlog.app.domain.intelligence.CloudAiKeyStore
import com.ironlog.app.domain.intelligence.ProgramRules
import com.ironlog.app.ui.viewmodel.AppDataViewModel
import com.valentinilk.shimmer.shimmer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.typographyTextStyle
import com.ironlog.app.ui.components.InlineDisclosure
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.model.LegacyExerciseShape
import com.ironlog.app.data.model.PlanExerciseInput
import com.ironlog.app.data.repository.ExerciseRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.exerciseProgressionOverrideKey
import com.ironlog.app.data.repository.observePlanExerciseNotesVisible
import com.ironlog.app.data.repository.programProgressionRulesKey
import com.ironlog.app.data.repository.setPlanExerciseNotesVisible
import com.ironlog.app.ui.components.ExerciseNotesSettingsDialog
import com.ironlog.app.ui.components.IronLogDropdownMenu
import com.ironlog.app.ui.components.ScreenHeader
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.UiPlanExercise
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.PlansViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val DAY_COLORS = listOf("#FF4500", "#0080FF", "#00C170", "#A020F0", "#FFD700", "#FF6B35", "#00BCD4")

private val rulesJson = Json { ignoreUnknownKeys = true }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanEditorScreen(
    planId: String,
    vm: PlansViewModel = viewModel(),
    exerciseRepo: ExerciseRepository = ExerciseRepository(),
    onBack: () -> Unit = {},
    onStartWorkout: (dayId: String) -> Unit = {}
) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { SettingsRepository() }
    val appVm: AppDataViewModel = viewModel()
    val appState by appVm.state.collectAsStateWithLifecycle()
    val cloudSettings = appState.settings
    val credentialRevision by CloudAiKeyStore.revision.collectAsStateWithLifecycle()
    val cloudApiKey = remember(credentialRevision, cloudSettings.cloudAiProviderPreset, cloudSettings.cloudAiBaseUrl) {
        CloudAiKeyStore.load(context, cloudSettings.cloudAiProviderPreset, cloudSettings.cloudAiBaseUrl)
    }
    val cloudConfigured = cloudApiKey.isNotBlank()
        && cloudSettings.cloudAiBaseUrl.isNotBlank()
        && cloudSettings.cloudAiModelName.isNotBlank()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val plan = plans.firstOrNull { it.id == planId }
    val planNotesVisible by remember(settingsRepo) {
        settingsRepo.observePlanExerciseNotesVisible()
    }.collectAsStateWithLifecycle(initialValue = true)

    var editDayIdx by remember(planId) { mutableIntStateOf(0) }
    var showAddDay by remember { mutableStateOf(false) }
    var dayName by remember { mutableStateOf("") }
    var pickerDayId by remember(planId) { mutableStateOf<String?>(null) }
    var editorActionError by remember(planId) { mutableStateOf<String?>(null) }
    var allExercises by remember { mutableStateOf<List<LegacyExerciseShape>>(emptyList()) }

    var editingPlanName by remember { mutableStateOf(false) }
    var planNameInput by remember { mutableStateOf("") }

    var editingDayId by remember { mutableStateOf<String?>(null) }
    var dayNameInput by remember { mutableStateOf("") }

    var rules by remember { mutableStateOf(ProgramRules()) }
    var rulesExpanded by rememberSaveable(planId) { mutableStateOf(false) }
    var showNotesSettings by remember { mutableStateOf(false) }
    var deletingPlanNotes by remember { mutableStateOf(false) }
    var notesSettingsError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            allExercises = withContext(Dispatchers.IO) { exerciseRepo.getExercisesSnapshot() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            editorActionError = "Could not load the exercise library. Open Add exercise to retry."
        }
    }
    LaunchedEffect(planId) {
        val raw = settingsRepo.getString(programProgressionRulesKey(planId))
        if (!raw.isNullOrBlank()) {
            runCatching { rules = rulesJson.decodeFromString<ProgramRules>(raw) }
        }
    }

    fun saveRules(next: ProgramRules) {
        rules = next
        scope.launch {
            runCatching { settingsRepo.setSetting(programProgressionRulesKey(planId), rulesJson.encodeToString(next)) }
        }
    }

    if (plan == null) {
        Column(Modifier.fillMaxSize().background(c.bg).padding(16.dp)) { Text("Plan not found", color = c.text) }
        return
    }

    val activeDay = plan.days.getOrNull(editDayIdx)
    var reordering by remember(planId) { mutableStateOf(false) }
    var reorderError by remember(planId) { mutableStateOf<String?>(null) }
    val lazyListState = rememberLazyListState()
    suspend fun moveExercise(fromKey: Any?, toKey: Any?) {
        val day = activeDay ?: return
        if (reordering) return
        reordering = true
        reorderError = null
        try {
            // Keep rendering the persisted list until both the write and refresh finish.
            persistPlanExerciseMove(day.exercises.map { it.id }, fromKey, toKey) { ids ->
                vm.reorderExercisesAndAwait(day.id, ids)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            reorderError = "Could not reorder exercises. Please try again."
        } finally {
            reordering = false
        }
    }
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        moveExercise(from.key, to.key)
    }

    LazyColumn(
        state = lazyListState,
        modifier = Modifier.fillMaxSize().background(c.bg).statusBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(12.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp)
    ) {
        item {
            ScreenHeader(
                title = "Edit plan",
                onBack = onBack,
                action = {
                    IconButton(onClick = { notesSettingsError = null; showNotesSettings = true }) {
                        Icon(
                            Icons.Outlined.NoteAlt,
                            contentDescription = "Plan note settings",
                            tint = if (planNotesVisible) c.accent else c.muted,
                        )
                    }
                },
            )
        }
        editorActionError?.let { message ->
            item(key = "editor-action-error") {
                Text(message, color = c.danger, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (reorderError != null || reordering) {
            item(key = "reorder-status") {
                Text(
                    text = reorderError ?: "Saving exercise order…",
                    color = if (reorderError != null) c.danger else c.muted,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        item {
            if (editingPlanName) {
                Row(horizontalArrangement = appSpacedBy(8.dp)) {
                    OutlinedTextField(
                        value = planNameInput,
                        onValueChange = { planNameInput = it },
                        label = { Text("Plan name") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    Button(onClick = {
                        if (planNameInput.isNotBlank()) vm.renamePlan(plan.id, planNameInput.trim())
                        editingPlanName = false
                    }, colors = ButtonDefaults.buttonColors(containerColor = c.accent)) { Text("Save", color = c.textOnAccent) }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                    planNameInput = plan.name; editingPlanName = true
                }) {
                    Text(plan.name, color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.title.fontSize.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(appGapDp(6.dp)))
                    Icon(Icons.Outlined.Edit, contentDescription = "Rename plan", tint = c.muted, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(appGapDp(8.dp)))
            val isDeloadWeek = rules.deloadEveryWeeks > 0 && rules.currentWeek % rules.deloadEveryWeeks == 0
            if (isDeloadWeek) {
                Text("DELOAD WEEK · Reduce load and volume for recovery", color = c.warning,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = appSpacedBy(8.dp)) {
                itemsIndexed(plan.days) { idx, day ->
                    AssistChip(
                        onClick = { editDayIdx = idx },
                        label = {
                            Text(day.name, color = if (idx == editDayIdx) c.accent else c.text)
                        },
                    )
                }
                item {
                    AssistChip(onClick = { showAddDay = !showAddDay }, label = { Text("+ Day") })
                }
            }
            if (showAddDay) {
                Row(horizontalArrangement = appSpacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedTextField(dayName, { dayName = it }, placeholder = { Text("Day name") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = {
                        if (dayName.trim().isNotEmpty()) {
                            vm.addDay(plan.id, dayName.trim(), DAY_COLORS[plan.days.size % DAY_COLORS.size])
                            dayName = ""; showAddDay = false
                        }
                    }, colors = ButtonDefaults.buttonColors(containerColor = c.accent)) { Text("ADD", color = c.textOnAccent) }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = c.card),
                border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                shape = RoundedCornerShape(IronLogRadius.xl.dp),
            ) {
                Column(Modifier.fillMaxWidth().appPadding(16.dp), verticalArrangement = appSpacedBy(10.dp)) {
                    TextButton(onClick = { rulesExpanded = !rulesExpanded },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .semantics { stateDescription = if (rulesExpanded) "Expanded" else "Collapsed" },
                        contentPadding = PaddingValues(0.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = appSpacedBy(4.dp)) {
                            Text("Program rules", color = c.text, fontWeight = FontWeight.SemiBold)
                            Text("Week ${rules.currentWeek} of ${rules.blockLengthWeeks} · ${when (rules.progressionModel) {
                                "linear" -> "Linear"
                                "percent_1rm" -> "${rules.percent1RM}% estimated 1RM"
                                "rpe_rir" -> "RPE ${rules.rpeTarget} / RIR ${rules.rirTarget}"
                                else -> "Double progression"
                            }}", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                        }
                        Icon(if (rulesExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null, tint = c.muted)
                    }
                    InlineDisclosure(expanded = rulesExpanded) {
                    Column(verticalArrangement = appSpacedBy(10.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = appSpacedBy(8.dp)) {
                        Column {
                            Text("Program rules", color = c.muted, fontSize = IronLogType.eyebrow.fontSize.sp, fontWeight = FontWeight(700), letterSpacing = 0.sp)
                            Text("Week ${rules.currentWeek} of ${rules.blockLengthWeeks}", color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.title.fontSize.sp)
                        }
                        Row(horizontalArrangement = appSpacedBy(6.dp)) {
                            Box(
                                Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                    .clickable {
                                        val max = rules.blockLengthWeeks
                                        val prev = ((rules.currentWeek - 2 + max) % max) + 1
                                        saveRules(rules.copy(currentWeek = prev))
                                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text("−", color = c.accent, fontWeight = FontWeight.Bold) }
                            Box(
                                Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                    .clickable {
                                        val max = rules.blockLengthWeeks
                                        val next = (rules.currentWeek % max) + 1
                                        saveRules(rules.copy(currentWeek = next))
                                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text("+", color = c.accent, fontWeight = FontWeight.Bold) }
                        }
                    }

                    FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                        listOf("double_progression" to "Double", "linear" to "Linear", "percent_1rm" to "%1RM", "rpe_rir" to "RPE/RIR").forEach { (id, label) ->
                            val active = rules.progressionModel == id
                            Box(
                                Modifier
                                    .background(if (active) c.accent else c.surface, RoundedCornerShape(IronLogRadius.full.dp))
                                    .border(1.dp, if (active) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                    .clickable { saveRules(rules.copy(progressionModel = id)) }
                                    .heightIn(min = 48.dp).wrapContentHeight()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) { Text(label, color = if (active) c.textOnAccent else c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight(600)) }
                        }
                    }

                    FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                        listOf(3, 4, 5, 6).forEach { weeks ->
                            val active = rules.blockLengthWeeks == weeks
                            Box(
                                Modifier
                                    .background(if (active) c.accent else c.surface, RoundedCornerShape(IronLogRadius.full.dp))
                                    .border(1.dp, if (active) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                    .clickable { saveRules(rules.copy(blockLengthWeeks = weeks, currentWeek = minOf(rules.currentWeek, weeks), deloadEveryWeeks = weeks)) }
                                    .heightIn(min = 48.dp).wrapContentHeight()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) { Text("${weeks}wk", color = if (active) c.textOnAccent else c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight(600)) }
                        }
                    }

                    if (rules.progressionModel == "percent_1rm") {
                        FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                            listOf(65, 70, 75, 80, 85).forEach { pct ->
                                val active = rules.percent1RM == pct
                                Box(
                                    Modifier
                                        .background(if (active) c.accent else c.surface, RoundedCornerShape(IronLogRadius.full.dp))
                                        .border(1.dp, if (active) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                        .clickable { saveRules(rules.copy(percent1RM = pct)) }
                                        .heightIn(min = 48.dp).wrapContentHeight()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) { Text("$pct%", color = if (active) c.textOnAccent else c.muted, fontSize = IronLogType.meta.fontSize.sp) }
                            }
                        }
                    }

                    if (rules.progressionModel == "rpe_rir") {
                        FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                            listOf(7, 8, 9).forEach { rpe ->
                                val active = rules.rpeTarget == rpe
                                Box(
                                    Modifier
                                        .background(if (active) c.accent else c.surface, RoundedCornerShape(IronLogRadius.full.dp))
                                        .border(1.dp, if (active) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                        .clickable { saveRules(rules.copy(rpeTarget = rpe, rirTarget = maxOf(0, 10 - rpe))) }
                                        .heightIn(min = 48.dp).wrapContentHeight()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) { Text("RPE $rpe", color = if (active) c.textOnAccent else c.muted, fontSize = IronLogType.meta.fontSize.sp) }
                            }
                        }
                    }

                    Text("Active workouts use these as suggested targets only. Logged sets are never rewritten.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    }
                    }
                }
            }
        }

        if (activeDay != null) {
            item {
                val dayId = activeDay.id
                var dayMenuExpanded by remember(dayId) { mutableStateOf(false) }
                var dayAppearanceExpanded by rememberSaveable(dayId) { mutableStateOf(false) }
                var showCopyDayPicker by remember(dayId) { mutableStateOf(false) }
                var showAiReviewSheet by remember(dayId) { mutableStateOf(false) }
                var aiReviewText by remember(dayId) { mutableStateOf<String?>(null) }
                var aiReviewLoading by remember(dayId) { mutableStateOf(false) }
                var showDeloadConfirm by remember(dayId) { mutableStateOf(false) }
                var deloadCreating by remember(dayId) { mutableStateOf(false) }
                Column(verticalArrangement = appSpacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (editingDayId == activeDay.id) {
                            OutlinedTextField(
                                value = dayNameInput,
                                onValueChange = { dayNameInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text("Day name") },
                            )
                            Spacer(Modifier.width(appGapDp(6.dp)))
                            Button(onClick = {
                                if (dayNameInput.isNotBlank()) vm.renameDay(activeDay.id, dayNameInput.trim())
                                editingDayId = null
                            }, colors = ButtonDefaults.buttonColors(containerColor = c.accent)) { Text("Save", color = c.textOnAccent) }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Text(activeDay.name, color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.section.fontSize.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Spacer(Modifier.width(appGapDp(4.dp)))
                                Box {
                                    IconButton(onClick = { dayMenuExpanded = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = c.muted)
                                    }
                    IronLogDropdownMenu(dayMenuExpanded, onDismissRequest = { dayMenuExpanded = false }) {
                                        DropdownMenuItem(text = { Text("Rename Day", color = c.text) }, onClick = { dayMenuExpanded = false; dayNameInput = activeDay.name; editingDayId = activeDay.id })
                                        DropdownMenuItem(text = { Text("Change day color", color = c.text) }, onClick = {
                                            dayMenuExpanded = false; dayAppearanceExpanded = !dayAppearanceExpanded
                                        })
                                        DropdownMenuItem(text = { Text("Copy Day to…", color = c.text) }, onClick = { dayMenuExpanded = false; showCopyDayPicker = true })
                                        DropdownMenuItem(text = { Text("Delete Day", color = c.danger) }, onClick = {
                                            dayMenuExpanded = false
                                            vm.removeDay(activeDay.id)
                                            if (editDayIdx >= plan.days.size - 1) editDayIdx = maxOf(0, plan.days.size - 2)
                                        })
                                        if (cloudConfigured) {
                                            DropdownMenuItem(
                                                text = { Text("Review with Cloud AI", color = c.accent) },
                                                onClick = {
                                                    dayMenuExpanded = false
                                                    aiReviewText = null
                                                    showAiReviewSheet = true
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                                text = { Text(if (deloadCreating) "Creating Deload Day…" else "Generate Deload Day", color = c.accent) },
                                                enabled = !deloadCreating,
                                                onClick = {
                                                    dayMenuExpanded = false
                                                    showDeloadConfirm = true
                                                }
                                            )
                                    }
                                }
                            }
                            if (showCopyDayPicker) {
                                val otherDays = plan.days.filter { it.id != activeDay.id }
                                AlertDialog(
                                    onDismissRequest = { showCopyDayPicker = false },
                                    title = { Text("Copy Day to…", color = c.text) },
                                    text = {
                                        if (otherDays.isEmpty()) {
                                            Text("No other days available.", color = c.muted)
                                        } else {
                                            Column {
                                                otherDays.forEach { targetDay ->
                                                    Text(
                                                        text = targetDay.name,
                                                        color = c.text,
                                                        fontSize = IronLogType.body.fontSize.sp,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable {
                                                                vm.copyDay(activeDay.id, targetDay.id)
                                                                showCopyDayPicker = false
                                                            }
                                                            .padding(vertical = 12.dp)
                                                    )
                                                    HorizontalDivider(color = c.cardBorder.copy(alpha = 0.5f))
                                                }
                                            }
                                        }
                                    },
                                    confirmButton = {},
                                    dismissButton = {
                                        TextButton(onClick = { showCopyDayPicker = false }) {
                                            Text("Cancel", color = c.muted)
                                        }
                                    },
                                    containerColor = c.surface,
                                )
                            }
                            Button(
                                onClick = { onStartWorkout(activeDay.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                                shape = RoundedCornerShape(IronLogRadius.full.dp)
                            ) { Text("START", color = c.textOnAccent, fontWeight = FontWeight.SemiBold) }
                        }
                    }

                    InlineDisclosure(expanded = dayAppearanceExpanded) {
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                        DAY_COLORS.forEach { hex ->
                            val swatch = runCatching { Color(hex.toColorInt()) }.getOrDefault(c.accent)
                            val selected = activeDay.color.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .selectable(selected = selected, role = Role.RadioButton,
                                        onClick = { vm.updateDayColor(activeDay.id, hex) })
                                    .semantics { contentDescription = "${when (hex) {
                                        "#FF4500" -> "Forge orange"
                                        "#0080FF" -> "Blue"
                                        "#00C170" -> "Green"
                                        "#A020F0" -> "Purple"
                                        "#FFD700" -> "Gold"
                                        "#FF6B35" -> "Coral"
                                        else -> "Cyan"
                                    }} day color" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) c.text else c.cardBorder,
                                            shape = CircleShape,
                                        )
                                ) {
                                    if (selected) Icon(Icons.Outlined.Check, contentDescription = null,
                                        tint = if (swatch.luminance() > 0.5f) Color.Black else Color.White,
                                        modifier = Modifier.size(18.dp).align(Alignment.Center))
                                }
                            }
                        }
                    }
                    }
                    OutlinedButton(onClick = { pickerDayId = activeDay.id }, enabled = !reordering,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add exercise")
                    }
                }

                @OptIn(ExperimentalMaterial3Api::class)
                if (showAiReviewSheet) {
                    LaunchedEffect(showAiReviewSheet) {
                        if (aiReviewText != null) return@LaunchedEffect
                        aiReviewLoading = true
                        aiReviewText = CloudAiEngine.askDayEvaluation(
                            baseUrl       = cloudSettings.cloudAiBaseUrl,
                            apiKey        = cloudApiKey,
                            modelName     = cloudSettings.cloudAiModelName,
                            apiFormat     = cloudSettings.cloudAiApiFormat,
                            dayName       = activeDay.name,
                            exerciseNames = activeDay.exercises.map { it.name },
                            goalMode      = cloudSettings.goalMode,
                        )
                        aiReviewLoading = false
                    }

                    ModalBottomSheet(
                        onDismissRequest = { showAiReviewSheet = false },
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                        containerColor = c.card,
                    ) {
                        Column(
                            Modifier.fillMaxWidth().appPadding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = appSpacedBy(12.dp),
                        ) {
                            Text(
                                "Cloud AI review",
                                color = c.accent,
                                fontSize = IronLogType.eyebrow.fontSize.sp,
                                fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                                letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
                            )
                            Text(activeDay.name, color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.section.fontSize.sp)
                            Text(
                                activeDay.exercises.joinToString(" · ") { it.name },
                                color = c.muted,
                                fontSize = IronLogType.meta.fontSize.sp,
                            )
                            if (aiReviewLoading) {
                                Column(Modifier.shimmer(), verticalArrangement = appSpacedBy(6.dp)) {
                                    repeat(3) { idx ->
                                        Box(
                                            Modifier
                                                .fillMaxWidth(if (idx == 2) 0.6f else 1f)
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(c.faint)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    aiReviewText ?: "No evaluation available.",
                                    color = c.text,
                                    fontSize = IronLogType.body.fontSize.sp,
                                    lineHeight = IronLogType.body.lineHeight.sp,
                                )
                                Row(
                                    Modifier
                                        .clickable {
                                            aiReviewText = null
                                            aiReviewLoading = true
                                            scope.launch {
                                                aiReviewText = CloudAiEngine.askDayEvaluation(
                                                    baseUrl       = cloudSettings.cloudAiBaseUrl,
                                                    apiKey        = cloudApiKey,
                                                    modelName     = cloudSettings.cloudAiModelName,
                                                    apiFormat     = cloudSettings.cloudAiApiFormat,
                                                    dayName       = activeDay.name,
                                                    exerciseNames = activeDay.exercises.map { it.name },
                                                    goalMode      = cloudSettings.goalMode,
                                                )
                                                aiReviewLoading = false
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = appSpacedBy(4.dp),
                                ) {
                                    Icon(Icons.Outlined.Refresh, null, tint = c.muted, modifier = Modifier.size(12.dp))
                                    Text("Regenerate", color = c.muted, fontSize = IronLogType.micro.fontSize.sp)
                                }
                            }
                            Spacer(Modifier.height(appGapDp(16.dp)))
                        }
                    }
                }

                if (showDeloadConfirm) {
                    AlertDialog(
                        onDismissRequest = { showDeloadConfirm = false },
                        title = { Text("Generate Deload Day", color = c.text) },
                        text = {
                            Text(
                                "This will create \"${activeDay.name} (Deload)\" with the same exercises at half the sets and a 60%-weight note.",
                                color = c.subtext,
                                fontSize = IronLogType.body.fontSize.sp,
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showDeloadConfirm = false
                                    if (!deloadCreating) {
                                        deloadCreating = true
                                        scope.launch {
                                            try {
                                                val newDayId = vm.addDayAndGetId(
                                                    planId = planId,
                                                    name   = "${activeDay.name} (Deload)",
                                                    color  = activeDay.color.ifBlank { "#555555" },
                                                )
                                                activeDay.exercises.forEach { ex ->
                                                    if (ex.exerciseId.isBlank()) return@forEach
                                                    vm.addExerciseToDayNow(
                                                        dayId      = newDayId,
                                                        exerciseId = ex.exerciseId,
                                                        meta       = PlanExerciseInput(
                                                            sets        = maxOf(1, ex.sets / 2),
                                                            reps        = ex.reps,
                                                            restSeconds = ex.restSeconds,
                                                            supersetGroup = ex.supersetGroup,
                                                            isWarmup    = ex.isWarmup,
                                                            notes       = listOf(ex.notes, "Deload: use 60% of working weight").filter { it.isNotBlank() }.joinToString(" · "),
                                                        ),
                                                    )
                                                }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                editorActionError = "Could not finish the deload day. Check the created day before generating another."
                                            } finally {
                                                deloadCreating = false
                                            }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                            ) {
                                Text("Generate", color = c.textOnAccent)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeloadConfirm = false }) {
                                Text("Cancel", color = c.muted)
                            }
                        },
                        containerColor = c.card,
                    )
                }
            }

            if (activeDay.exercises.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().appPadding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = appSpacedBy(8.dp)
                    ) {
                        Text("No exercises yet", color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.section.fontSize.sp)
                        Text("Tap Add exercise to start building your routine.", color = c.muted, fontSize = IronLogType.body.fontSize.sp)
                    }
                }
            }

            itemsIndexed(activeDay.exercises, key = { _, ex -> ex.id }) { index, ex ->
                val alternatives = remember(ex.id, allExercises) { buildAlternativesForPlanExercise(ex, allExercises) }
                ReorderableItem(reorderState, key = ex.id) { isDragging ->
                    PlanExerciseRow(
                        ex = ex,
                        alternatives = alternatives,
                        index = index,
                        isDragging = isDragging,
                        onRemove = { vm.removeExercise(ex.id) },
                        onSuperset = { group -> vm.updateExercise(ex.id, PlanExerciseInput(supersetGroup = group ?: "")) },
                        onSetsChange = { sets -> vm.updateExercise(ex.id, PlanExerciseInput(sets = sets)) },
                        onRepsChange = { reps -> vm.updateExercise(ex.id, PlanExerciseInput(reps = reps)) },
                        onRestChange = { rest -> vm.updateExercise(ex.id, PlanExerciseInput(restSeconds = rest)) },
                        onNotesChange = { notes -> vm.updateExercise(ex.id, PlanExerciseInput(notes = notes)) },
                        showNotes = planNotesVisible,
                        onSwapExercise = { alt -> vm.updateExercise(ex.id, PlanExerciseInput(exerciseId = alt.id)) },
                        canMoveUp = index > 0,
                        canMoveDown = index < activeDay.exercises.lastIndex,
                        isReordering = reordering,
                        onMoveUp = {
                            activeDay.exercises.getOrNull(index - 1)?.let { previous ->
                                scope.launch { moveExercise(ex.id, previous.id) }
                            }
                        },
                        onMoveDown = {
                            activeDay.exercises.getOrNull(index + 1)?.let { next ->
                                scope.launch { moveExercise(ex.id, next.id) }
                            }
                        },
                        modifier = Modifier.draggableHandle()
                    )
                }
            }

        }
    }

    pickerDayId?.let { selectedDayId ->
        val selectedDay = plan.days.firstOrNull { it.id == selectedDayId }
        if (selectedDay != null) {
            PlanExercisePickerSheet(
                dayName = selectedDay.name,
                exercises = allExercises,
                exerciseRepo = exerciseRepo,
                onRefreshCatalog = {
                    allExercises = withContext(Dispatchers.IO) { exerciseRepo.getExercisesSnapshot() }
                    editorActionError = null
                },
                onAdd = { exercise ->
                    vm.addExerciseToDayNow(
                        selectedDayId,
                        exercise.id,
                        PlanExerciseInput(exerciseId = exercise.id, sets = 3,
                            reps = if (inferTrackingType(exercise) == "weight_reps") "10" else "60",
                            restSeconds = 90),
                    )
                },
                onDismiss = { pickerDayId = null },
            )
        }
    }

    if (showNotesSettings) {
        ExerciseNotesSettingsDialog(
            title = "Plan notes",
            deleteLabel = "DELETE ALL NOTES IN THIS PLAN",
            deleteWarning = "This removes the plan description and every exercise note in ${plan.name}.",
            notesVisible = planNotesVisible,
            isDeleting = deletingPlanNotes,
            error = notesSettingsError,
            onNotesVisibleChange = { visible ->
                notesSettingsError = null
                scope.launch {
                    runCatching { settingsRepo.setPlanExerciseNotesVisible(visible) }
                        .onFailure { notesSettingsError = it.message ?: "Could not update note visibility." }
                }
            },
            onDeleteConfirmed = {
                if (!deletingPlanNotes) {
                    deletingPlanNotes = true
                    notesSettingsError = null
                    scope.launch {
                        runCatching { vm.clearPlanNotesNow(plan.id) }
                            .onSuccess { showNotesSettings = false }
                            .onFailure { notesSettingsError = it.message ?: "Could not delete the plan notes." }
                        deletingPlanNotes = false
                    }
                }
            },
            onDismiss = { if (!deletingPlanNotes) showNotesSettings = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanExerciseRow(
    ex: UiPlanExercise,
    alternatives: List<ExerciseAlternative>,
    index: Int,
    isDragging: Boolean,
    onRemove: () -> Unit,
    onSuperset: (String?) -> Unit,
    onSetsChange: (Int) -> Unit,
    onRepsChange: (String) -> Unit,
    onRestChange: (Int) -> Unit,
    onNotesChange: (String) -> Unit,
    showNotes: Boolean,
    onSwapExercise: (LegacyExerciseShape) -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    isReordering: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = useTheme()
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { SettingsRepository() }
    var setsInput by remember(ex.id, ex.sets) { mutableStateOf(ex.sets.toString()) }
    var repsInput by remember(ex.id, ex.reps) { mutableStateOf(ex.reps) }
    val repsInputError = planTargetInputError(repsInput, ex.trackingType)
    var restInput by remember(ex.id, ex.restSeconds) { mutableStateOf(ex.restSeconds.toString()) }
    var notesInput by remember(ex.id, ex.notes) { mutableStateOf(ex.notes) }
    var notesExpanded by rememberSaveable(ex.id) { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable(ex.id) { mutableStateOf(false) }
    var alternativesExpanded by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    // Per-exercise progression override (empty string = use plan default)
    var progressionOverride by remember(ex.id) { mutableStateOf("") }
    LaunchedEffect(ex.id) {
        progressionOverride = settingsRepo.getString(exerciseProgressionOverrideKey(ex.id)).orEmpty()
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = if (isDragging) c.surface else c.card),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isDragging) c.accent else c.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.appPadding(14.dp), verticalArrangement = appSpacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = appSpacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}. ${ex.name}", color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.body.fontSize.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (ex.supersetGroup.isNotBlank()) {
                            Box(
                                Modifier
                                    .background(c.accent.copy(alpha = 0.15f), RoundedCornerShape(IronLogRadius.full.dp))
                                    .border(1.dp, c.accent.copy(alpha = 0.4f), RoundedCornerShape(IronLogRadius.full.dp))
                                    .appPadding(horizontal = 6.dp, vertical = 2.dp),
                            ) { Text(ex.supersetGroup, color = c.accent, fontSize = IronLogType.eyebrow.fontSize.sp, fontWeight = FontWeight(700)) }
                        }
                    }
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${ex.name}", tint = c.muted)
                    }
            IronLogDropdownMenu(showMenu, onDismissRequest = { showMenu = false }) {
                        PlanExerciseMoveActions(
                            canMoveUp = canMoveUp,
                            canMoveDown = canMoveDown,
                            isSaving = isReordering,
                            onMoveUp = { showMenu = false; onMoveUp() },
                            onMoveDown = { showMenu = false; onMoveDown() },
                        )
                        DropdownMenuItem(text = { Text(if (alternativesExpanded) "Hide Alternatives" else "Replace Exercise", color = c.text) }, onClick = { showMenu = false; alternativesExpanded = !alternativesExpanded })
                        DropdownMenuItem(text = { Text("Remove", color = c.danger) }, onClick = { showMenu = false; onRemove() })
                    }
                }
                Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Menu, contentDescription = "Drag to reorder ${ex.name}", tint = c.faint, modifier = Modifier.size(22.dp))
                }
            }

            PlanTargetFields(
                sets = { fieldModifier ->
                    OutlinedTextField(
                        value = setsInput,
                        onValueChange = { setsInput = it; it.toIntOrNull()?.takeIf { v -> v > 0 }?.let(onSetsChange) },
                        label = { Text("Sets", fontSize = IronLogType.meta.fontSize.sp) },
                        textStyle = typographyTextStyle(TextStyle(fontSize = IronLogType.body.fontSize.sp, color = c.text)),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = fieldModifier,
                        singleLine = true,
                    )
                },
                reps = { fieldModifier ->
                    OutlinedTextField(
                        value = repsInput,
                        onValueChange = {
                            repsInput = it
                            if (planTargetInputError(it, ex.trackingType) == null) onRepsChange(it)
                        },
                        label = { Text(if (ex.trackingType.startsWith("duration")) "Seconds" else "Reps / range", fontSize = IronLogType.meta.fontSize.sp) },
                        textStyle = typographyTextStyle(TextStyle(fontSize = IronLogType.body.fontSize.sp, color = c.text)),
                        modifier = fieldModifier,
                        isError = repsInputError != null,
                        singleLine = true,
                    )
                },
                rest = { fieldModifier ->
                    OutlinedTextField(
                        value = restInput,
                        onValueChange = { restInput = it; it.toIntOrNull()?.takeIf { v -> v >= 0 }?.let(onRestChange) },
                        label = { Text("Rest s", fontSize = IronLogType.meta.fontSize.sp) },
                        textStyle = typographyTextStyle(TextStyle(fontSize = IronLogType.body.fontSize.sp, color = c.text)),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = fieldModifier,
                        singleLine = true,
                    )
                },
            )

            repsInputError?.let { error ->
                Text(error, color = c.danger, fontSize = IronLogType.meta.fontSize.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }

            TextButton(onClick = { advancedExpanded = !advancedExpanded },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics { stateDescription = if (advancedExpanded) "Expanded" else "Collapsed" },
                contentPadding = PaddingValues(0.dp)) {
                Text(if (progressionOverride.isBlank()) "Supersets & progression" else "Supersets & progression · Custom",
                    color = c.subtext, modifier = Modifier.weight(1f))
                Icon(if (advancedExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null, tint = c.muted)
            }
            InlineDisclosure(expanded = advancedExpanded) {
            Column(verticalArrangement = appSpacedBy(8.dp)) {
            Text("Superset group", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
            FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                listOf(null, "A", "B", "C").forEach { group ->
                    FilterChip(selected = (ex.supersetGroup.ifBlank { null }) == group,
                        onClick = { onSuperset(group) }, label = { Text(group ?: "None") },
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }

            // Per-exercise progression model override
            Text("Progression", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
            FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                listOf("" to "Use plan", "double_progression" to "Double", "linear" to "Linear", "percent_1rm" to "%1RM", "rpe_rir" to "RPE/RIR").forEach { (id, label) ->
                    val isActive = progressionOverride == id
                    Box(
                        Modifier
                            .background(if (isActive) c.accent.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(IronLogRadius.full.dp))
                            .border(1.dp, if (isActive) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                            .clickable {
                                progressionOverride = id
                                scope.launch { settingsRepo.setSetting(exerciseProgressionOverrideKey(ex.id), id) }
                            }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 9.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (isActive) c.accent else c.muted,
                            fontSize = 12.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            }
            }

            if (showNotes) {
                if (notesExpanded) {
                    OutlinedTextField(
                        value = notesInput,
                        onValueChange = { notesInput = it; onNotesChange(it) },
                        label = { Text("Note") },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        minLines = 2, maxLines = 5,
                    )
                    TextButton(onClick = { notesExpanded = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done editing note") }
                } else {
                    TextButton(onClick = { notesExpanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Outlined.NoteAlt, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (notesInput.isBlank()) "Add note" else notesInput, color = c.subtext,
                            fontSize = IronLogType.meta.fontSize.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                    }
                }
            }

            if (alternativesExpanded && alternatives.isNotEmpty()) {
                Spacer(Modifier.height(appGapDp(8.dp)))
                alternatives.take(8).forEach { alt ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSwapExercise(alt.exercise); alternativesExpanded = false }.padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(alt.exercise.name, color = c.text, fontSize = IronLogType.body.fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(alt.reason, color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    }
                }
            }
        }
    }
}

private data class ExerciseAlternative(val exercise: LegacyExerciseShape, val reason: String)

private fun buildAlternativesForPlanExercise(
    ex: UiPlanExercise,
    allExercises: List<LegacyExerciseShape>,
): List<ExerciseAlternative> {
    val current = allExercises.firstOrNull { it.id == ex.exerciseId } ?: return emptyList()
    val sameMuscle = allExercises
        .filter { it.id != current.id && it.primaryMuscle.equals(current.primaryMuscle, ignoreCase = true) }
        .take(3)
        .map { ExerciseAlternative(it, "Same Muscle") }
    val sameEquipment = allExercises
        .filter { it.id != current.id && it.equipment.equals(current.equipment, ignoreCase = true) }
        .take(3)
        .map { ExerciseAlternative(it, "Same Equipment") }
    val fallback = allExercises
        .filter { it.id != current.id && it.category.equals(current.category, ignoreCase = true) }
        .take(3)
        .map { ExerciseAlternative(it, "Fallback") }
    return (sameMuscle + sameEquipment + fallback)
        .distinctBy { it.exercise.id }
}

fun inferTrackingType(exercise: LegacyExerciseShape): String {
    val tracking = exercise.trackingType.trim()
    if (tracking.isNotBlank()) return tracking
    val signal = "${exercise.category.lowercase()} ${exercise.name.lowercase()} ${exercise.movementPattern.orEmpty().lowercase()}"
    return when {
        Regex("stretch|hold|plank|mobility|isometric").containsMatchIn(signal) -> "duration"
        Regex("treadmill|bike|erg|rower|run|walk|ski|carry|conditioning|cardio|distance|locomotion").containsMatchIn(signal) -> "duration_distance"
        else -> "weight_reps"
    }
}

fun buildPlanExerciseFromLibrary(exercise: LegacyExerciseShape, previous: UiPlanExercise? = null): UiPlanExercise {
    val trackingType = inferTrackingType(exercise)
    return UiPlanExercise(
        id = previous?.id ?: exercise.id,
        exerciseId = exercise.id,
        name = exercise.name,
        sets = previous?.sets ?: 3,
        reps = previous?.reps ?: if (trackingType == "weight_reps") "10" else "60",
        restSeconds = previous?.restSeconds ?: 90,
        supersetGroup = previous?.supersetGroup ?: "",
        isWarmup = previous?.isWarmup ?: false,
        notes = previous?.notes ?: "",
    )
}


