package com.ironlog.app.ui.screens.workout

import androidx.core.net.toUri
import androidx.compose.runtime.mutableDoubleStateOf
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import com.ironlog.app.ui.theme.Text
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.data.model.SetInput
import com.ironlog.app.domain.intelligence.ResolvedProgressionPolicy
import com.ironlog.app.ui.components.IronLogDropdownMenu
import com.ironlog.app.ui.components.SetRow
import com.ironlog.app.ui.components.NextSessionNoteControl
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.state.LoggedSet
import com.ironlog.app.domain.training.PreviousPerformanceScope
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.state.PendingWarmup
import com.ironlog.app.ui.state.WorkoutAction
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.util.formatWeightFromKg
import com.ironlog.app.util.convertUnitToKg
import com.ironlog.app.util.HapticsEngine
import com.ironlog.app.ui.screens.settings.GymProfileDto
import com.ironlog.app.ui.screens.settings.DEFAULT_PLATES
import kotlin.math.roundToInt

@Composable
internal fun ActiveExerciseCard(
    exIndex: Int,
    rowKey: String,
    selectedInput: GymInputField?,
    onInputFocus: (GymInputField) -> Unit,
    onInputBlur: (GymInputField) -> Unit,
    draftEffort: GymEffort,
    exercise: NormalizedSessionExercise,
    loggedSets: List<LoggedSet>,
    input: Pair<String, String>,
    listState: LazyListState,
    inputViewport: WorkoutInputViewport,
    inputStructuralKey: Any,
    preserveInputAnchor: Boolean,
    dispatch: (WorkoutAction) -> Unit,
    modifier: Modifier = Modifier,
    baseExercisesCount: Int = 0,
    onRemoveExercise: (() -> Unit)? = null,
    onLogSet: (String, String, String) -> Unit,
    weightUnit: String,
    effortTracking: String,
    hapticFeedback: Boolean,
    onSetRpeChanged: (setId: String, rpe: Double?) -> Unit,
    onSetRirChanged: (setId: String, rir: Int?) -> Unit,
    onSetTypeChanged: (setId: String, type: String) -> Unit,
    onSetValuesChanged: (setId: String, weight: Double?, reps: Double?) -> Unit,
    onSetNoteChanged: (setId: String, note: String?) -> Unit,
    onDeleteSet: (setId: String) -> Unit,
    pendingWarmups: List<PendingWarmup>,
    onLogWarmup: (PendingWarmup) -> Unit,
    onSwapRequest: () -> Unit,
    restSec: Int = 90,
    onEditRest: () -> Unit = {},
    ghost: com.ironlog.app.ui.state.GhostData? = null,
    exerciseNote: String = "",
    showExerciseNotes: Boolean = true,
    supersetGroup: String? = null,
    onSupersetChange: (String?) -> Unit = {},
    isDragging: Boolean = false,
    activeProfile: GymProfileDto? = null,
    settingsBarWeightKg: Double = 20.0,
    targetOverride: com.ironlog.app.ui.state.TargetOverride? = null,  // GAP-23
    progressionPolicy: ResolvedProgressionPolicy = ResolvedProgressionPolicy.conservativeDefault(),
    recentHistory: List<com.ironlog.app.ui.model.HistoryEntry> = emptyList(),
    bodyweightKg: Double? = null,
    currentPlanDayUid: String? = null,
    previousPerformanceScope: PreviousPerformanceScope = PreviousPerformanceScope.ANY_WORKOUT,
    restPreferencesReady: Boolean = true,
) {
    val c = useTheme()
    val context = LocalContext.current
    val loadFocus = remember(rowKey) { FocusRequester() }
    val quantityFocus = remember(rowKey) { FocusRequester() }
    LaunchedEffect(selectedInput) {
        when (selectedInput) {
            GymInputField.LOAD -> loadFocus.requestFocus()
            GymInputField.QUANTITY -> quantityFocus.requestFocus()
            null -> Unit
        }
    }
    var weight by remember(exIndex, input.first) { mutableStateOf(input.first) }
    val warmupPreferences by rememberWarmupPreferences()
    var reps by remember(exIndex, input.second) { mutableStateOf(input.second) }
    val workingSets = loggedSets.filterNot { it.type.equals("warmup", true) }
    LaunchedEffect(rowKey, ghost, workingSets.size) {
        val previous = ghost?.sets?.filterNot { it.type.equals("warmup", true) }?.getOrNull(workingSets.size)
        if (previous != null) {
            val before = com.ironlog.app.ui.state.WorkoutInput(input.first, input.second)
            val suggested = previousSetInput(before, workingSets.lastOrNull(), previous, exercise.trackingType, weightUnit)
            if (suggested != before) {
                weight = suggested.weight; reps = suggested.reps
                dispatch(WorkoutAction.SetInput(exIndex, suggested.weight, suggested.reps))
            }
        }
    }
    var nextSetType by remember(exIndex) { mutableStateOf("normal") }
    var setTypeMenu by remember { mutableStateOf(false) }
    var noteExpanded by rememberSaveable(rowKey) { mutableStateOf(false) }
    var localNote by remember(exerciseNote) { mutableStateOf(exerciseNote) }
    val cardElevation = if (isDragging) 8.dp else 0.dp
    
    var showPlateModal by remember { mutableStateOf(false) }
    var plateTarget by remember { mutableDoubleStateOf(0.0) }
    var showCopyModal by remember { mutableStateOf(false) }
    var showSupersetModal by remember { mutableStateOf(false) }
    var showProgressionDetails by remember { mutableStateOf(false) }
    // GAP-23: target override dialog state
    var showTargetOverrideDialog by remember { mutableStateOf(false) }
    var overrideSetsInput by remember(targetOverride) { mutableStateOf(targetOverride?.sets?.toString() ?: exercise.sets.toString()) }
    var overrideRepsInput by remember(targetOverride) { mutableStateOf(targetOverride?.range?.toString() ?: targetOverride?.reps?.toString() ?: exercise.repRange?.toString() ?: exercise.reps.toString()) }
    val supColor = when (supersetGroup) {
        "A" -> Color(0xFFFF7043)
        "B" -> Color(0xFF42A5F5)
        "C" -> Color(0xFF66BB6A)
        else -> c.accent
    }

    val plateText = remember(weight, weightUnit, activeProfile) {
        val w = convertUnitToKg(weight.toDoubleOrNull() ?: 0.0, weightUnit)
        val barWeight = activeProfile?.barWeightKg ?: settingsBarWeightKg
        if (w > barWeight && supportsPlateBreakdown(exercise)) getPlateText(w, barWeight, activeProfile, weightUnit = weightUnit) else null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        if (!supersetGroup.isNullOrBlank()) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(supColor),
            )
            Spacer(Modifier.width(appGapDp(6.dp)))
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = c.card),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (isDragging) c.accent.copy(alpha = 0.5f) else c.cardBorder),
            shape = RoundedCornerShape(IronLogRadius.lg.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = cardElevation),
            modifier = Modifier.weight(1f),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = appSpacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.DragHandle,
                    contentDescription = "Drag",
                    tint = c.muted,
                    modifier = modifier.size(20.dp).padding(end = 0.dp),
                )
                Spacer(Modifier.width(appGapDp(8.dp)))
                Column(
                    Modifier
                        .weight(1f)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = { showSupersetModal = true },
                        ),
                ) {
                    Text(
                        exercise.name,
                        color = c.text,
                        fontWeight = FontWeight(IronLogType.section.fontWeight),
                        fontSize = IronLogType.section.fontSize.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // GAP-23: show override badge or normal target
                    if (targetOverride != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(4.dp)) {
                            Text(
                                "${targetOverride.sets} × ${targetOverride.range ?: targetOverride.reps} · ${formatTrackingType(exercise.trackingType)}",
                                color = c.warning,
                                fontSize = IronLogType.meta.fontSize.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Box(
                                Modifier.clip(RoundedCornerShape(IronLogRadius.full.dp)).background(c.warning.copy(alpha = 0.15f)).appPadding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text("Custom", color = c.warning, fontSize = (IronLogType.meta.fontSize - 2).sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Text(
                    "${targetOverride?.sets ?: exercise.sets} × ${targetOverride?.range?.toString() ?: targetOverride?.reps?.toString() ?: exercise.repRange?.toString() ?: exercise.reps.toString()}${if (exercise.trackingType.startsWith("duration") || exercise.trackingType == "weight_duration") " s" else ""} · ${formatTrackingType(exercise.trackingType)}",
                            color = c.muted,
                            fontSize = IronLogType.meta.fontSize.sp,
                        )
                    }
                    if (!supersetGroup.isNullOrBlank()) {
                        Box(
                            Modifier
                                .appPadding(top = 4.dp)
                                .clip(RoundedCornerShape(IronLogRadius.full.dp))
                                .background(supColor.copy(alpha = 0.2f))
                                .border(1.dp, supColor, RoundedCornerShape(IronLogRadius.full.dp))
                                .appPadding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                "SUPERSET $supersetGroup",
                                color = supColor,
                                fontSize = IronLogType.micro.fontSize.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                            )
                        }
                    }
                }
                var showExerciseMenu by remember { mutableStateOf(false) }
                Box {
                    androidx.compose.material3.IconButton(onClick = { showExerciseMenu = true }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = "Menu", tint = c.muted)
                    }
                    IronLogDropdownMenu(showExerciseMenu, onDismissRequest = { showExerciseMenu = false }) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Swap Exercise", color = c.text) },
                            onClick = { showExerciseMenu = false; onSwapRequest() }
                        )
                        // GAP-23: Change target for this session
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Change target", color = c.text) },
                            onClick = {
                                showExerciseMenu = false
                                overrideSetsInput = targetOverride?.sets?.toString() ?: exercise.sets.toString()
                            overrideRepsInput = targetOverride?.range?.toString() ?: targetOverride?.reps?.toString() ?: exercise.repRange?.toString() ?: exercise.reps.toString()
                                showTargetOverrideDialog = true
                            }
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Watch on YouTube", color = c.text) },
                            onClick = {
                                showExerciseMenu = false
                                val query = Uri.encode(exercise.name)
                                val intent = Intent(Intent.ACTION_VIEW, "https://www.youtube.com/results?search_query=$query+exercise+tutorial".toUri())
                                context.startActivity(intent)
                            },
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Remove Exercise", color = c.danger) },
                            onClick = {
                                showExerciseMenu = false
                                onRemoveExercise?.invoke()
                                    ?: dispatch(WorkoutAction.RemoveExercise(exIndex, baseExercisesCount))
                            },
                        )
                    }
                }
            }
            loggedSets.forEachIndexed { setIndex, set ->
                SetRow(
                    set = set,
                    setIndex = setIndex,
                    exIndex = exIndex,
                    dispatch = { action ->
                        when (action) {
                            is WorkoutAction.DeleteSet -> onDeleteSet(set.id)
                            is WorkoutAction.SetRpe -> onSetRpeChanged(set.id, action.rpe)
                            is WorkoutAction.SetRir -> onSetRirChanged(set.id, action.rir)
                            is WorkoutAction.SetType -> onSetTypeChanged(set.id, action.type)
                            is WorkoutAction.SetNote -> onSetNoteChanged(set.id, action.note)
                            is WorkoutAction.UpdateSet -> onSetValuesChanged(set.id, action.weight, action.reps)
                            else -> dispatch(action)
                        }
                    },
                    effortTracking = effortTracking,
                    hapticFeedback = hapticFeedback,
                    weightUnit = weightUnit,
                    trackingType = exercise.trackingType,
                )
            }
            val supportsWarmups = exercise.trackingType == "weight_reps" && !exercise.isBodyweight
            if (supportsWarmups) {
                val hasWarmups = loggedSets.any { it.type == "warmup" }
                val displayTarget = weight.toDoubleOrNull()
                val topWorkingKg = displayTarget?.let { convertUnitToKg(it, weightUnit) }
                    ?: loggedSets.lastOrNull { it.type != "warmup" }?.weight
                    ?: 0.0
                val generatedResult = remember(topWorkingKg, activeProfile, settingsBarWeightKg, warmupPreferences.preset, exercise.equipment) { runCatching {
                    warmupPreferences.preset?.let { preset ->
                        val equipmentKind = com.ironlog.app.domain.training.WarmupPolicy.equipment(exercise.equipment)
                        val increment = when (equipmentKind) {
                            com.ironlog.app.domain.training.WarmupEquipment.DUMBBELL -> activeProfile?.dumbbellIncrementKg
                            com.ironlog.app.domain.training.WarmupEquipment.MACHINE -> activeProfile?.machineIncrementKg
                            else -> null
                        } ?: preset.incrementKg
                        com.ironlog.app.domain.training.WarmupPolicy.generate(topWorkingKg, preset.copy(incrementKg = increment),
                            equipmentKind,
                            activeProfile?.barWeightKg ?: settingsBarWeightKg, activeProfile?.plates ?: DEFAULT_PLATES)
                            .map { LoggedSet(weight = it.weightKg, reps = it.reps.toDouble(), type = "warmup", trackingType = "weight_reps") }
                    }.orEmpty()
                } }
                val generatedWarmups = com.ironlog.app.domain.training.WarmupPolicy.pendingTargets(
                    generatedResult.getOrDefault(emptyList()).map { com.ironlog.app.domain.training.WarmupTarget(it.weight, it.reps.roundToInt()) },
                    loggedSets.filter { it.type == "warmup" }.map { it.weight },
                ).map { LoggedSet(weight = it.weightKg, reps = it.reps.toDouble(), type = "warmup", trackingType = "weight_reps") }
                val targets = generatedWarmups.map { PendingWarmup(id = it.id, weightKg = it.weight, reps = it.reps.roundToInt()) }
                WarmupSection(
                    stateKey = rowKey, preset = warmupPreferences.preset, weightUnit = weightUnit,
                    generatedWarmups = targets, pendingWarmups = pendingWarmups,
                    hasLoggedSets = loggedSets.isNotEmpty(), loggedSetCount = loggedSets.size,
                    workingWeightKg = topWorkingKg,
                    errors = listOfNotNull(warmupPreferences.error, generatedResult.exceptionOrNull()?.let { "Warm-ups unavailable: ${it.message}" }),
                    onQueue = { dispatch(WorkoutAction.QueueWarmups(exIndex, targets)) },
                    onLog = onLogWarmup,
                    onSkip = { dispatch(WorkoutAction.SkipPendingWarmup(exIndex, it.id)) },
                    onDismiss = { dispatch(WorkoutAction.DismissPendingWarmups(exIndex)) },
                    initiallyEnabled = isHeavyCompoundExercise(exercise.name),
                )
            }
            Box {
                TextButton(onClick = { setTypeMenu = true }) { Text("Next set: ${nextSetType.replaceFirstChar(Char::uppercase)}") }
                IronLogDropdownMenu(setTypeMenu, onDismissRequest = { setTypeMenu = false }) {
                    listOf("normal", "warmup", "drop", "amrap", "failure").forEach { type ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(type.replaceFirstChar(Char::uppercase)) },
                            onClick = { nextSetType = type; setTypeMenu = false })
                    }
                }
            }
            val durationOnly = exercise.trackingType == "duration"
            val labels = workoutInputLabels(exercise.trackingType, exercise.isBodyweight, weightUnit)
            Row(horizontalArrangement = appSpacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!durationOnly) OutlinedTextField(
                    weight,
                    { weight = it; dispatch(WorkoutAction.SetInput(exIndex, weight = it)) },
                    label = { Text(labels.load, fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, showKeyboardOnFocus = false),
                    modifier = Modifier.weight(1f)
                        .focusRequester(loadFocus).onFocusChanged { if (it.isFocused) onInputFocus(GymInputField.LOAD) else onInputBlur(GymInputField.LOAD) }
                        .preserveWorkoutInputAnchor(listState, inputStructuralKey, inputViewport, preserveInputAnchor),
                )
                OutlinedTextField(
                    reps,
                    { reps = it; dispatch(WorkoutAction.SetInput(exIndex, reps = it)) },
                    label = { Text(labels.quantity, fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, showKeyboardOnFocus = false),
                    modifier = Modifier.weight(1f)
                        .focusRequester(quantityFocus).onFocusChanged { if (it.isFocused) onInputFocus(GymInputField.QUANTITY) else onInputBlur(GymInputField.QUANTITY) }
                        .preserveWorkoutInputAnchor(listState, inputStructuralKey, inputViewport, preserveInputAnchor),
                )
                Button(
                    onClick = {
                        if (hapticFeedback) HapticsEngine.mediumStrong(context)
                        onLogSet(if (durationOnly) "" else weight, reps, nextSetType)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                    enabled = restPreferencesReady,
                ) { Text("LOG", color = c.textOnAccent, fontWeight = FontWeight(IronLogType.button.fontWeight)) }
            }
            if (exercise.trackingType.startsWith("duration") || exercise.trackingType == "weight_duration") {
                DurationSetTimer(rowKey) { seconds -> reps = seconds; dispatch(WorkoutAction.SetInput(exIndex, reps = seconds)) }
            }
            if (draftEffort.rpe != null && (effortTracking.equals("RPE", true) || effortTracking.equals("both", true))) Text("Next set · RPE ${draftEffort.rpe}", color = c.subtext, fontSize = 12.sp)
            if (draftEffort.rir != null && (effortTracking.equals("RIR", true) || effortTracking.equals("both", true))) Text("Next set · RIR ${draftEffort.rir}", color = c.subtext, fontSize = 12.sp)
            if (plateText != null) {
                Text(
                    "PLATES: $plateText",
                    color = c.muted,
                    fontSize = IronLogType.meta.fontSize.sp,
                    modifier = Modifier.clickable { 
                        plateTarget = convertUnitToKg(weight.toDoubleOrNull() ?: 0.0, weightUnit)
                        showPlateModal = true 
                    }
                )
            }
            if (ghost != null && ghost.sets.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = appSpacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            "LAST SESSION:",
                            color = c.muted,
                            fontSize = IronLogType.micro.fontSize.sp,
                            fontWeight = FontWeight(IronLogType.micro.fontWeight),
                            letterSpacing = IronLogType.micro.letterSpacing.sp,
                        )
                        Text(
                            ghost.sets.take(3).joinToString("  ") { s ->
                                previousSetLabel(s.weight, s.reps, ghost.tracking, weightUnit)
                            },
                            color = c.muted,
                            fontSize = IronLogType.meta.fontSize.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { showCopyModal = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Copy", color = c.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
                // Progression suggestion: last session for the next step, recent sessions for the trend.
                val liftTrend = remember(recentHistory, exercise.exerciseId, exercise.name, bodyweightKg) {
                    com.ironlog.app.domain.intelligence.LiftTrendEngine.trend(recentHistory, exercise.exerciseId, exercise.name,
                        bodyweightKg = bodyweightKg)
                }
                val progressionStep = if (supportsPlateBreakdown(exercise)) {
                    com.ironlog.app.domain.intelligence.progressionBarbellStep(
                        ghost.sets.firstOrNull { !it.type.equals("warmup", true) }?.weight ?: 0.0,
                        activeProfile?.barWeightKg ?: settingsBarWeightKg,
                        activeProfile?.plates ?: DEFAULT_PLATES,
                    )
                } else null
                val suggestion = buildProgressionSuggestion(ghost, weightUnit, exercise.trackingType,
                    targetOverride?.sets ?: exercise.sets, targetOverride?.reps ?: exercise.reps, progressionStep,
                    progressionPolicy, targetOverride?.range ?: exercise.repRange, liftTrend)
                if (suggestion != null) {
                    Text(
                        suggestion,
                        color = c.subtext,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.appPadding(top = 2.dp),
                    )
                    Text(
                        "${progressionPolicy.label} · ${progressionPolicy.source.label}",
                        color = c.muted,
                        fontSize = 12.sp,
                    )
                    val modelReps = targetOverride?.reps ?: exercise.reps
                    val modelRir = progressionPolicy.rirTarget.toDouble()
                    val modelLoad = remember(liftTrend.estimate, modelReps, modelRir, progressionStep, weightUnit) {
                        liftTrend.estimate?.takeIf { modelReps > 0 }?.let { est ->
                            val step = progressionStep?.takeIf { it > 0.0 } ?: if (weightUnit.lowercase().startsWith("lb")) 5.0 / 2.20462262185 else 2.5
                            com.ironlog.app.domain.intelligence.StrengthTracker.suggestLoad(est.oneRmKg, modelReps, modelRir, step)
                        }
                    }
                    if (modelLoad != null) {
                        Text(
                            "Strength model: about ${formatWeightFromKg(modelLoad, weightUnit)} × $modelReps leaves ~${modelRir.toInt()} in reserve",
                            color = c.muted,
                            fontSize = 12.sp,
                        )
                    }
                    androidx.compose.material3.TextButton(onClick = { showProgressionDetails = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Why this suggestion?", fontSize = 12.sp)
                    }
                    if (showProgressionDetails) {
                        val advice = com.ironlog.app.domain.intelligence.ProgressionRecommendationEngine.recommend(
                            ghost.sets, exercise.trackingType, targetOverride?.sets ?: exercise.sets,
                            targetOverride?.reps ?: exercise.reps,
                            loadStepKg = progressionStep ?: if (weightUnit.lowercase().startsWith("lb")) 5.0 / 2.20462262185 else 2.5,
                            sourceDate = ghost.date,
                            policy = progressionPolicy,
                            repTarget = targetOverride?.range ?: exercise.repRange,
                            trend = liftTrend,
                        )
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showProgressionDetails = false }, containerColor = c.card,
                            title = { Text("Progression evidence") },
                            text = {
                                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = appSpacedBy(12.dp)) {
                                    Text(advice?.reason.orEmpty())
                                    Text("Evidence session: ${ghost.date?.let { com.ironlog.app.domain.gamification.parseHistoryLocalDate(it)?.toString() } ?: "last recorded session; date unavailable"}")
                                    Text("Effort recorded: ${advice?.effortRecordedSets ?: 0} of ${advice?.workingSets ?: 0} working sets.")
                                    if (progressionStep != null) Text(if (progressionStep > 0) "Smallest plate-pair increase: ${formatWeightFromKg(progressionStep, weightUnit)}." else "The current plate inventory cannot load a small increase; use rep progression or review the inventory.")
                                    else Text("Suggested increment assumes standard equipment. Check the available load before using it.")
                                    Text("Policy: ${progressionPolicy.label}.")
                                    Text("Policy source: ${progressionPolicy.source.label}. ${progressionPolicy.source.description}")
                                    val effortMargin = progressionPolicy.minimumEffortMargin.let { value ->
                                        if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
                                    }
                                    val loadCapPercent = (progressionPolicy.maximumLoadIncreaseRatio * 100).let { value ->
                                        if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
                                    }
                                    Text("Guardrails: at least $effortMargin reps in reserve (or RPE equivalent) across all working sets; one load increase is capped at $loadCapPercent%.")
                                    liftTrend.estimate?.let { est ->
                                        Text("Estimated 1RM: about ${formatWeightFromKg(est.oneRmKg, weightUnit)} (likely ${formatWeightFromKg(est.lowKg, weightUnit)}–${formatWeightFromKg(est.highKg, weightUnit)}), from ${est.observations} sessions with recorded effort.")
                                    }
                                    Text("Trend: ${liftTrend.reason}")
                                    Text(advice?.provenance.orEmpty(), fontSize = 12.sp, color = c.subtext)
                                }
                            },
                            confirmButton = { androidx.compose.material3.TextButton(enabled = advice != null && advice.action != com.ironlog.app.domain.intelligence.ProgressionAction.HOLD, onClick = {
                                advice?.let { next ->
                                    weight = com.ironlog.app.domain.training.PreviousPerformancePolicy.inputLoad(next.weightKg, weightUnit,
                                        com.ironlog.app.domain.training.TrainingSetPolicy.tracking(com.ironlog.app.ui.model.HistoryExercise(exerciseId = exercise.exerciseId, name = exercise.name, trackingType = exercise.trackingType)))
                                    reps = next.reps.toString()
                                    dispatch(WorkoutAction.SetInput(exIndex, weight, reps))
                                }
                                showProgressionDetails = false
                            }) { Text("Use suggestion") } },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { showProgressionDetails = false }) { Text("Done") } },
                        )
                    }
                }
            }
            if (showExerciseNotes) {
                ghost?.previousNote?.takeIf { it.isNotBlank() }?.let { previousNote ->
                    Text("Previous session note", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    Text(previousNote, color = c.text, fontSize = IronLogType.meta.fontSize.sp)
                }
                // Exercise note — tap to expand/add
                if (noteExpanded) {
                    OutlinedTextField(
                        value = localNote,
                        onValueChange = { localNote = it; dispatch(WorkoutAction.SetExerciseNote(exIndex, it)) },
                        label = { Text("Exercise note") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                    TextButton(onClick = { noteExpanded = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Done editing note")
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = appSpacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { noteExpanded = true }.padding(top = 2.dp),
                    ) {
                        Icon(Icons.Outlined.NoteAlt, contentDescription = null, tint = c.muted, modifier = Modifier.size(14.dp))
                        Text(
                            if (localNote.isBlank()) "Add note" else localNote,
                            color = c.muted,
                            fontSize = IronLogType.meta.fontSize.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                NextSessionNoteControl(exercise.exerciseId, localNote) {
                    localNote = it
                    dispatch(WorkoutAction.SetExerciseNote(exIndex, it))
                    noteExpanded = true
                }
            }
            if (ghost == null && previousPerformanceScope == PreviousPerformanceScope.SAME_PLAN_DAY) {
                Text(if (currentPlanDayUid.isNullOrBlank()) "Previous sets for this plan day require a planned workout."
                    else "No compatible previous sets for this plan day. Open Recent performance to view all workouts.",
                    color = c.subtext, fontSize = 12.sp)
            }
            RecentPerformanceControl(recentHistory, com.ironlog.app.ui.model.HistoryExercise(
                exerciseId = exercise.exerciseId, name = exercise.name, trackingType = exercise.trackingType,
                equipment = exercise.equipment, isBodyweight = exercise.isBodyweight,
            ), currentPlanDayUid, weightUnit, previousPerformanceScope,
                ghost?.sourceWorkoutId, ghost?.sourceExerciseRowId)
            // Rest timer display — tappable to override
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = appSpacedBy(4.dp),
                modifier = Modifier.heightIn(min = 48.dp).clickable { onEditRest() }.padding(top = 2.dp),
            ) {
                Icon(Icons.Outlined.Timer, contentDescription = null, tint = c.muted, modifier = Modifier.size(14.dp))
                Text(
                    "${restSec}s rest · tap to edit",
                    color = c.muted,
                    fontSize = IronLogType.meta.fontSize.sp,
                )
            }
        }
        }
    }

    if (showPlateModal) {
        PlateModal(
            targetKg = plateTarget,
            activeProfile = activeProfile,
            settingsBarWeightKg = settingsBarWeightKg,
            weightUnit = weightUnit,
            onClose = { showPlateModal = false }
        )
    }
    if (showCopyModal && ghost != null && ghost.sets.isNotEmpty()) {
        CopyPreviousModal(
            ghostSets = ghost.sets,
            tracking = ghost.tracking,
            weightUnit = weightUnit,
            onCopy = { ghostSet ->
                weight = com.ironlog.app.domain.training.PreviousPerformancePolicy.inputLoad(
                    ghostSet.weight, weightUnit, ghost.tracking)
                reps = ghostSet.reps.toString().removeSuffix(".0")
                dispatch(WorkoutAction.SetInput(exIndex, weight = weight, reps = reps))
                showCopyModal = false
            },
            onDismiss = { showCopyModal = false },
        )
    }
    if (showSupersetModal) {
        SupersetModal(
            selected = supersetGroup,
            onSelect = {
                onSupersetChange(it)
                showSupersetModal = false
            },
            onDismiss = { showSupersetModal = false },
        )
    }

    // GAP-23: Change target dialog
    if (showTargetOverrideDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTargetOverrideDialog = false },
            title = { Text("Change Target", color = c.text) },
            text = {
                Column(verticalArrangement = appSpacedBy(12.dp)) {
                    Text("Override sets × reps for this session only.", color = c.muted, fontSize = IronLogType.body.fontSize.sp)
                    Row(horizontalArrangement = appSpacedBy(12.dp)) {
                        OutlinedTextField(
                            value = overrideSetsInput,
                            onValueChange = { overrideSetsInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Sets", color = c.muted) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.cardBorder, focusedTextColor = c.text, unfocusedTextColor = c.text),
                        )
                        OutlinedTextField(
                            value = overrideRepsInput,
                            onValueChange = { overrideRepsInput = it.filter { ch -> ch.isDigit() || ch == '-' || ch == '–' } },
                            label = { Text(if (exercise.trackingType.startsWith("duration")) "Seconds" else "Reps / range", color = c.muted) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.cardBorder, focusedTextColor = c.text, unfocusedTextColor = c.text),
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val s = overrideSetsInput.toIntOrNull()?.coerceIn(1, 20) ?: return@TextButton
                    val repRange = com.ironlog.app.domain.training.RepTarget.forTracking(overrideRepsInput, exercise.trackingType)
                    val r = if (exercise.trackingType.startsWith("duration")) overrideRepsInput.toIntOrNull()?.takeIf { it in 1..36000 }
                        else repRange?.minimum
                    if (r == null) return@TextButton
                    dispatch(WorkoutAction.OverrideTarget(exIndex, s, r, repRange))
                    showTargetOverrideDialog = false
                }) {
                    Text("Apply", color = c.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showTargetOverrideDialog = false }) {
                    Text("Cancel", color = c.muted)
                }
            },
            containerColor = c.card,
        )
    }
}
