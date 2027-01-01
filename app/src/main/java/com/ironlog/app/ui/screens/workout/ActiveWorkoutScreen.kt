package com.ironlog.app.ui.screens.workout

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.shape.RoundedCornerShape
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.model.LegacyExerciseShape
import com.ironlog.app.data.model.CreateExerciseInput
import com.ironlog.app.data.repository.ExerciseRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.ProgressionPolicySnapshot
import com.ironlog.app.data.repository.ProgressionPolicyStore
import com.ironlog.app.data.repository.observePlanExerciseNotesVisible
import com.ironlog.app.data.repository.setPlanExerciseNotesVisible
import com.ironlog.app.domain.intelligence.CloudAiKeyStore
import com.ironlog.app.domain.intelligence.ResolvedProgressionPolicy
import com.ironlog.app.ui.viewmodel.AppDataViewModel
import com.ironlog.app.services.WorkoutForegroundService
import com.ironlog.app.services.WorkoutNotificationBridge
import com.ironlog.app.ui.components.IronLogDropdownMenu
import com.ironlog.app.ui.components.ExerciseNotesSettingsDialog
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.UiPlan
import com.ironlog.app.ui.model.UiPlanDay
import com.ironlog.app.ui.model.UiPlanExercise
import timber.log.Timber
import com.ironlog.app.ui.state.AddedExerciseEntry
import com.ironlog.app.domain.training.PreviousPerformanceContext
import com.ironlog.app.domain.training.PreviousPerformanceScope
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.domain.training.RestContext
import com.ironlog.app.domain.training.RestDurations
import com.ironlog.app.domain.training.RestPolicyResolver
import com.ironlog.app.data.repository.RestPreferencesRepository
import com.ironlog.app.ui.state.canonicalSetLoad
import com.ironlog.app.ui.state.WorkoutAction
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.PlansViewModel
import com.ironlog.app.util.formatWeightFromKg
import com.ironlog.app.util.HapticsEngine
import com.ironlog.app.util.calculatePlates
import com.ironlog.app.util.exerciseAliasExactlyMatchingQuery
import com.ironlog.app.util.exerciseAliasMatchingQuery
import com.ironlog.app.util.queryExerciseSearch
import com.ironlog.app.ui.screens.settings.GymProfileDto
import com.ironlog.app.ui.screens.settings.DEFAULT_PLATES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class WorkoutCompletionCelebration(
    val hasPrCelebration: Boolean = false,
    val hasStreak30Celebration: Boolean = false,
)

data class NormalizedSessionExercise(
    val name: String,
    val exerciseId: String,
    val sets: Int,
    val reps: Int,
    val trackingType: String,
    val isWarmup: Boolean,
    val equipment: String? = null,
    val isBodyweight: Boolean = false,
    val repRange: com.ironlog.app.domain.training.RepTarget? = null,
)

private data class PendingExerciseSwap(
    val exIndex: Int,
    val from: NormalizedSessionExercise,
    val to: LegacyExerciseShape,
)

internal fun shouldReconcileWorkoutForegroundService(
    currentWorkoutId: String?,
    timerStarted: Boolean,
    currentStartMs: Long?,
    durableWorkoutId: String?,
    durableStartMs: Long?,
): Boolean =
    timerStarted &&
        !currentWorkoutId.isNullOrBlank() &&
        currentWorkoutId == durableWorkoutId &&
        currentStartMs != null &&
        currentStartMs > 0L &&
        currentStartMs == durableStartMs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ActiveWorkoutScreen(
    dayId: String = "",
    startEmpty: Boolean = false,
    weightUnitOverride: String? = null,
    effortTrackingOverride: String? = null,
    hapticFeedbackOverride: Boolean? = null,
    onFinish: (() -> Unit)? = null,
    onMinimize: (() -> Unit)? = null,
    vm: ActiveWorkoutViewModel = viewModel(),
    plansVm: PlansViewModel = viewModel(),
) {
    val c = useTheme()
    val context = LocalContext.current
    val initialization by vm.initialization.collectAsStateWithLifecycle()
    val appVm: AppDataViewModel = viewModel()
    val appState by appVm.state.collectAsStateWithLifecycle()
    val appSettings = appState.settings
    val weightUnit = weightUnitOverride ?: appSettings.weightUnit
    val effortTracking = effortTrackingOverride ?: appSettings.effortTracking
    val hapticFeedback = hapticFeedbackOverride ?: appSettings.hapticFeedback
    val credentialRevision by CloudAiKeyStore.revision.collectAsStateWithLifecycle()
    val cloudApiKey = remember(credentialRevision, appSettings.cloudAiProviderPreset, appSettings.cloudAiBaseUrl) {
        CloudAiKeyStore.load(context, appSettings.cloudAiProviderPreset, appSettings.cloudAiBaseUrl)
    }
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settingsRepo = remember { SettingsRepository() }
    val planNotesVisible by remember(settingsRepo) {
        settingsRepo.observePlanExerciseNotesVisible()
    }.collectAsStateWithLifecycle(initialValue = true)
    val workoutDtoJson = remember { Json { ignoreUnknownKeys = true } }
    val state by vm.workoutState.collectAsStateWithLifecycle()
    val timerStarted by vm.timerStarted.collectAsStateWithLifecycle()
    val prBanner by vm.prBanner.collectAsStateWithLifecycle()
    val showCompletionSheet by vm.showCompletionSheet.collectAsStateWithLifecycle()
    val activeWorkoutId by vm.activeWorkoutIdSignal.collectAsStateWithLifecycle()
    val plans by plansVm.plans.collectAsStateWithLifecycle()
    val plansLoading by plansVm.loading.collectAsStateWithLifecycle()
    val savedWorkoutDetail by vm.savedWorkoutDetail.collectAsStateWithLifecycle()
    val restoredDayId = restoredWorkoutDayId(dayId, savedWorkoutDetail?.workout?.planDayUid, savedWorkoutDetail != null)
    val restoredOrderedIndices by vm.restoredOrderedIndices.collectAsStateWithLifecycle()
    val mutationError by vm.mutationError.collectAsStateWithLifecycle()
    val restControlPending by vm.restControlPending.collectAsStateWithLifecycle()
    var workoutStatusNotificationsAvailable by remember {
        mutableStateOf(WorkoutForegroundService.isWorkoutNotificationAvailable(context))
    }
    var restCompletionNotificationsAvailable by remember {
        mutableStateOf(WorkoutForegroundService.isRestCompletionNotificationAvailable(context))
    }
    val exerciseRepo = remember { ExerciseRepository(context.applicationContext) }
    var swapTargetIndex by remember { mutableStateOf<Int?>(null) }
    var swapQuery by remember { mutableStateOf("") }
    var isCreatingSwapExercise by remember { mutableStateOf(false) }
    var swapCreateError by remember { mutableStateOf<String?>(null) }
    var pendingExerciseSwap by remember { mutableStateOf<PendingExerciseSwap?>(null) }
    var showSaveToPlanPrompt by remember { mutableStateOf(false) }
    var pendingOnFinish by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingCelebration by remember { mutableStateOf<WorkoutCompletionCelebration?>(null) }
    var isFinalizingWorkout by remember { mutableStateOf(false) }
    var isSavingAddedExercises by remember { mutableStateOf(false) }
    var workoutActionError by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirmation by remember { mutableStateOf(false) }
    var discardingWorkout by remember { mutableStateOf(false) }
    var discardWorkoutError by remember { mutableStateOf<String?>(null) }
    var showCompletionConfetti by remember { mutableStateOf(false) }
    var confettiBurstId by remember { mutableIntStateOf(0) }
    var showNotesSettings by remember { mutableStateOf(false) }
    var deletingWorkoutNotes by remember { mutableStateOf(false) }
    var notesSettingsError by remember { mutableStateOf<String?>(null) }
    val planRepo = remember { com.ironlog.app.data.repository.PlanRepository() }
    val scope = rememberCoroutineScope()
    var exercisePool by remember { mutableStateOf<List<LegacyExerciseShape>>(emptyList()) }
    var splitExerciseName by remember { mutableStateOf<String?>(null) }
    var showAddExerciseSheet by remember { mutableStateOf(false) }
    var addExerciseQuery by remember { mutableStateOf("") }
    var restOverride by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var editingRestTarget by remember { mutableStateOf<com.ironlog.app.data.repository.RestEditorTarget?>(null) }
    var restOverrideInput by remember { mutableStateOf("") }
    var restPickerMinutes by remember { mutableIntStateOf(1) }
    var restPickerSeconds by remember { mutableIntStateOf(30) }
    var restEditingContext by remember { mutableStateOf(RestContext.WORKING) }
    var restEditingScope by remember { mutableStateOf(com.ironlog.app.data.repository.RestEditScope.SESSION) }
    var savingRestPolicy by remember { mutableStateOf(false) }
    var restPolicyError by remember { mutableStateOf<String?>(null) }
    var defaultRestNormalSec by remember { mutableIntStateOf(90) }
    var defaultRestHeavySec by remember { mutableIntStateOf(180) }
    var settingsBarWeightKg by remember { mutableDoubleStateOf(20.0) }
    var keepAwakeDuringWorkout by remember { mutableStateOf(true) }
    var activeGymProfile by remember { mutableStateOf<GymProfileDto?>(null) }
    // Reorder state — orderedIndices mirrors RN's orderedIndices pattern
    var orderedIndices by remember { mutableStateOf<List<Int>>(emptyList()) }
    val lazyListState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val footerMaximumHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.70f
    val nativeImeVisible = WindowInsets.isImeVisible
    var gymKeyboardTarget by remember { mutableStateOf<GymKeyboardTarget?>(null) }
    var keyboardPlateTarget by remember { mutableStateOf<Double?>(null) }
    var nextSetEffort by remember { mutableStateOf<Map<String, GymEffort>>(emptyMap()) }
    LaunchedEffect(nativeImeVisible) {
        if (nativeImeVisible && gymKeyboardTarget != null) gymKeyboardTarget = null
    }
    var scrollToNextSupersetIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(mutationError) {
        mutationError?.let {
            workoutActionError = it
            vm.clearMutationError()
        }
    }
    LaunchedEffect(scrollToNextSupersetIndex) {
        scrollToNextSupersetIndex?.let { pos ->
            try {
                lazyListState.animateScrollToItem(pos)
            } finally {
                if (scrollToNextSupersetIndex == pos) scrollToNextSupersetIndex = null
            }
        }
    }
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        orderedIndices = reorderExerciseKeys(orderedIndices, from.key, to.key)
    }

    // Resolve day and plan from plans VM using dayId
    val resolvedPair: Pair<UiPlanDay?, UiPlan?> = remember(restoredDayId, plans) {
        if (restoredDayId.isBlank()) {
            Pair(null, null)
        } else {
            var result: Pair<UiPlanDay?, UiPlan?> = Pair(null, null)
            for (plan in plans) {
                val day = plan.days.firstOrNull { it.id == restoredDayId }
                if (day != null) { result = Pair(day, plan); break }
            }
            result
        }
    }
    val resolvedDay = resolvedPair.first
    val resolvedPlan = resolvedPair.second
    val savedRowsNeedReview = needsSavedRowsReview(savedWorkoutDetail?.workout?.planDayUid,
        resolvedDay?.id, savedWorkoutDetail?.exercises?.size ?: 0, state.addedExercises.size, plansLoading)
    val progressionPolicyStore = remember(settingsRepo) { ProgressionPolicyStore(settingsRepo) }
    // Bodyweight refines the strength tracker's population prior (relative strength).
    val trackerBodyweightKg by produceState<Double?>(initialValue = null) {
        value = try {
            com.ironlog.app.data.repository.BodyMeasurementRepository().getCurrentBodyweightKg()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            null
        }
    }
    val progressionPlanExerciseIds = remember(resolvedDay) {
        resolvedDay?.exercises.orEmpty().map { it.id }.filter(String::isNotBlank).toSet()
    }
    val conservativeProgressionSnapshot = remember {
        val fallback = ResolvedProgressionPolicy.conservativeDefault()
        ProgressionPolicySnapshot(fallback = fallback, byPlanExerciseId = emptyMap())
    }
    val progressionPolicySnapshot by produceState(
        initialValue = conservativeProgressionSnapshot,
        resolvedPlan?.id,
        progressionPlanExerciseIds,
        appSettings.progressionStyle,
    ) {
        value = try {
            progressionPolicyStore.load(resolvedPlan?.id, progressionPlanExerciseIds)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.w(error, "Progression policy settings could not be loaded")
            conservativeProgressionSnapshot
        }
    }

    val baseExerciseEntries = remember(resolvedDay, state.removedBaseExerciseIndices, exercisePool) {
        (resolvedDay?.exercises.orEmpty()).mapIndexedNotNull { originalIndex, planEx ->
            if (originalIndex in state.removedBaseExerciseIndices) {
                null
            } else {
                val libraryExercise = exercisePool.firstOrNull { candidate ->
                    candidate.id == planEx.exerciseId || candidate.exerciseId == planEx.exerciseId ||
                        candidate.name.equals(planEx.name, ignoreCase = true)
                }
                originalIndex to normalizeSessionExercise(planEx, libraryExercise)
            }
        }
    }
    val baseOriginalIndices = remember(baseExerciseEntries) { baseExerciseEntries.map { it.first } }
    val baseExercises = remember(baseExerciseEntries) { baseExerciseEntries.map { it.second } }
    val addedAsNormalized = remember(state.addedExercises) {
        state.addedExercises.map { entry ->
            NormalizedSessionExercise(
                name = entry.name,
                exerciseId = entry.exerciseId,
                sets = entry.sets,
                reps = entry.reps,
                trackingType = entry.trackingType,
                isWarmup = false,
                equipment = entry.equipment,
                isBodyweight = TrainingSetPolicy.isBodyweight(entry.name, entry.equipment, entry.trackingType, explicit = false),
            )
        }
    }
    val exercises = remember(baseExercises, state.swappedExercises, addedAsNormalized) {
        (baseExercises + addedAsNormalized).mapIndexed { idx, base ->
            val sw = state.swappedExercises[idx] as? LegacyExerciseShape
            if (sw == null) base else base.copy(
                name = sw.name,
                exerciseId = sw.id.ifBlank { sw.exerciseId },
                trackingType = sw.trackingType.ifBlank { base.trackingType },
                repRange = base.repRange?.takeIf {
                    com.ironlog.app.domain.training.RepTarget.forTracking(it.toString(), sw.trackingType) != null
                },
                equipment = sw.equipment,
                isBodyweight = isBodyweightExercise(sw),
            )
        }
    }

    // Home card perimeter + workout island: planned working sets (per-session overrides win) vs logged working sets.
    val setProgress = remember(exercises, state.targetOverrides, state.setLog) {
        workoutSetProgress(
            plannedByIndex = exercises.mapIndexed { index, exercise ->
                index to if (exercise.isWarmup) 0 else (state.targetOverrides[index]?.sets?.takeIf { it > 0 } ?: exercise.sets)
            }.toMap(),
            loggedWorkingByIndex = state.setLog.mapValues { (_, sets) -> sets.count { it.type != "warmup" } },
        )
    }
    LaunchedEffect(setProgress, activeWorkoutId) {
        if (!activeWorkoutId.isNullOrBlank()) vm.publishSetProgress(setProgress)
    }

    val restPreferences = remember(settingsRepo) { RestPreferencesRepository(settingsRepo) }
    val restExerciseIds = remember(exercises) { exercises.map { it.exerciseId }.filter(String::isNotBlank).toSet() }
    val restBindings = exercises.indices.mapNotNull { index -> vm.exerciseRowUid(index)?.let { index to it } }.toMap()
    val restKeys = remember(restExerciseIds, progressionPlanExerciseIds, activeWorkoutId) {
        restPreferences.observationKeys(restExerciseIds, progressionPlanExerciseIds, activeWorkoutId)
    }
    val restSignals by remember(restKeys) { settingsRepo.observeStrings(restKeys) }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val restPolicies by produceState<RestPolicyUiSnapshot?>(null, restKeys, restSignals, restBindings) {
        value = null
        try {
            val session = activeWorkoutId?.takeIf(String::isNotBlank)?.let {
                if (restBindings.size == exercises.size) restPreferences.migrateLegacySession(it, restBindings)
                else restPreferences.readSession(it)
            }.orEmpty()
            val exerciseRules = restExerciseIds.associateWith { restPreferences.readExercise(it) }
            val planRules = progressionPlanExerciseIds.mapNotNull { uid -> restPreferences.readPlan(uid)?.let { uid to it } }.toMap()
            value = RestPolicyUiSnapshot(exerciseRules, planRules, session)
            restPolicyError = null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { restPolicyError = "Rest preferences could not load: ${error.message}" }
    }

    LaunchedEffect(dayId, startEmpty) {
        vm.initWorkout(dayId, startEmpty)
    }
    LaunchedEffect(timerStarted) {
        workoutStatusNotificationsAvailable = WorkoutForegroundService.isWorkoutNotificationAvailable(context)
        restCompletionNotificationsAvailable =
            WorkoutForegroundService.isRestCompletionNotificationAvailable(context)
    }
    // Sync orderedIndices from the ViewModel when a draft is restored after minimize/resume.
    LaunchedEffect(restoredOrderedIndices) {
        if (restoredOrderedIndices.isNotEmpty() && restoredOrderedIndices.size == exercises.size) {
            orderedIndices = restoredOrderedIndices
        }
    }
    LaunchedEffect(exercises, resolvedDay?.id, appSettings.previousPerformanceScope) {
        // Load ghost (last-session) data whenever the exercise list changes
        vm.loadPreviousPerformance(exercises.map { exercise ->
            val historyExercise = com.ironlog.app.ui.model.HistoryExercise(exerciseId = exercise.exerciseId,
                name = exercise.name, trackingType = exercise.trackingType,
                equipment = exercise.equipment, isBodyweight = exercise.isBodyweight)
            PreviousPerformanceContext(exercise.exerciseId, resolvedDay?.id,
                TrainingSetPolicy.tracking(historyExercise), exercise.equipment.orEmpty())
        }, PreviousPerformanceScope.fromStored(appSettings.previousPerformanceScope))
        when {
            // Initial setup: exercises just appeared for the first time.
            orderedIndices.isEmpty() && exercises.isNotEmpty() -> {
                orderedIndices = exercises.indices.toList()
            }
            // Exercise(s) added mid-workout: append the new index at the end.
            exercises.size > orderedIndices.size -> {
                val newIndices = (orderedIndices.size until exercises.size).toList()
                orderedIndices = orderedIndices + newIndices
            }
            // Removal is handled at the call site (onRemove lambda) to preserve order.
        }
    }
    // Keep VM in sync with the latest orderedIndices so persistDraft always saves them.
    LaunchedEffect(orderedIndices) {
        vm.updateOrderedIndices(orderedIndices)
    }
    // Rehydrate set log from DB only on first load or when NEW exercises are added/swapped.
    // Removals are handled exclusively by the reducer+dispatch path — re-running rehydrate
    // on removal races with the async DB delete and can re-insert stale workout exercise
    // bindings, making the exercise appear to "not delete".
    val hydrationGate = remember(vm) { com.ironlog.app.ui.state.WorkoutHydrationGate() }
    LaunchedEffect(activeWorkoutId, exercises.map { it.exerciseId }, savedRowsNeedReview, plansLoading) {
        if (savedRowsNeedReview || plansLoading) return@LaunchedEffect
        hydrationGate.reconcile(activeWorkoutId, exercises.map { it.exerciseId }) { ids ->
            vm.rehydrateSetLogFromDatabase(ids)
        }
    }
    LaunchedEffect(Unit) {
        exercisePool = runCatching { exerciseRepo.getExercisesSnapshot() }.getOrElse { emptyList() }
        keepAwakeDuringWorkout = settingsRepo.getBoolean("keep_screen_awake_active_workout", true)
        val rawSettings = settingsRepo.getString("ironlog_settings")
        runCatching {
            val json = org.json.JSONObject(rawSettings ?: "{}")
            defaultRestNormalSec = json.optInt("defaultRestSeconds", 90).coerceIn(15, 600)
            defaultRestHeavySec = json.optInt("defaultRestHeavySeconds", 180).coerceIn(30, 900)
            settingsBarWeightKg = json.optDouble("barWeightKg", 20.0).coerceIn(0.0, 100.0)
        }
        val raw = settingsRepo.getString("gym_profiles_json").orEmpty()
        val profiles = runCatching { workoutDtoJson.decodeFromString<List<GymProfileDto>>(raw) }.getOrDefault(emptyList())
        val activeId = settingsRepo.getString("active_gym_profile_id")
        activeGymProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
    }
    LaunchedEffect(activeWorkoutId) {
        val id = activeWorkoutId ?: return@LaunchedEffect
        val raw = settingsRepo.getString("active_workout_rest_override_$id").orEmpty()
        if (raw.isNotBlank()) {
            val restored = runCatching {
                val obj = org.json.JSONObject(raw)
                obj.keys().asSequence().mapNotNull { k ->
                    k.toIntOrNull()?.let { idx -> idx to obj.optInt(k, 0).coerceIn(15, 900) }
                }.toMap()
            }.getOrDefault(emptyMap())
            if (restored.isNotEmpty()) restOverride = restored
        }
    }
    LaunchedEffect(activeWorkoutId) {
        if (!activeWorkoutId.isNullOrBlank()) vm.syncRestFromPersistence()
    }
    val latestState by rememberUpdatedState(state)
    DisposableEffect(lifecycleOwner, activeWorkoutId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !activeWorkoutId.isNullOrBlank()) {
                vm.persistDraftBlocking(latestState)
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                workoutStatusNotificationsAvailable =
                    WorkoutForegroundService.isWorkoutNotificationAvailable(context)
                restCompletionNotificationsAvailable =
                    WorkoutForegroundService.isRestCompletionNotificationAvailable(context)
                vm.syncRestFromPersistence()
                vm.reconcileForegroundNotificationOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(activeWorkoutId) {
        val idForEffect = activeWorkoutId
        onDispose {
            if (!idForEffect.isNullOrBlank()) vm.persistDraftBlocking(latestState)
        }
    }
    LaunchedEffect(activeWorkoutId) {
        val sessionId = activeWorkoutId ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            com.ironlog.app.services.WorkoutNotificationActionInbox
                .signalsForSession(sessionId)
                .collect {
                    while (true) {
                        val action = withContext(Dispatchers.IO) {
                            com.ironlog.app.services.WorkoutNotificationActionInbox
                                .consumeForSession(sessionId)
                                .orEmpty()
                        }
                        if (action.isBlank()) break
                        when (action) {
                            com.ironlog.app.services.NotificationActionRouter.Actions.ADD_30S -> {
                                vm.dispatch(WorkoutAction.Add30s)
                            }
                            com.ironlog.app.services.NotificationActionRouter.Actions.SKIP_REST -> {
                                vm.dispatch(WorkoutAction.SkipRest)
                            }
                            com.ironlog.app.services.NotificationActionRouter.Actions.REST_STATE_CHANGED -> {
                                vm.syncRestFromPersistence()
                            }
                            com.ironlog.app.services.NotificationActionRouter.Actions.FINISH_WORKOUT -> {
                                vm.finishWorkout()
                            }
                        }
                    }
                }
        }
    }
    BackHandler(enabled = true) {
        if (showCompletionSheet) vm.dismissCompletionSheet()
        else if (gymKeyboardTarget != null) { gymKeyboardTarget = null; focusManager.clearFocus() }
        else onMinimize?.invoke()
    }
    DisposableEffect(view, keepAwakeDuringWorkout) {
        val prev = view.keepScreenOn
        if (keepAwakeDuringWorkout) view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }

    if (initialization.loading || plansLoading || initialization.error != null) {
        Column(
            Modifier.fillMaxSize().navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (initialization.loading || plansLoading) {
                CircularProgressIndicator(color = c.accent)
                Text("Loading saved workout…", color = c.text, modifier = Modifier.padding(top = 12.dp))
            } else {
                Text(initialization.error.orEmpty(), color = c.text)
                Button(onClick = { vm.initWorkout(dayId, startEmpty) }, modifier = Modifier.padding(top = 12.dp)) { Text("Retry") }
            }
        }
        return
    }

    if (savedRowsNeedReview) {
        val detail = savedWorkoutDetail
        LazyColumn(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                TextButton(onClick = { onMinimize?.invoke() }) { Text("Back to Home") }
                Text(detail?.workout?.name?.ifBlank { "Saved workout" } ?: "Saved workout", color = c.text, fontSize = 24.sp)
                Text("${detail?.exercises?.size ?: 0} stored exercises · ${detail?.sets?.size ?: 0} saved sets", color = c.subtext)
                Text("Your original plan or session layout is unavailable. Review your saved exercises, notes and sets below. Return Home to manage this session.", color = c.subtext)
            }
            items(detail?.exercises.orEmpty(), key = { it.uid }) { row ->
                val snapshot = com.ironlog.app.data.history.HistoricalExerciseSnapshotCodec.decode(row.exerciseSnapshotJson)
                val library = exercisePool.firstOrNull { it.id == row.exerciseUid || it.exerciseId == row.exerciseUid }
                Surface(color = c.card, shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(snapshot?.name?.takeIf { it.isNotBlank() } ?: library?.name ?: "Stored exercise", color = c.text)
                        Text("${detail?.sets?.count { it.workoutExerciseUid == row.uid } ?: 0} saved sets", color = c.subtext)
                        if (row.notes.isNotBlank()) Text(row.notes, color = c.subtext)
                    }
                }
            }
        }
        return
    }

    val keyboardTarget = gymKeyboardTarget
    val keyboardExercise = keyboardTarget?.let { target -> exercises.getOrNull(target.index)?.takeIf { vm.sessionRowKey(target.index) == target.rowKey } }
    LaunchedEffect(keyboardTarget, keyboardExercise) {
        if (keyboardTarget != null && keyboardExercise == null) { gymKeyboardTarget = null; focusManager.clearFocus() }
    }
    keyboardPlateTarget?.let { target -> PlateModal(target, activeGymProfile, settingsBarWeightKg, weightUnit) { keyboardPlateTarget = null } }
    ActiveWorkoutViewport(
        bottomBar = {
            Column(Modifier.heightIn(max = footerMaximumHeight).verticalScroll(rememberScrollState())) {
            RestTimerPanel(
                restTimer = state.restTimer,
                modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                dispatch = vm::dispatch,
                controlsEnabled = !restControlPending,
                hapticFeedback = hapticFeedback,
                contextLabel = state.restTimer.triggerExIndex?.let { index ->
                    exercises.getOrNull(index)?.let { exercise ->
                        val last = state.setLog[index]?.lastOrNull()
                        if (last == null) exercise.name else {
                            val previous = recentSetLabel(com.ironlog.app.ui.model.HistoryExercise(
                                name = exercise.name, trackingType = exercise.trackingType,
                                equipment = exercise.equipment, isBodyweight = exercise.isBodyweight,
                            ), com.ironlog.app.ui.model.HistoryExerciseSet(weight = last.weight, reps = last.reps), weightUnit)
                            "${exercise.name} · ${if (last.type.equals("warmup", true)) "Warmup" else "Last set"} $previous"
                        }
                    }
                },
            )
            if (keyboardTarget != null && keyboardExercise != null) {
                val editor = state.inputs[keyboardTarget.index] ?: com.ironlog.app.ui.state.WorkoutInput()
                val labels = workoutInputLabels(keyboardExercise.trackingType, keyboardExercise.isBodyweight, weightUnit)
                IronLogGymKeyboard(
                    title = keyboardExercise.name, field = keyboardTarget.field, loadLabel = labels.load, quantityLabel = labels.quantity,
                    value = if (keyboardTarget.field == GymInputField.LOAD) editor.weight else editor.reps,
                    effortMode = effortTracking, effort = nextSetEffort[keyboardTarget.rowKey] ?: GymEffort(),
                    onValue = { value -> vm.dispatch(WorkoutAction.SetInput(keyboardTarget.index,
                        weight = value.takeIf { keyboardTarget.field == GymInputField.LOAD },
                        reps = value.takeIf { keyboardTarget.field == GymInputField.QUANTITY })) },
                    onEffort = { nextSetEffort = nextSetEffort + (keyboardTarget.rowKey to it) },
                    onNext = {
                        if (keyboardTarget.field == GymInputField.LOAD) gymKeyboardTarget = keyboardTarget.copy(field = GymInputField.QUANTITY)
                        else { gymKeyboardTarget = null; focusManager.clearFocus() }
                    },
                    onClose = { gymKeyboardTarget = null; focusManager.clearFocus() },
                    onPlateCalculator = if (supportsPlateBreakdown(keyboardExercise)) ({
                        keyboardPlateTarget = canonicalSetLoad(editor.weight.toDoubleOrNull() ?: 0.0, keyboardExercise.trackingType, weightUnit)
                    }) else null,
                )
            }
            }
        },
    ) { inputViewport ->
        // Rest controls have their own measured footer; retain ordinary end spacing.
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().padding(16.dp)
                .onGloballyPositioned(inputViewport::capture),
            verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp),
        ) {
            item(key = "workout_header") {
                Column(verticalArrangement = appSpacedBy(12.dp)) {
                if (timerStarted && (!workoutStatusNotificationsAvailable || !restCompletionNotificationsAvailable)) {
                    val bothUnavailable = !workoutStatusNotificationsAvailable && !restCompletionNotificationsAvailable
                    val warningCopy = when {
                        bothUnavailable -> "Workout shade controls and rest-complete alerts are off. Tap to review Android notifications."
                        !workoutStatusNotificationsAvailable -> "Workout shade controls are off. Rest-complete alerts remain separate. Tap to enable the workout channel."
                        else -> "Rest-complete alerts are off. Workout shade controls remain available. Tap to enable rest alerts."
                    }
                    Surface(
                        color = c.warning.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(IronLogRadius.md.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            val channelId = when {
                                bothUnavailable -> null
                                !workoutStatusNotificationsAvailable -> WorkoutForegroundService.CHANNEL_ID
                                else -> WorkoutNotificationBridge.REST_COMPLETE_CHANNEL_ID
                            }
                            context.startActivity(Intent(
                                if (channelId != null) {
                                    Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                                } else {
                                    Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                }
                            ).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                if (channelId != null) {
                                    putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                                }
                            })
                        },
                    ) {
                        Text(
                            warningCopy,
                            color = c.warning,
                            fontSize = IronLogType.meta.fontSize.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.appPadding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = c.card),
                    border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                    shape = RoundedCornerShape(IronLogRadius.xl.dp),
                ) {
                    Column(Modifier.fillMaxWidth().appPadding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = appSpacedBy(10.dp)) {
                        // ── Row 1: name + close/menu ──────────────────────────
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(Modifier.weight(1f).appPadding(end = 8.dp)) {
                                Text(
                                    resolvedDay?.name ?: savedWorkoutDetail?.workout?.name?.takeIf { it.isNotBlank() } ?: resolvedPlan?.name ?: "Workout",
                                    color = c.text,
                                    fontWeight = FontWeight(IronLogType.section.fontWeight),
                                    fontSize = IronLogType.section.fontSize.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${exercises.size} exercise${if (exercises.size == 1) "" else "s"}",
                                    color = c.muted,
                                    fontSize = IronLogType.meta.fontSize.sp,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                var showHeaderMenu by remember { mutableStateOf(false) }
                                Box {
                                    androidx.compose.material3.IconButton(onClick = { showHeaderMenu = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = c.muted)
                                    }
                                    IronLogDropdownMenu(showHeaderMenu, onDismissRequest = { showHeaderMenu = false }) {
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("Minimize", color = c.text) },
                                            onClick = { showHeaderMenu = false; onMinimize?.invoke() },
                                        )
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text("Exercise notes", color = c.text)
                                                    Text(
                                                        if (planNotesVisible) "Shown" else "Hidden",
                                                        color = c.muted,
                                                        fontSize = IronLogType.meta.fontSize.sp,
                                                    )
                                                }
                                            },
                                            onClick = {
                                                showHeaderMenu = false
                                                notesSettingsError = null
                                                showNotesSettings = true
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    Icons.Outlined.NoteAlt,
                                                    contentDescription = null,
                                                    tint = if (planNotesVisible) c.accent else c.muted,
                                                )
                                            },
                                        )
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("Discard Workout", color = c.danger) },
                                            onClick = {
                                                showHeaderMenu = false
                                                discardWorkoutError = null
                                                showDiscardConfirmation = true
                                            },
                                        )
                                    }
                                }
                                // FIXED: 12 — Duplicate FINISH button removed from header; only FINISH WORKOUT at bottom
                            }
                        }
                        // ── Row 2: timer + elapsed + minimize ─────────────────
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(8.dp)) {
                                if (timerStarted) {
                                    Box(Modifier.background(c.faint, RoundedCornerShape(IronLogRadius.full.dp))
                                        .appPadding(horizontal = 12.dp, vertical = 6.dp)) {
                                        ActiveWorkoutRollingTimerText(vm, c)
                                    }
                                    Text("elapsed", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                                } else {
                                    Text("Timer starts on first set", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                                }
                            }
                            if (onMinimize != null) {
                                TextButton(
                                    onClick = onMinimize,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Minimize", color = c.text, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                                }
                            }
                        }
                        // FIXED: 15 — Live volume comparison vs previous session
                        if (restPolicyError != null) Text(restPolicyError.orEmpty(), color = c.danger, fontSize = 12.sp)
                        Text("Previous performance", color = c.subtext, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = appSpacedBy(8.dp)) {
                            androidx.compose.material3.FilterChip(
                                selected = appSettings.previousPerformanceScope != "SAME_PLAN_DAY",
                                onClick = { appVm.mutateSettingsAsync { it.copy(previousPerformanceScope = "ANY_WORKOUT") } },
                                label = { Text("Any workout") })
                            androidx.compose.material3.FilterChip(
                                selected = appSettings.previousPerformanceScope == "SAME_PLAN_DAY",
                                enabled = resolvedDay != null,
                                onClick = { appVm.mutateSettingsAsync { it.copy(previousPerformanceScope = "SAME_PLAN_DAY") } },
                                label = { Text("This plan day") })
                        }
                        if (resolvedDay == null) Text("This plan day needs a planned workout. Any workout uses compatible previous sets.",
                            color = c.muted, fontSize = 12.sp)
                        val volume = activeVolumeForExercises(state.setLog, state.ghostData, exercises)
                        if (volume.totalKg > 0) {
                            val delta = volume.matchedCurrentKg - volume.matchedPreviousKg
                            val matched = if (volume.matchedSets == 1) "1 previous set" else "${volume.matchedSets} previous sets"
                            val comparison = when {
                                volume.matchedSets == 0 -> ""
                                kotlin.math.abs(delta) < 0.001 -> " · Matched $matched"
                                else -> " · ${if (delta > 0) "+" else ""}${formatWeightFromKg(delta, weightUnit)} vs $matched"
                            }
                            Text(
                                "Lifted ${formatWeightFromKg(volume.totalKg, weightUnit)}$comparison",
                                color = if (volume.matchedSets == 0 || delta >= 0) c.success else c.subtext,
                                fontSize = IronLogType.meta.fontSize.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
                }
            item {
                AnimatedVisibility(visible = prBanner != null, enter = fadeIn(), exit = fadeOut()) {
                    prBanner?.let { msg ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(c.gold.copy(alpha = 0.15f), RoundedCornerShape(IronLogRadius.lg.dp))
                                .border(1.dp, c.gold.copy(alpha = 0.4f), RoundedCornerShape(IronLogRadius.lg.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = appSpacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.EmojiEvents, contentDescription = null, tint = c.gold, modifier = Modifier.size(20.dp))
                            Text(
                                msg,
                                color = c.gold,
                                fontWeight = FontWeight(IronLogType.section.fontWeight),
                                fontSize = IronLogType.section.fontSize.sp,
                            )
                        }
                    }
                }
            }
            val displayIndices = if (orderedIndices.size == exercises.size) orderedIndices else exercises.indices.toList()
            items(displayIndices, key = { idx ->
                val ex = exercises.getOrNull(idx)
                if (ex != null) "${ex.exerciseId}::$idx" else idx.toString()
            }) { exIndex ->
                val ex = exercises.getOrNull(exIndex) ?: return@items
                val baseOriginalIndex = baseOriginalIndices.getOrNull(exIndex)
                val planExerciseId = baseOriginalIndex?.let { resolvedDay?.exercises?.getOrNull(it)?.id }
                val progressionPolicy = remember(progressionPolicySnapshot, planExerciseId, ex.name, appSettings.goalMode) {
                    com.ironlog.app.domain.intelligence.ProgressionPolicyResolver.goalAdjusted(
                        progressionPolicySnapshot.forPlanExercise(planExerciseId), appSettings.goalMode,
                        com.ironlog.app.domain.intelligence.isCompoundExercise(ex.name))
                }
                val ghost = state.ghostData[exIndex]
                val exerciseNote = state.exerciseNotes[exIndex].orEmpty()
                val supersetGroup = state.supersetGroups[exIndex]?.ifBlank { null }
                // Coordinated superset rest: only the last exercise in a group triggers the rest timer.
                // Mid-superset exercises pass restSec=0 so the timer stays quiet between exercises.
                val isLastInSuperset = if (supersetGroup.isNullOrBlank()) true else {
                    val groupIndices = displayIndices.filter { state.supersetGroups[it]?.ifBlank { null } == supersetGroup }
                    groupIndices.lastOrNull() == exIndex
                }
                val rowUid = vm.exerciseRowUid(exIndex)
                val sessionRule = restPolicies?.session?.get(rowUid) ?: RestDurations(working = restOverride[exIndex])
                val planRule = restPolicies?.plans?.get(planExerciseId) ?: RestPolicyResolver.legacyPlan(
                    baseOriginalIndex?.let { resolvedDay?.exercises?.getOrNull(it)?.restSeconds })
                val exerciseRule = restPolicies?.exercises?.get(ex.exerciseId) ?: RestDurations()
                fun restFor(type: String): Int = RestPolicyResolver.resolve(
                    RestPolicyResolver.context(type, !supersetGroup.isNullOrBlank(), isLastInSuperset),
                    sessionRule, planRule, exerciseRule, isHeavyCompoundExercise(ex.name),
                    defaultRestNormalSec, defaultRestHeavySec).seconds
                val effectiveRest = restFor("normal")
                ReorderableItem(reorderState, key = "${ex.exerciseId}::$exIndex") { isDragging ->
                    ActiveExerciseCard(
                        exIndex = exIndex,
                        rowKey = vm.sessionRowKey(exIndex),
                        selectedInput = keyboardTarget?.field?.takeIf { keyboardTarget.rowKey == vm.sessionRowKey(exIndex) },
                        onInputFocus = { softwareKeyboard?.hide(); gymKeyboardTarget = GymKeyboardTarget(vm.sessionRowKey(exIndex), exIndex, it) },
                        onInputBlur = { field ->
                            if (gymKeyboardTarget?.let { it.rowKey == vm.sessionRowKey(exIndex) && it.field == field } == true) gymKeyboardTarget = null
                        },
                        draftEffort = nextSetEffort[vm.sessionRowKey(exIndex)] ?: GymEffort(),
                        exercise = ex,
                        loggedSets = state.setLog[exIndex].orEmpty(),
                        input = state.inputs[exIndex]?.weight.orEmpty() to state.inputs[exIndex]?.reps.orEmpty(),
                        listState = lazyListState,
                        inputViewport = inputViewport,
                        inputStructuralKey = state.setLog[exIndex].orEmpty().map { it.id } to prBanner,
                        preserveInputAnchor = scrollToNextSupersetIndex == null,
                        dispatch = vm::dispatch,
                        baseExercisesCount = baseExercises.size,
                        onRemoveExercise = {
                            vm.removeExercise(
                                WorkoutAction.RemoveExercise(
                                    exIndex = exIndex,
                                    baseExercisesCount = baseExercises.size,
                                    removedBaseIndex = baseOriginalIndex,
                                )
                            ) { removedIndex ->
                                orderedIndices = orderedIndices.filter { it != removedIndex }
                                    .map { if (it > removedIndex) it - 1 else it }
                                restOverride = restOverride.filterKeys { it != removedIndex }
                                    .mapKeys { (key, _) -> if (key > removedIndex) key - 1 else key }
                            }
                        },
                        onLogSet = { weight, reps, type ->
                            vm.logSet(exIndex, ex.exerciseId, weight, reps, ex.trackingType, restFor(type), weightUnit, type,
                                com.ironlog.app.domain.training.RestLoggingPolicy(sessionRule, planRule, exerciseRule,
                                    isHeavyCompoundExercise(ex.name), defaultRestNormalSec, defaultRestHeavySec),
                                rpe = nextSetEffort[vm.sessionRowKey(exIndex)]?.rpe?.takeIf { (effortTracking.equals("RPE", true) || effortTracking.equals("both", true)) },
                                rir = nextSetEffort[vm.sessionRowKey(exIndex)]?.rir?.takeIf { (effortTracking.equals("RIR", true) || effortTracking.equals("both", true)) })
                            // GAP-01: superset auto-rotation — scroll to next exercise in group
                            if (!isLastInSuperset && !supersetGroup.isNullOrBlank()) {
                                val currentPosInDisplay = displayIndices.indexOf(exIndex)
                                val nextExIndex = displayIndices.drop(currentPosInDisplay + 1)
                                    .firstOrNull { state.supersetGroups[it]?.ifBlank { null } == supersetGroup }
                                if (nextExIndex != null) {
                                    val nextPosInDisplay = displayIndices.indexOf(nextExIndex)
                                    // +2 for: header card (item 0) + PR banner (item 1)
                                    scrollToNextSupersetIndex = nextPosInDisplay + 2
                                }
                            }
                        },
                        weightUnit = weightUnit,
                        effortTracking = effortTracking,
                        hapticFeedback = hapticFeedback,
                        onSetRpeChanged = { setId, rpe -> vm.persistSetRpe(exIndex, ex.exerciseId, setId, rpe) },
                        onSetRirChanged = { setId, rir -> vm.persistSetRir(exIndex, ex.exerciseId, setId, rir) },
                        onSetTypeChanged = { setId, type -> vm.persistSetType(exIndex, ex.exerciseId, setId, type) },
                        onSetValuesChanged = { setId, w, r -> vm.persistSetValues(exIndex, ex.exerciseId, setId, w, r, weightUnit) },
                        onSetNoteChanged = { setId, note -> vm.persistSetNote(exIndex, ex.exerciseId, setId, note) },
                        onDeleteSet = { setId -> vm.deleteSet(exIndex, ex.exerciseId, setId) },
                        pendingWarmups = state.pendingWarmups[exIndex].orEmpty(),
                        onLogWarmup = { pending -> if (restPolicies?.exercises?.containsKey(ex.exerciseId) == true && rowUid != null)
                            vm.logPendingWarmup(exIndex, ex.exerciseId, pending, restFor("warmup")) },
                        onSwapRequest = {
                            if (state.setLog[exIndex].orEmpty().isNotEmpty()) {
                                splitExerciseName = ex.name
                            } else {
                                swapTargetIndex = exIndex
                                swapQuery = ""
                            }
                        },
                        restSec = effectiveRest,
                        onEditRest = {
                            val workout = activeWorkoutId
                            if (workout != null && rowUid != null) {
                                editingRestTarget = com.ironlog.app.data.repository.RestEditorTarget(workout, rowUid, ex.exerciseId, planExerciseId)
                            }
                            restEditingContext = RestContext.WORKING
                            restEditingScope = com.ironlog.app.data.repository.RestEditScope.SESSION
                            restOverrideInput = effectiveRest.toString()
                            restPickerMinutes = (effectiveRest / 60).coerceIn(0, 60)
                            restPickerSeconds = effectiveRest % 60
                        },
                        ghost = ghost,
                        exerciseNote = exerciseNote,
                        showExerciseNotes = planNotesVisible,
                        supersetGroup = supersetGroup,
                        onSupersetChange = { group ->
                            vm.persistSuperset(exIndex, ex.exerciseId, group)
                        },
                        isDragging = isDragging,
                        modifier = Modifier.draggableHandle(),
                        activeProfile = activeGymProfile,
                        settingsBarWeightKg = settingsBarWeightKg,
                        targetOverride = state.targetOverrides[exIndex],
                        progressionPolicy = progressionPolicy,
                        recentHistory = appState.history,
                        bodyweightKg = trackerBodyweightKg,
                        currentPlanDayUid = resolvedDay?.id,
                        previousPerformanceScope = PreviousPerformanceScope.fromStored(appSettings.previousPerformanceScope),
                        restPreferencesReady = restPolicies?.exercises?.containsKey(ex.exerciseId) == true && rowUid != null,
                    )
                }
            }
            item {
                Button(
                    onClick = {
                        if (hapticFeedback) HapticsEngine.lightConfirm(context)
                        addExerciseQuery = ""
                        showAddExerciseSheet = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.card),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(IronLogRadius.lg.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                ) {
                    Text(
                        "+ Add exercise",
                        color = c.text,
                        letterSpacing = 0.sp,
                        fontWeight = FontWeight(IronLogType.button.fontWeight),
                        fontSize = IronLogType.meta.fontSize.sp,
                    )
                }
                Spacer(Modifier.height(appGapDp(12.dp)))
                val totalVolume = activeVolumeForExercises(state.setLog, emptyMap(), exercises).totalKg
                val comparison = plateVolumeComparison(totalVolume, weightUnit)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = c.card),
                    border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                    shape = RoundedCornerShape(IronLogRadius.lg.dp),
                ) {
                    Column(Modifier.appPadding(14.dp)) {
                        Text(
                            "Volume: ${formatWeightFromKg(totalVolume, weightUnit)}",
                            color = c.text,
                            fontWeight = FontWeight(IronLogType.section.fontWeight),
                            fontSize = IronLogType.section.fontSize.sp,
                        )
                        Text(
                            comparison ?: if (totalVolume > 0) "Working sets only" else "No weighted volume yet",
                            color = c.muted,
                            fontSize = IronLogType.body.fontSize.sp,
                        )
                    }
                }
                Spacer(Modifier.height(appGapDp(16.dp)))
                Button(
                    onClick = {
                        if (hapticFeedback) HapticsEngine.lightConfirm(context)
                        vm.finishWorkout()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(IronLogRadius.lg.dp),
                ) {
                    Text(
                        "Finish workout",
                        letterSpacing = 0.sp,
                        color = c.textOnAccent,
                        fontWeight = FontWeight(IronLogType.button.fontWeight),
                        fontSize = IronLogType.section.fontSize.sp,
                    )
                }
                Spacer(Modifier.height(appGapDp(8.dp)))
            }
        }
    }

    if (showNotesSettings) {
        ExerciseNotesSettingsDialog(
            title = "Workout exercise notes",
            deleteLabel = "DELETE NOTES FROM THIS SESSION",
            deleteWarning = "This removes every exercise-level note from the active workout. The source plan is unchanged.",
            notesVisible = planNotesVisible,
            isDeleting = deletingWorkoutNotes,
            error = notesSettingsError,
            onNotesVisibleChange = { visible ->
                notesSettingsError = null
                scope.launch {
                    runCatching { settingsRepo.setPlanExerciseNotesVisible(visible) }
                        .onFailure { notesSettingsError = it.message ?: "Could not update note visibility." }
                }
            },
            onDeleteConfirmed = {
                if (!deletingWorkoutNotes) {
                    deletingWorkoutNotes = true
                    notesSettingsError = null
                    scope.launch {
                        runCatching { vm.clearExerciseNotesNow() }
                            .onSuccess { showNotesSettings = false }
                            .onFailure { notesSettingsError = it.message ?: "Could not delete the workout notes." }
                        deletingWorkoutNotes = false
                    }
                }
            },
            onDismiss = { if (!deletingWorkoutNotes) showNotesSettings = false },
        )
    }

    if (showCompletionSheet) {
        val elapsedSecondsForCompletion by vm.elapsedSeconds.collectAsStateWithLifecycle()
        WorkoutCompletionSheet(
            totalSets = state.setLog.values.sumOf { it.size },
            totalVolume = activeVolumeForExercises(state.setLog, emptyMap(), exercises).totalKg,
            durationSeconds = elapsedSecondsForCompletion,
            weightUnit = weightUnit,
            exerciseNames  = exercises.map { it.name },
            planDayName    = resolvedDay?.name ?: "Free Session",
            goalMode       = appSettings.goalMode,
            intelligenceMode = appSettings.intelligenceMode,
            cloudBaseUrl   = appSettings.cloudAiBaseUrl,
            cloudApiKey    = cloudApiKey,
            cloudModelName = appSettings.cloudAiModelName,
            cloudApiFormat = appSettings.cloudAiApiFormat,
            onComplete = { rating, notes ->
                if (hapticFeedback) HapticsEngine.success(context)
                isFinalizingWorkout = true
                val volume = activeVolumeForExercises(state.setLog, emptyMap(), exercises).totalKg
                val hasAddedExercises = state.addedExercises.isNotEmpty() && restoredDayId.isNotBlank()
                vm.completeWorkout(
                    rating = rating,
                    totalVolumeKg = volume,
                    notes = notes,
                    onError = { message ->
                        isFinalizingWorkout = false
                        workoutActionError = message
                    },
                ) { celebration ->
                    if (hasAddedExercises) {
                        pendingCelebration = celebration
                        pendingOnFinish = onFinish
                        showSaveToPlanPrompt = true
                        isFinalizingWorkout = false
                    } else {
                        isFinalizingWorkout = false
                        if (celebration.hasPrCelebration || celebration.hasStreak30Celebration) {
                            showCompletionConfetti = true
                            confettiBurstId++
                            scope.launch {
                                delay(1750)
                                showCompletionConfetti = false
                                onFinish?.invoke()
                            }
                        } else {
                            onFinish?.invoke()
                        }
                    }
                }
            },
            onDismiss = { vm.dismissCompletionSheet() },
        )
    }

    if (showSaveToPlanPrompt && state.addedExercises.isNotEmpty()) {
        val addedNames = state.addedExercises.joinToString(", ") { it.name }
        fun continueAfterSavePrompt() {
            val celebration = pendingCelebration
            pendingCelebration = null
            if (celebration?.hasPrCelebration == true || celebration?.hasStreak30Celebration == true) {
                showCompletionConfetti = true
                confettiBurstId++
                scope.launch {
                    delay(1750)
                    showCompletionConfetti = false
                    pendingOnFinish?.invoke()
                    pendingOnFinish = null
                }
            } else {
                pendingOnFinish?.invoke()
                pendingOnFinish = null
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                if (!isSavingAddedExercises) {
                    showSaveToPlanPrompt = false
                    continueAfterSavePrompt()
                }
            },
            title = { Text("Save to Plan?", color = c.text) },
            text = {
                Text(
                    "You added exercises during this session ($addedNames). Add them to this plan day for next time?",
                    color = c.subtext,
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = !isSavingAddedExercises,
                    onClick = {
                        isSavingAddedExercises = true
                        scope.launch {
                            try {
                                buildAddedExercisePlanInputs(state, baseExercises.size).forEach { input ->
                                    planRepo.addExerciseToPlanDay(restoredDayId, input)
                                }
                                showSaveToPlanPrompt = false
                                continueAfterSavePrompt()
                            } catch (error: Throwable) {
                                Timber.e(error, "Failed to save workout-added exercises to plan day %s", restoredDayId)
                                workoutActionError = "Your workout was saved, but the added exercises could not be added to the plan. You can retry or choose Not Now."
                            } finally {
                                isSavingAddedExercises = false
                            }
                        }
                    },
                ) { Text(if (isSavingAddedExercises) "SAVING…" else "SAVE TO PLAN", color = c.accent) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    enabled = !isSavingAddedExercises,
                    onClick = {
                        showSaveToPlanPrompt = false
                        continueAfterSavePrompt()
                    },
                ) {
                    Text("Not now", color = c.muted)
                }
            },
            containerColor = c.card,
        )
    }

    if (showDiscardConfirmation) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!discardingWorkout) showDiscardConfirmation = false },
            title = { Text("Discard this workout?") },
            text = { Text(discardWorkoutError ?: "This unfinished session will not be added to History. Your completed workouts and plan are kept.") },
            confirmButton = {
                androidx.compose.material3.TextButton(enabled = !discardingWorkout, onClick = {
                    discardingWorkout = true
                    discardWorkoutError = null
                    vm.discardWorkout(
                        onError = {
                            discardWorkoutError = it
                            discardingWorkout = false
                        },
                        onDone = {
                            showDiscardConfirmation = false
                            discardingWorkout = false
                            onFinish?.invoke()
                        },
                    )
                }) { Text(if (discardingWorkout) "Discarding…" else "Discard workout") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(enabled = !discardingWorkout,
                    onClick = { showDiscardConfirmation = false }) { Text("Keep workout") }
            },
        )
    }

    workoutActionError?.let { message ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { workoutActionError = null },
            title = { Text("Couldn’t finish that action", color = c.text) },
            text = { Text(message, color = c.subtext) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { workoutActionError = null }) {
                    Text("OK", color = c.accent)
                }
            },
            containerColor = c.card,
        )
    }

    if (showCompletionConfetti) {
        ConfettiOverlay(
            modifier = Modifier.fillMaxSize(),
            burstId = confettiBurstId,
            accent = c.accent,
        )
    }

    if (isFinalizingWorkout) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = c.bg.copy(alpha = 0.92f),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().appPadding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = c.accent)
                Spacer(Modifier.height(appGapDp(16.dp)))
                Text(
                    "Finalizing workout...",
                    color = c.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = IronLogType.section.fontSize.sp,
                )
                Spacer(Modifier.height(appGapDp(8.dp)))
                Text(
                    "Logging history and refreshing all insights.",
                    color = c.subtext,
                    textAlign = TextAlign.Center,
                    fontSize = IronLogType.body.fontSize.sp,
                )
            }
        }
    }

    val targetIndex = swapTargetIndex
    if (targetIndex != null) {
        val targetExercise = exercises.getOrNull(targetIndex)
        val trimmedSwapName = swapQuery.trim()
        val filtered = remember(exercisePool, trimmedSwapName) {
            queryExerciseSearch(exercisePool, trimmedSwapName).take(40)
        }
        val hasExactMatch = remember(exercisePool, trimmedSwapName) {
            exercisePool.any {
                it.name.equals(trimmedSwapName, ignoreCase = true) ||
                    exerciseAliasExactlyMatchingQuery(it, trimmedSwapName) != null
            }
        }
        val targetLibraryExercise = targetExercise?.let { target ->
            exercisePool.firstOrNull { it.id == target.exerciseId || it.exerciseId == target.exerciseId }
        }
        ModalBottomSheet(
            onDismissRequest = { if (!isCreatingSwapExercise) swapTargetIndex = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = c.card,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = appSpacedBy(10.dp)) {
                Text("Swap Exercise", color = c.text, fontWeight = FontWeight(IronLogType.title.fontWeight), fontSize = IronLogType.title.fontSize.sp)
                Text(targetExercise?.name ?: "", color = c.muted, fontSize = IronLogType.body.fontSize.sp)
                OutlinedTextField(
                    value = swapQuery,
                    onValueChange = { swapQuery = it },
                    label = { Text("Search exercise") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (trimmedSwapName.isNotBlank() && !hasExactMatch) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = c.accent.copy(alpha = 0.10f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth().clickable(
                            enabled = !isCreatingSwapExercise && state.setLog[targetIndex].orEmpty().isEmpty(),
                        ) {
                            isCreatingSwapExercise = true
                            swapCreateError = null
                            scope.launch {
                                runCatching {
                                    val created = exerciseRepo.createCustomExercise(
                                        CreateExerciseInput(
                                            name = trimmedSwapName,
                                            primaryMuscle = targetLibraryExercise?.primaryMuscle ?: "Other",
                                            equipment = targetLibraryExercise?.equipment ?: targetExercise?.equipment ?: "Other",
                                            category = targetLibraryExercise?.category ?: "strength",
                                            trackingType = targetExercise?.trackingType ?: "weight_reps",
                                            notes = "Created during an active-workout swap.",
                                        ),
                                    )
                                    val refreshed = exerciseRepo.getExercisesSnapshot()
                                    val custom = refreshed.first { it.id == created.uid || it.exerciseId == created.uid }
                                    exercisePool = refreshed
                                    if (targetExercise != null) {
                                        pendingExerciseSwap = PendingExerciseSwap(targetIndex, targetExercise, custom)
                                    }
                                }.onSuccess {
                                    swapTargetIndex = null
                                    swapQuery = ""
                                }.onFailure { error ->
                                    swapCreateError = error.message ?: "Could not create this exercise."
                                }
                                isCreatingSwapExercise = false
                            }
                        },
                    ) {
                        Column(Modifier.fillMaxWidth().appPadding(14.dp), verticalArrangement = appSpacedBy(4.dp)) {
                            Text(
                                if (isCreatingSwapExercise) "CREATING…" else "CREATE ‘$trimmedSwapName’",
                                color = c.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                            Text(
                                if (state.setLog[targetIndex].orEmpty().isNotEmpty())
                                    "Delete this exercise's logged sets before swapping."
                                else "Saved as a custom exercise using this movement's tracking profile.",
                                color = c.subtext,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
                swapCreateError?.let { Text(it, color = c.danger, fontSize = 12.sp) }
                LazyColumn(Modifier.fillMaxWidth().height(360.dp), verticalArrangement = appSpacedBy(6.dp)) {
                    if (filtered.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text("No exercises found", color = c.muted, fontSize = IronLogType.body.fontSize.sp)
                            }
                        }
                    }
                    itemsIndexed(filtered) { _, item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = c.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (targetExercise != null) {
                                    pendingExerciseSwap = PendingExerciseSwap(targetIndex, targetExercise, item)
                                }
                                swapTargetIndex = null
                            },
                        ) {
                            Column(Modifier.fillMaxWidth().appPadding(12.dp)) {
                                Text(item.name, color = c.text, fontWeight = FontWeight(IronLogType.section.fontWeight), fontSize = IronLogType.section.fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                exerciseAliasMatchingQuery(item, trimmedSwapName)?.let {
                                    Text("Also known as $it", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                                }
                                Text("${item.primaryMuscle ?: "Other"} · ${item.equipment}", color = c.muted, fontSize = IronLogType.meta.fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    pendingExerciseSwap?.let { pending ->
        val planTarget = baseOriginalIndices.getOrNull(pending.exIndex)
            ?.let { resolvedDay?.exercises?.getOrNull(it) }
            ?.takeIf { it.id.isNotBlank() && it.exerciseId.isNotBlank() }
            ?.let { com.ironlog.app.data.repository.PlanSwapTarget(it.id, it.exerciseId) }
        fun applySwap(updatePlan: Boolean) {
            pendingExerciseSwap = null
            vm.swapExercise(pending.exIndex, pending.from.exerciseId, pending.to, planTarget.takeIf { updatePlan }) { row ->
                nextSetEffort = nextSetEffort - row
                if (gymKeyboardTarget?.rowKey == row) {
                    gymKeyboardTarget = null
                    focusManager.clearFocus()
                }
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingExerciseSwap = null },
            containerColor = c.card,
            title = { Text("Swap exercise", color = c.text, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = appSpacedBy(8.dp)) {
                    Text("${pending.from.name} → ${pending.to.name}", color = c.text)
                    Text(if (planTarget == null) "Only this session will change."
                        else "Update your plan for future workouts too?", color = c.subtext)
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { applySwap(planTarget != null) }) {
                    Text(if (planTarget == null) "This session" else "Session + plan", color = c.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    if (planTarget == null) pendingExerciseSwap = null else applySwap(false)
                }) {
                    Text(if (planTarget == null) "Cancel" else "This session", color = c.text)
                }
            },
        )
    }

    val restTarget = editingRestTarget
    val restExIdx = restTarget?.let { target -> exercises.indices.firstOrNull { index ->
        val planId = baseOriginalIndices.getOrNull(index)?.let { resolvedDay?.exercises?.getOrNull(it)?.id }
        target.matches(activeWorkoutId, vm.exerciseRowUid(index), exercises[index].exerciseId, planId)
    } }
    val restEditorCurrent = restTarget != null && restExIdx != null &&
        (!restSignals.containsKey("active_workout_id") || restSignals["active_workout_id"] == restTarget.workoutUid)
    LaunchedEffect(restTarget, restEditorCurrent) {
        if (restTarget != null && !restEditorCurrent) {
            editingRestTarget = null
            restPolicyError = "This exercise or workout changed. Open its rest editor again."
        }
    }
    if (restExIdx != null && restEditorCurrent) {
        val presets = listOf(0, 30, 45, 60, 90, 120, 150, 180, 300)
        val secOptions = listOf(0, 15, 30, 45)
        val minState = rememberLazyListState(initialFirstVisibleItemIndex = restPickerMinutes)
        val secState = rememberLazyListState(initialFirstVisibleItemIndex = secOptions.indexOf(restPickerSeconds).coerceAtLeast(0))
        ModalBottomSheet(
            onDismissRequest = { if (!savingRestPolicy) editingRestTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = c.card,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).appPadding(16.dp), verticalArrangement = appSpacedBy(12.dp)) {
                Text(
                    "Rest Timer",
                    color = c.text,
                    fontWeight = FontWeight(IronLogType.title.fontWeight),
                    fontSize = IronLogType.title.fontSize.sp,
                )
                Text(
                    "Set future rest. The current countdown keeps its deadline; use +30s, pause or skip to change it.",
                    color = c.muted,
                    fontSize = IronLogType.meta.fontSize.sp,
                )
                FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                    var choosingContext by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { choosingContext = true }) { Text(restEditingContext.name.lowercase().replace('_', ' ')) }
                        IronLogDropdownMenu(choosingContext, onDismissRequest = { choosingContext = false }) {
                            RestContext.entries.forEach { type ->
                                androidx.compose.material3.DropdownMenuItem(text = { Text(type.name.lowercase().replace('_', ' ')) },
                                    onClick = {
                                        restEditingContext = type
                                        choosingContext = false
                                        val selected = exercises.getOrNull(restExIdx)
                                        val planId = baseOriginalIndices.getOrNull(restExIdx)?.let { resolvedDay?.exercises?.getOrNull(it)?.id }
                                        val seconds = RestPolicyResolver.resolve(type,
                                            restPolicies?.session?.get(vm.exerciseRowUid(restExIdx)) ?: RestDurations(),
                                            restPolicies?.plans?.get(planId) ?: RestPolicyResolver.legacyPlan(
                                                baseOriginalIndices.getOrNull(restExIdx)?.let { resolvedDay?.exercises?.getOrNull(it)?.restSeconds }),
                                            restPolicies?.exercises?.get(selected?.exerciseId) ?: RestDurations(),
                                            selected?.name?.let(::isHeavyCompoundExercise) ?: false,
                                            defaultRestNormalSec, defaultRestHeavySec).seconds
                                        restPickerMinutes = seconds / 60
                                        restPickerSeconds = seconds % 60
                                    })
                            }
                        }
                    }
                    var choosingScope by remember { mutableStateOf(false) }
                    Box {
                        TextButton(enabled = !savingRestPolicy, onClick = { choosingScope = true }) {
                            Text(when (restEditingScope) {
                                com.ironlog.app.data.repository.RestEditScope.SESSION -> "This session"
                                com.ironlog.app.data.repository.RestEditScope.EXERCISE -> "Remember for this exercise"
                                com.ironlog.app.data.repository.RestEditScope.PLAN -> "Plan exercise"
                            })
                        }
                        IronLogDropdownMenu(choosingScope, onDismissRequest = { choosingScope = false }) {
                            com.ironlog.app.data.repository.RestEditScope.entries.forEach { selectedScope ->
                                androidx.compose.material3.DropdownMenuItem(
                                    enabled = selectedScope != com.ironlog.app.data.repository.RestEditScope.PLAN || restTarget.planRowUid != null,
                                    text = { Text(when (selectedScope) {
                                        com.ironlog.app.data.repository.RestEditScope.SESSION -> "This session"
                                        com.ironlog.app.data.repository.RestEditScope.EXERCISE -> "Remember for this exercise"
                                        com.ironlog.app.data.repository.RestEditScope.PLAN -> "Plan exercise"
                                    }) },
                                    onClick = { restEditingScope = selectedScope; choosingScope = false })
                            }
                        }
                    }
                }
                Text(when (restEditingScope) {
                    com.ironlog.app.data.repository.RestEditScope.PLAN -> "Applies to this plan exercise in future sessions. Reset to inherited removes this context's explicit plan rule."
                    com.ironlog.app.data.repository.RestEditScope.EXERCISE -> "Saves this session and the exercise default. Explicit plan rules take precedence; choose Plan exercise → Reset to inherited to use the default."
                    else -> "Overrides this workout only. Reset to inherited uses the plan, exercise or app default."
                }, color = c.muted, fontSize = 12.sp)
                Text("Selected: ${restPickerMinutes}:${restPickerSeconds.toString().padStart(2, '0')}", color = c.text)
                if (restPolicyError != null) Text(restPolicyError.orEmpty(), color = c.danger)
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = appSpacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(presets) { _, sec ->
                        val isSelected = (restPickerMinutes * 60 + restPickerSeconds) == sec
                        Box(
                            Modifier
                                .background(
                                    if (isSelected) c.accent else c.surface,
                                    RoundedCornerShape(IronLogRadius.full.dp),
                                )
                                .border(1.dp, if (isSelected) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                                .clickable {
                                    restPickerMinutes = sec / 60
                                    restPickerSeconds = sec % 60
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${sec}s",
                                color = if (isSelected) c.textOnAccent else c.text,
                                fontSize = IronLogType.body.fontSize.sp,
                                fontWeight = FontWeight(IronLogType.button.fontWeight),
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = appSpacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("MIN", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                        androidx.compose.foundation.lazy.LazyColumn(
                            state = minState,
                            flingBehavior = rememberSnapFlingBehavior(minState),
                            modifier = Modifier.height(120.dp),
                            verticalArrangement = appSpacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            items(61) { m ->
                                val active = m == restPickerMinutes
                                Text(
                                    m.toString(),
                                    color = if (active) c.accent else c.subtext,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = if (active) IronLogType.title.fontSize.sp else IronLogType.section.fontSize.sp,
                                    modifier = Modifier.clickable { restPickerMinutes = m },
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("SEC", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                        androidx.compose.foundation.lazy.LazyColumn(
                            state = secState,
                            flingBehavior = rememberSnapFlingBehavior(secState),
                            modifier = Modifier.height(120.dp),
                            verticalArrangement = appSpacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            items(secOptions.size) { i ->
                                val value = secOptions[i]
                                val active = value == restPickerSeconds
                                Text(
                                    value.toString().padStart(2, '0'),
                                    color = if (active) c.accent else c.subtext,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = if (active) IronLogType.title.fontSize.sp else IronLogType.section.fontSize.sp,
                                    modifier = Modifier.clickable { restPickerSeconds = value },
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        val seconds = restPickerMinutes * 60 + restPickerSeconds
                        val planId = baseOriginalIndices.getOrNull(restExIdx)?.let { resolvedDay?.exercises?.getOrNull(it)?.id }
                        if (restTarget.matches(activeWorkoutId, vm.exerciseRowUid(restExIdx), exercises.getOrNull(restExIdx)?.exerciseId, planId)) scope.launch {
                            savingRestPolicy = true
                            try {
                                restPreferences.saveActiveSelection(restTarget, restEditingContext, seconds, restEditingScope,
                                    baseOriginalIndices.getOrNull(restExIdx)?.let { resolvedDay?.exercises?.getOrNull(it)?.restSeconds })
                                editingRestTarget = null
                                restPolicyError = null
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (error: Exception) { restPolicyError = "Rest policy was not saved: ${error.message}" }
                            finally { savingRestPolicy = false }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(IronLogRadius.lg.dp),
                    enabled = !savingRestPolicy && (restPickerMinutes * 60 + restPickerSeconds) in 0..3600,
                ) {
                    Text(if (savingRestPolicy) "SAVING…" else "APPLY", color = c.textOnAccent, fontWeight = FontWeight(IronLogType.button.fontWeight))
                }
                TextButton(enabled = !savingRestPolicy, onClick = {
                    val planId = baseOriginalIndices.getOrNull(restExIdx)?.let { resolvedDay?.exercises?.getOrNull(it)?.id }
                    if (restTarget.matches(activeWorkoutId, vm.exerciseRowUid(restExIdx), exercises.getOrNull(restExIdx)?.exerciseId, planId)) scope.launch {
                        savingRestPolicy = true
                        try {
                            restPreferences.saveActiveSelection(restTarget, restEditingContext, null, restEditingScope,
                                baseOriginalIndices.getOrNull(restExIdx)?.let { resolvedDay?.exercises?.getOrNull(it)?.restSeconds })
                            editingRestTarget = null
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) { restPolicyError = "Rest policy was not reset: ${error.message}" }
                        finally { savingRestPolicy = false }
                    }
                }) { Text("Reset to inherited") }
            }
        }
    }

    splitExerciseName?.let { name ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { splitExerciseName = null },
            containerColor = c.card,
            title = { Text("Switch exercise?", color = c.text) },
            text = { Text("Keep the sets you logged for $name and add another exercise for the remaining sets.", color = c.subtext) },
            confirmButton = {
                TextButton(onClick = {
                    splitExerciseName = null
                    addExerciseQuery = ""
                    showAddExerciseSheet = true
                }) { Text("Add exercise") }
            },
            dismissButton = { TextButton(onClick = { splitExerciseName = null }) { Text("Cancel") } },
        )
    }
    if (showAddExerciseSheet) {
        val filteredAdd = remember(exercisePool, addExerciseQuery) {
            queryExerciseSearch(exercisePool, addExerciseQuery).take(50)
        }
        ModalBottomSheet(
            onDismissRequest = { showAddExerciseSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = c.card,
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = appSpacedBy(10.dp)) {
                Text("Add exercise", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.title.fontSize.sp)
                Text("${exercises.size} exercises in session", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                OutlinedTextField(
                    value = addExerciseQuery,
                    onValueChange = { addExerciseQuery = it },
                    label = { Text("Search exercise") },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.fillMaxWidth().height(400.dp), verticalArrangement = appSpacedBy(6.dp)) {
                    itemsIndexed(filteredAdd) { _, item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = c.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier.fillMaxWidth().clickable {
                                val entry = AddedExerciseEntry(
                                    exerciseId = item.id.ifBlank { item.exerciseId },
                                    name = item.name,
                                    trackingType = item.trackingType.ifBlank { "weight_reps" },
                                    equipment = item.equipment,
                                )
                                vm.addExerciseToWorkout(entry) { showAddExerciseSheet = false }
                            },
                        ) {
                            Column(Modifier.fillMaxWidth().appPadding(12.dp)) {
                                Text(item.name, color = c.text, fontWeight = FontWeight(IronLogType.section.fontWeight), fontSize = IronLogType.section.fontSize.sp)
                                exerciseAliasMatchingQuery(item, addExerciseQuery)?.let {
                                    Text("Also known as $it", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                                }
                                Text("${item.primaryMuscle ?: "Other"} · ${item.equipment}", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

fun toTitleCase(value: String?): String = value.orEmpty().replace(Regex("[_-]+"), " ").trim().split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ") { it.lowercase().replaceFirstChar { ch -> ch.titlecase() } }
fun parseRepTarget(value: Any?, fallback: Int = 8): Int = when (value) { is Number -> value.toInt(); else -> Regex("\\d+").find(value?.toString().orEmpty())?.value?.toIntOrNull() ?: fallback }
fun normalizeExerciseLookupKey(value: String?): String = value.orEmpty().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
fun isTimeBasedExercise(trackingType: String?): Boolean = trackingType.orEmpty().startsWith("duration")

internal fun formatTrackingType(trackingType: String): String = when (trackingType.lowercase().trim()) {
    "weight_reps"          -> "Weight × Reps"
    "bodyweight_reps"      -> "Bodyweight"
    "bodyweight_plus_weight_reps",
    "weighted_bodyweight"  -> "Bodyweight + Weight"
    "assisted_bodyweight"  -> "Assisted Bodyweight"
    "reps_only"            -> "Reps Only"
    "duration"             -> "Duration"
    "duration_weight"      -> "Duration + Weight"
    "cardio"               -> "Cardio"
    else                   -> trackingType.replace("_", " ").split(" ")
                                 .joinToString(" ") { it.replaceFirstChar { c -> c.titlecase() } }
}
fun isBodyweightExercise(exercise: LegacyExerciseShape): Boolean =
    TrainingSetPolicy.isBodyweight(exercise.name, exercise.equipment, exercise.trackingType, exercise.isBodyweight)

fun supportsPlateBreakdown(exercise: NormalizedSessionExercise): Boolean = exercise.equipment.equals("Barbell", ignoreCase = true) || exercise.name.contains("barbell", ignoreCase = true)
fun getPlateText(targetKg: Double, barWeight: Double, profile: GymProfileDto?, weightUnit: String = "kg"): String {
    val inventory = profile?.plates ?: DEFAULT_PLATES
    val result = calculatePlates(targetKg, barWeight, inventory)
    if (targetKg < barWeight) return "Target below bar weight"
    if (!result.isValid) return "Target unavailable · closest lower load ${formatWeightFromKg(result.achievedWeightKg, weightUnit)}"
    if (result.platesPerSide.isEmpty()) return "Bar only"
    return result.platesPerSide.joinToString(" + ") { plate ->
        val weight = formatWeightFromKg(plate.weightKg, weightUnit)
        if (plate.quantity == 1) weight else "${plate.quantity} × $weight"
    } + " each side"
}

internal fun isHeavyCompoundExercise(name: String): Boolean {
    val n = name.lowercase()
    return listOf(
        "squat",
        "deadlift",
        "bench press",
        "overhead press",
        "romanian deadlift",
        "barbell row",
        "hip thrust",
        "weighted pull",
        "leg press",
    ).any { n.contains(it) }
}

private fun normalizeSessionExercise(planEx: UiPlanExercise, lib: LegacyExerciseShape?): NormalizedSessionExercise {
    val isBodyweight = lib?.let(::isBodyweightExercise) == true
    val rawTrackingType = lib?.trackingType ?: "weight_reps"
    val trackingType = resolveSessionTrackingType(rawTrackingType, isBodyweight)
    return NormalizedSessionExercise(
        name = lib?.name ?: planEx.name.ifBlank { "Custom Exercise" },
        exerciseId = planEx.exerciseId.ifBlank { lib?.id ?: planEx.name },
        sets = planEx.sets.takeIf { it > 0 } ?: 3,
        reps = parseRepTarget(planEx.reps, if (trackingType.startsWith("duration")) 60 else 8),
        trackingType = trackingType,
        isWarmup = planEx.isWarmup,
        equipment = lib?.equipment,
        isBodyweight = isBodyweight,
        repRange = com.ironlog.app.domain.training.RepTarget.forTracking(planEx.reps.toString(), trackingType),
    )
}

internal fun resolveSessionTrackingType(rawTrackingType: String, isBodyweight: Boolean): String =
    if (isBodyweight && rawTrackingType == "weight_reps") "bodyweight_plus_weight_reps" else rawTrackingType

internal fun buildProgressionSuggestion(
    ghost: com.ironlog.app.ui.state.GhostData,
    weightUnit: String,
    trackingType: String = "weight_reps",
    targetSets: Int = 0,
    targetReps: Int = 0,
    availableLoadStepKg: Double? = null,
    policy: ResolvedProgressionPolicy = ResolvedProgressionPolicy.conservativeDefault(),
    repTarget: com.ironlog.app.domain.training.RepTarget? = null,
    trend: com.ironlog.app.domain.intelligence.LiftTrend? = null,
): String? {
    val isLb = weightUnit.lowercase().trimEnd('s') == "lb"
    val advice = com.ironlog.app.domain.intelligence.ProgressionRecommendationEngine.recommend(
        ghost.sets, trackingType, targetSets, targetReps,
        loadStepKg = availableLoadStepKg ?: if (isLb) 5.0 / 2.20462262185 else 2.5,
        sourceDate = ghost.date,
        policy = policy,
        repTarget = repTarget,
        trend = trend,
    ) ?: return null
    val suggestion = when (advice.action) {
        com.ironlog.app.domain.intelligence.ProgressionAction.HOLD -> advice.reason
        com.ironlog.app.domain.intelligence.ProgressionAction.ADD_LOAD ->
            "Next option: ${formatWeightFromKg(advice.weightKg, if (isLb) "lbs" else "kg")} × ${advice.reps}. Keep technique and effort in reserve."
        com.ironlog.app.domain.intelligence.ProgressionAction.ADD_REPS ->
            "Next option: ${advice.reps} reps at the same load, if technique stays solid."
    }
    return suggestion + if (advice.action != com.ironlog.app.domain.intelligence.ProgressionAction.HOLD &&
        "effort" in advice.missingEvidence) " Effort was not recorded; assess before increasing." else ""
}

// ── GAP-11: Barbell diagram ───────────────────────────────────────────────────
