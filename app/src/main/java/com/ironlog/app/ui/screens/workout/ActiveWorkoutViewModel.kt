package com.ironlog.app.ui.screens.workout

import android.app.Application
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ironlog.app.data.model.LegacyExerciseShape
import com.ironlog.app.data.model.SetInput
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.data.objectbox.WorkoutEntity
import com.ironlog.app.data.objectbox.WorkoutExerciseEntity
import com.ironlog.app.data.objectbox.WorkoutEntity_
import com.ironlog.app.data.objectbox.WorkoutSetEntity
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.data.repository.LastExerciseSession
import com.ironlog.app.services.WorkoutForegroundService
import com.ironlog.app.services.WorkoutNotificationBridge
import com.ironlog.app.services.WorkoutClockSnapshot
import com.ironlog.app.services.WorkoutTimerClock
import com.ironlog.app.services.WorkoutTimerSettingKeys
import timber.log.Timber
import com.ironlog.app.ui.state.AddedExerciseEntry
import com.ironlog.app.ui.state.LoggedSet
import com.ironlog.app.ui.state.GhostLoadTarget
import com.ironlog.app.domain.training.PreviousPerformanceContext
import com.ironlog.app.domain.training.PreviousPerformanceScope
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.domain.training.RestDurations
import com.ironlog.app.domain.training.RestPolicyResolver
import com.ironlog.app.ui.state.WorkoutGhostLoader
import com.ironlog.app.ui.state.PendingWarmup
import com.ironlog.app.ui.state.WorkoutAction
import com.ironlog.app.ui.state.WorkoutState
import com.ironlog.app.ui.state.workoutReducer
import com.ironlog.app.ui.state.WorkoutMutationCoordinator
import com.ironlog.app.ui.state.WorkoutDraftWriteGate
import com.ironlog.app.ui.state.afterWorkoutCommit
import com.ironlog.app.ui.state.commitWorkoutTerminalMutation
import com.ironlog.app.ui.state.canonicalSetLoad
import com.ironlog.app.ui.state.canonicalSetType
import com.ironlog.app.ui.state.loadOrCreateWorkout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val ACTIVE_WORKOUT_SESSION_PREFIX = "@ironlog/activeWorkoutSession/"

internal data class RestPolicyUiSnapshot(
    val exercises: Map<String, RestDurations>,
    val plans: Map<String, RestDurations>,
    val session: Map<String, RestDurations>,
)

private fun LastExerciseSession.toGhostData() = com.ironlog.app.ui.state.GhostData(
    date = date,
    previousNote = notes,
    sourceWorkoutId = workoutId,
    sourceExerciseRowId = workoutExerciseId,
    planDayUid = planDayUid,
    imported = imported,
    sets = sets.map { set ->
        com.ironlog.app.ui.state.GhostSet(
            weight = set.weight,
            reps = set.reps,
            rpe = set.rpe,
            rir = set.rir,
            type = when {
                set.isWarmup -> "warmup"
                set.toFailure -> "failure"
                set.isDropset -> "dropset"
                set.isAmrap -> "amrap"
                else -> "normal"
            },
        )
    },
)

class ActiveWorkoutViewModel(application: Application) : AndroidViewModel(application) {
    private val workoutRepo = WorkoutRepository()
    private val settingsRepo = SettingsRepository()
    // Read weight unit once from settings so the PR banner uses the correct unit.
    private var vmWeightUnit: String = "kg"
    private val _workoutState = MutableStateFlow(WorkoutState())
    val workoutState: StateFlow<WorkoutState> = _workoutState.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0)
    val elapsedSeconds: StateFlow<Int> = _elapsedSeconds.asStateFlow()

    // Timer only starts when the first set is logged; elapsed remains zero until then.
    private val _timerStarted = MutableStateFlow(false)
    val timerStarted: StateFlow<Boolean> = _timerStarted.asStateFlow()

    private val recordBanner = WorkoutPrBanner(viewModelScope)
    val prBanner: StateFlow<String?> = recordBanner.message

    private val _showCompletionSheet = MutableStateFlow(false)
    val showCompletionSheet: StateFlow<Boolean> = _showCompletionSheet.asStateFlow()
    private val _activeWorkoutIdSignal = MutableStateFlow<String?>(null)
    val activeWorkoutIdSignal: StateFlow<String?> = _activeWorkoutIdSignal.asStateFlow()

    private val _savedWorkoutDetail = MutableStateFlow<com.ironlog.app.data.model.WorkoutDetail?>(null)
    val savedWorkoutDetail: StateFlow<com.ironlog.app.data.model.WorkoutDetail?> = _savedWorkoutDetail.asStateFlow()

    // ObjectBox workout tracking
    private var activeWorkoutId: String? = null
    private var timerStartEpochMs: Long? = null
    private var timerStartElapsedMs: Long? = null
    private var timerStartBootCount: Int = -1
    private val processBootCount: Int = WorkoutTimerClock.now(application).bootCount
    // UI rows can repeat the same exercise id, so persistence must bind by row index.
    private var workoutExerciseIdByIndex: Map<Int, String> = emptyMap()
    private var exerciseIdByIndex: Map<Int, String> = emptyMap()
    private var previousContexts: List<PreviousPerformanceContext> = emptyList()
    private var previousScope = PreviousPerformanceScope.ANY_WORKOUT
    private val ghostLoader = WorkoutGhostLoader(
        scope = viewModelScope,
        loadOne = { exerciseId -> workoutRepo.getLastExerciseSession(exerciseId)?.toGhostData() },
        isCurrent = { targets ->
            targets.withIndex().all { (index, target) ->
                workoutExerciseIdByIndex[index] == target.rowUid &&
                    exerciseIdByIndex[index] == target.exerciseId
                    && previousContexts.getOrNull(index) == target.context
                    && previousScope == target.historyScope
            }
        },
        publish = { dispatch(WorkoutAction.LoadGhost(it)) },
        onFailure = { Timber.w(it, "Previous-session data could not load") },
        loadTarget = { target -> target.context?.let { context ->
            workoutRepo.getLastExerciseSession(target.exerciseId, context = context,
                scope = target.historyScope)?.toGhostData()?.copy(tracking = context.tracking)
        } },
    )
    // Historical best 1RM per exerciseId
    /** Sets, rest controls, finish, and discard share one ordering boundary. */
    private val mutationMutex = Mutex()
    private val mutations = WorkoutMutationCoordinator(viewModelScope, mutationMutex)
    private val draftWrites = WorkoutDraftWriteGate()
    val initialization = mutations.initialization
    private val _mutationError = MutableStateFlow<String?>(null)
    val mutationError: StateFlow<String?> = _mutationError.asStateFlow()
    private val _restControlPending = MutableStateFlow(false)
    val restControlPending: StateFlow<Boolean> = _restControlPending.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true }
    // Ordered indices from the composable — persisted in draft so minimize/resume restores order.
    private var persistedOrderedIndices: List<Int> = emptyList()
    private val _restoredOrderedIndices = MutableStateFlow<List<Int>>(emptyList())
    val restoredOrderedIndices: StateFlow<List<Int>> = _restoredOrderedIndices.asStateFlow()

    fun updateOrderedIndices(indices: List<Int>) {
        val rowIds = indices.mapNotNull(workoutExerciseIdByIndex::get)
        if (rowIds.size == indices.size && rowIds.isNotEmpty()) {
            launchMutation {
                mutations.commit<List<Int>>(
                    write = {
                        val currentIndices = rowIds.map { uid -> currentExerciseIndex(-1, uid) }
                        workoutRepo.persistExerciseOrder(rowIds)
                        currentIndices
                    },
                    publish = { committed ->
                        persistedOrderedIndices = committed
                        persistDraft(_workoutState.value)
                    },
                )
            }
        }
    }

    init {
        // Load weight unit so the PR banner displays in the user's chosen unit.
        viewModelScope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
            val raw = settingsRepo.getString("ironlog_settings")
            val json = runCatching { org.json.JSONObject(raw ?: "{}") }.getOrDefault(org.json.JSONObject())
            vmWeightUnit = json.optString("weightUnit", "kg").ifBlank { "kg" }
        }
        // Tick elapsed timer from a stable epoch so minimize/background/screen-off
        // never drifts or resets the counter.
        viewModelScope.launch {
            while (true) {
                delay(1000)
                val start = timerStartEpochMs
                if (_timerStarted.value && start != null) {
                    _elapsedSeconds.value = (WorkoutTimerClock.elapsedSinceStartMs(
                        startWallMs = start,
                        startElapsedMs = timerStartElapsedMs ?: 0L,
                        startBootCount = timerStartBootCount,
                        now = currentClockSnapshot(),
                    ) / 1_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                }
            }
        }
    }

    private suspend fun refreshTimerAfterLoggedSet() {
        val workoutId = activeWorkoutId ?: return
        timerStartEpochMs?.let { start ->
            requestForegroundService(workoutId, start)
            return
        }
        val now = currentClockSnapshot()
        val nowMs = now.wallTimeMs
        val persisted = settingsRepo.setLongSettingsIfStringMatches(
            matchKey = "active_workout_id",
            expectedValue = workoutId,
            values = mapOf(
                WorkoutTimerSettingKeys.START_WALL_MS to nowMs,
                WorkoutTimerSettingKeys.START_ELAPSED_MS to now.elapsedRealtimeMs,
                WorkoutTimerSettingKeys.START_BOOT_COUNT to now.bootCount.toLong(),
            ),
        )
        if (!persisted) return
        // The start belongs to the same serialized mutation as the logged set. Re-check the
        // durable identity so a terminal mutation can never be followed by a delayed restart.
        if (activeWorkoutId != workoutId || settingsRepo.getActiveWorkoutId() != workoutId) {
            return
        }
        timerStartEpochMs = nowMs
        timerStartElapsedMs = now.elapsedRealtimeMs
        timerStartBootCount = now.bootCount
        _elapsedSeconds.value = 0
        _timerStarted.value = true
        requestForegroundService(workoutId, nowMs)
    }

    private fun requestForegroundService(workoutId: String, startMs: Long): Boolean {
        val started = WorkoutForegroundService.start(
            getApplication(),
            workoutId,
            activeWorkoutName ?: "Workout",
            startMs,
        )
        if (!started) {
            _mutationError.value =
                "Workout saved, but Android blocked the status notification. Re-open IronLog to retry."
        }
        return started
    }

    fun reconcileForegroundNotificationOnResume() {
        if (!_timerStarted.value) return
        viewModelScope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
            mutationMutex.withLock {
                val workoutId = activeWorkoutId?.takeIf { it.isNotBlank() } ?: return@withLock
                val startMs = timerStartEpochMs?.takeIf { it > 0L } ?: return@withLock
                val durableWorkoutId = settingsRepo.getActiveWorkoutId()
                val durableStartMs = settingsRepo.getString(WorkoutTimerSettingKeys.START_WALL_MS)
                    ?.toLongOrNull()
                if (!shouldReconcileWorkoutForegroundService(
                        currentWorkoutId = workoutId,
                        timerStarted = _timerStarted.value,
                        currentStartMs = startMs,
                        durableWorkoutId = durableWorkoutId,
                        durableStartMs = durableStartMs,
                    )
                ) {
                    return@withLock
                }
                requestForegroundService(workoutId, startMs)
            }
        }
    }

    /** The name shown in the foreground-service notification. Derived lazily once [initWorkout] runs. */
    private var activeWorkoutName: String? = null

    fun sessionRowKey(index: Int): String = workoutExerciseIdByIndex[index] ?: "${activeWorkoutId.orEmpty()}:$index"

    fun initWorkout(dayId: String, startEmpty: Boolean = false) {
        mutations.initialize {
            recordBanner.clear()
            celebratedRecordSets.clear()
            val loaded = loadOrCreateWorkout(
                readActiveId = { activeWorkoutId ?: settingsRepo.getActiveWorkoutId() },
                resume = { id -> workoutRepo.getWorkoutDetailSnapshot(id).also {
                    check(it.workout.status == "active") { "The saved workout has already ended." }
                } },
                create = {
                    val workout = if (startEmpty) {
                        workoutRepo.startEmptyWorkout("Open Workout")
                    } else {
                        check(dayId.isNotBlank()) { "No active workout was found. Return to Plans to start one." }
                        workoutRepo.startWorkoutFromPlanDay(dayId)
                    }
                    // Preserve the committed identity even if a subsequent read fails; Retry resumes it.
                    activeWorkoutId = workout.uid
                    workoutRepo.getWorkoutDetailSnapshot(workout.uid)
                },
                restore = { detail ->
                    activeWorkoutId = detail.workout.uid
                    activeWorkoutName = detail.workout.name.ifBlank { "Workout in progress" }
                    bindWorkoutExerciseRows(detail.exercises)
                    val persistedStart = settingsRepo.getString(WorkoutTimerSettingKeys.START_WALL_MS)?.toLongOrNull()
                    val persistedStartElapsed = settingsRepo.getString(WorkoutTimerSettingKeys.START_ELAPSED_MS)?.toLongOrNull()
                    val persistedStartBoot = settingsRepo.getString(WorkoutTimerSettingKeys.START_BOOT_COUNT)?.toIntOrNull() ?: -1
                    if (persistedStart != null && persistedStart > 0L) {
                        timerStartEpochMs = persistedStart
                        timerStartElapsedMs = persistedStartElapsed
                        timerStartBootCount = persistedStartBoot
                        _timerStarted.value = true
                        _elapsedSeconds.value = (WorkoutTimerClock.elapsedSinceStartMs(
                            startWallMs = persistedStart,
                            startElapsedMs = persistedStartElapsed ?: 0L,
                            startBootCount = persistedStartBoot,
                            now = currentClockSnapshot(),
                        ) / 1_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    }
                    if (persistedStart != null && persistedStart > 0L) {
                        requestForegroundService(detail.workout.uid, persistedStart)
                    }
                    restoreDraftIfAny()
                    _savedWorkoutDetail.value = detail
                },
            )
            _activeWorkoutIdSignal.value = loaded.workout.uid
        }
    }

    private fun currentClockSnapshot(): WorkoutClockSnapshot = WorkoutClockSnapshot(
        wallTimeMs = System.currentTimeMillis(),
        elapsedRealtimeMs = SystemClock.elapsedRealtime(),
        bootCount = processBootCount,
    )

    /** Replaces ghost data from one stable row/exercise generation. */
    fun loadGhostData(exerciseIds: List<String>) {
        if (previousContexts.map { it.exerciseId } != exerciseIds) {
            ghostLoader.cancel()
            dispatch(WorkoutAction.LoadGhost(emptyMap()))
            return
        }
        val targets = exerciseIds.mapIndexed { index, exerciseId ->
            GhostLoadTarget(workoutExerciseIdByIndex[index].orEmpty(), exerciseId,
                previousContexts[index], previousScope)
        }
        ghostLoader.load(targets)
    }

    fun loadPreviousPerformance(contexts: List<PreviousPerformanceContext>, historyScope: PreviousPerformanceScope) {
        if (contexts != previousContexts || historyScope != previousScope) {
            ghostLoader.cancel()
            dispatch(WorkoutAction.LoadGhost(emptyMap()))
        }
        previousContexts = contexts
        previousScope = historyScope
        loadGhostData(contexts.map { it.exerciseId })
    }

    fun dispatch(action: WorkoutAction) {
        if (action is WorkoutAction.RemoveExercise) {
            removeExercise(action)
            return
        }
        if (action is WorkoutAction.Add30s || action is WorkoutAction.SkipRest ||
            action is WorkoutAction.PauseRest || action is WorkoutAction.ResumeRest
        ) {
            applyRestControl(action)
            return
        }
        publishAction(action)
    }

    private fun publishAction(action: WorkoutAction) {
        val next = workoutReducer(_workoutState.value, action)
        _workoutState.value = next
        // Persist immediately so minimize/background cannot drop the latest typed input.
        if (activeWorkoutId != null) persistDraft(next)
    }

    private fun applyRestControl(action: WorkoutAction) {
        val workoutId = activeWorkoutId ?: return
        if (_restControlPending.value) return
        _restControlPending.value = true
        viewModelScope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
            try {
                mutationMutex.withLock {
                    val appliedAction: WorkoutAction? = when (action) {
                    WorkoutAction.Add30s -> {
                        val result = com.ironlog.app.services.WorkoutNotificationActionInbox
                            .commitRestControl(
                                sessionId = workoutId,
                                actionId = com.ironlog.app.services.NotificationActionRouter.Actions.ADD_30S,
                                now = com.ironlog.app.services.WorkoutTimerClock.now(getApplication()),
                                enqueueUiSync = false,
                            )
                        if (result.applied) {
                            runCatching {
                                WorkoutNotificationBridge.clearRestTimer(getApplication())
                                WorkoutForegroundService.onExternalRestStateChanged(getApplication(), workoutId)
                            }.onFailure { Timber.w(it, "Rest deadline committed; notification refresh will retry") }
                            if (result.pausedRemainingMs > 0L) {
                                WorkoutAction.SyncPausedRest(
                                    remainingMs = result.pausedRemainingMs,
                                    addedSeconds = 30,
                                )
                            } else {
                                WorkoutAction.SyncRestDeadline(
                                    endTime = result.wallEndMs,
                                    endElapsedTime = result.elapsedEndMs,
                                    bootCount = result.bootCount,
                                    addedSeconds = 30,
                                )
                            }
                        } else {
                            WorkoutAction.RestExpired
                        }
                    }
                    WorkoutAction.SkipRest, is WorkoutAction.PauseRest -> {
                        val controlAction = if (action is WorkoutAction.PauseRest) {
                            com.ironlog.app.services.NotificationActionRouter.Actions.PAUSE_REST
                        } else {
                            com.ironlog.app.services.NotificationActionRouter.Actions.SKIP_REST
                        }
                        val result = com.ironlog.app.services.WorkoutNotificationActionInbox
                            .commitRestControl(
                                sessionId = workoutId,
                                actionId = controlAction,
                                now = com.ironlog.app.services.WorkoutTimerClock.now(getApplication()),
                                enqueueUiSync = false,
                            )
                        if (result.applied) {
                            runCatching {
                                WorkoutNotificationBridge.clearRestTimer(getApplication())
                                WorkoutForegroundService.onExternalRestStateChanged(getApplication(), workoutId)
                            }.onFailure { Timber.w(it, "Rest deadline cleared; notification refresh will retry") }
                            if (action is WorkoutAction.PauseRest) {
                                WorkoutAction.SyncPausedRest(result.pausedRemainingMs)
                            } else {
                                WorkoutAction.SkipRest
                            }
                        } else if (action is WorkoutAction.SkipRest) {
                            WorkoutAction.SkipRest
                        } else {
                            WorkoutAction.RestExpired
                        }
                    }
                    is WorkoutAction.ResumeRest -> {
                        val result = com.ironlog.app.services.WorkoutNotificationActionInbox.commitRestControl(
                            sessionId = workoutId,
                            actionId = com.ironlog.app.services.NotificationActionRouter.Actions.RESUME_REST,
                            now = currentClockSnapshot(), enqueueUiSync = false,
                        )
                        if (result.applied) {
                            runCatching { WorkoutForegroundService.onExternalRestStateChanged(getApplication(), workoutId) }
                                .onFailure { Timber.e(it, "Could not refresh resumed rest notification") }
                            WorkoutAction.ResumeRest(result.wallEndMs, result.elapsedEndMs, result.bootCount)
                        } else null
                    }
                    else -> null
                }
                    if (appliedAction != null) {
                        withContext(Dispatchers.Main.immediate) { publishAction(appliedAction) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.e(error, "Could not apply rest control")
                _mutationError.value = "The rest timer could not be updated. Try again."
            } finally {
                _restControlPending.value = false
            }
        }
    }

    fun syncRestFromPersistence() {
        val workoutId = activeWorkoutId ?: return
        viewModelScope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
            try {
                mutationMutex.withLock {
                    val persisted = WorkoutForegroundService.readRestStateSnapshot(getApplication(), workoutId)
                    withContext(Dispatchers.Main.immediate) {
                        if ((persisted?.pausedRemainingMs ?: 0L) > 0L) {
                            publishAction(WorkoutAction.SyncPausedRest(persisted!!.pausedRemainingMs))
                        } else {
                            publishAction(WorkoutAction.SyncRestDeadline(
                                endTime = persisted?.deadline?.wallEndMs,
                                endElapsedTime = persisted?.deadline?.elapsedEndMs,
                                bootCount = persisted?.deadline?.bootCount ?: -1,
                            ))
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.e(error, "Could not synchronize the rest timer")
                _mutationError.value = "The rest timer state could not be refreshed."
            }
        }
    }

    fun logSet(exIndex: Int, exerciseId: String, weightText: String, repsText: String, trackingType: String, restSeconds: Int, weightUnit: String, setType: String = "normal",
        restPolicy: com.ironlog.app.domain.training.RestLoggingPolicy? = null, rpe: Double? = null, rir: Int? = null) {
        val requestedRow = workoutExerciseIdByIndex[exIndex]
        val displayWeight = if (weightText.isBlank()) 0.0 else weightText.toDoubleOrNull() ?: run {
            _mutationError.value = "Enter a valid load."
            return
        }
        val weight = canonicalSetLoad(displayWeight, trackingType, weightUnit)
        val reps = repsText.toDoubleOrNull() ?: 0.0
        if (!weight.isFinite() || weight < 0.0 || !reps.isFinite() || reps <= 0.0) {
            _mutationError.value = "Enter a valid load and positive reps or duration."
            return
        }
        val type = canonicalSetType(setType)
        val stableSet = LoggedSet(weight = weight, reps = reps, type = type, rpe = rpe, rir = rir, trackingType = trackingType, durationSec = if (trackingType.startsWith("duration")) reps else null)
        launchMutation {
            mutationMutex.withLock {
                val exIndex = currentExerciseIndex(exIndex, requestedRow)
                val workoutExId = resolveWorkoutExerciseId(exIndex, exerciseId) ?: return@withLock
                var setSaved = false
                try {
                    val group = _workoutState.value.supersetGroups[exIndex]?.takeIf(String::isNotBlank)
                    val displayOrder = persistedOrderedIndices.takeIf { it.toSet() == exerciseIdByIndex.keys }
                        ?: exerciseIdByIndex.keys.sorted()
                    val members = if (group == null) emptyList() else displayOrder.filter { _workoutState.value.supersetGroups[it] == group }
                    val counts = members.map { member -> _workoutState.value.setLog[member].orEmpty().count { it.type != "warmup" } }
                    val context = RestPolicyResolver.context(type, members.size > 1,
                        RestPolicyResolver.completesRound(counts, members.indexOf(exIndex)))
                    val committedRest = restPolicy?.seconds(context) ?: restSeconds
                    workoutRepo.addSet(workoutExId, SetInput(uid = stableSet.id, weight = weight, reps = reps, rpe = rpe, rir = rir?.toDouble(), restSeconds = committedRest,
                        isWarmup = type == "warmup", isDropset = type == "drop", isAmrap = type == "amrap", toFailure = type == "failure"))
                    setSaved = true
                    dispatch(WorkoutAction.LogSet(exIndex, stableSet))
                    applyRestAfterLoggedSet(exIndex, committedRest)
                    val setCountForExercise = _workoutState.value.setLog[exIndex]?.size ?: 0
                    settingsRepo.setString("active_workout_set_label", "Set $setCountForExercise")
                    refreshTimerAfterLoggedSet()
                    checkForPr(stableSet)
                    persistDraftNow(_workoutState.value)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Timber.e(error, "Failed to log set")
                    _mutationError.value = if (setSaved) "Your set is saved, but the timer or workout display could not update. Resume the workout to refresh it."
                        else error.message ?: "The set was not saved. Try again."
                }
            }
        }
    }

    @Volatile private var lastPublishedSetProgress: String? = null

    /**
     * Publishes planned-working-set progress for the Home card perimeter and the workout island.
     * Display-only: never touches the workout rows. Written only when the encoded value changes.
     */
    internal fun publishSetProgress(progress: WorkoutSetProgress) {
        if (activeWorkoutId.isNullOrBlank()) return
        val encoded = progress.encode()
        if (encoded == lastPublishedSetProgress) return
        lastPublishedSetProgress = encoded
        viewModelScope.launch {
            try {
                settingsRepo.setString(ACTIVE_WORKOUT_SET_PROGRESS_KEY, encoded)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                lastPublishedSetProgress = null
                Timber.w(error, "Could not publish workout set progress")
            }
        }
    }

    /** Runs inside the existing workout mutation boundary, only after the set is durable. */
    private suspend fun applyRestAfterLoggedSet(exIndex: Int, seconds: Int) {
        val workoutId = activeWorkoutId.orEmpty()
        if (seconds <= 0) {
            WorkoutForegroundService.cancelRest(getApplication(), workoutId)
            publishAction(WorkoutAction.SkipRest)
            return
        }
        val deadline = WorkoutTimerClock.deadlineAfter(currentClockSnapshot(), seconds * 1000L)
        if (WorkoutForegroundService.setRestDeadline(getApplication(), workoutId, deadline)) {
            publishAction(WorkoutAction.StartRest(deadline.wallEndMs, deadline.elapsedEndMs,
                deadline.bootCount, seconds, exIndex))
            settingsRepo.setBoolean("gamification_rest_timer_used", true)
        } else _mutationError.value = "Your set is saved, but its rest countdown could not start."
    }

    fun exerciseRowUid(index: Int): String? = workoutExerciseIdByIndex[index]

    fun persistSetRpe(exIndex: Int, exerciseId: String, setId: String, rpe: Double?) {
        persistSetUpdate(exIndex, exerciseId, setId, SetInput(rpeUpdate = rpe?.let { com.ironlog.app.data.model.EffortUpdate.Value(it) } ?: com.ironlog.app.data.model.EffortUpdate.Clear))
    }

    fun persistSetRir(exIndex: Int, exerciseId: String, setId: String, rir: Int?) {
        persistSetUpdate(exIndex, exerciseId, setId, SetInput(rirUpdate = rir?.let { com.ironlog.app.data.model.EffortUpdate.Value(it.toDouble()) } ?: com.ironlog.app.data.model.EffortUpdate.Clear))
    }

    fun persistSetType(exIndex: Int, exerciseId: String, setId: String, type: String) {
        val key = canonicalSetType(type)
        val input = SetInput(
            isWarmup = key == "warmup",
            isDropset = key == "drop",
            isAmrap = key == "amrap",
            toFailure = key == "failure",
        )
        persistSetUpdate(exIndex, exerciseId, setId, input)
    }

    fun persistSetValues(exIndex: Int, exerciseId: String, setId: String, weight: Double?, reps: Double?, weightUnit: String) {
        val tracking = _workoutState.value.setLog.values.flatten().firstOrNull { it.id == setId }?.trackingType ?: "weight_reps"
        persistSetUpdate(exIndex, exerciseId, setId, SetInput(weight = weight?.let { canonicalSetLoad(it, tracking, weightUnit) }, reps = reps))
    }

    fun persistSetNote(exIndex: Int, exerciseId: String, setId: String, note: String?) {
        persistSetUpdate(exIndex, exerciseId, setId, SetInput(notes = note.orEmpty()))
    }

    fun deleteSet(exIndex: Int, exerciseId: String, setId: String) {
        val requestedRow = workoutExerciseIdByIndex[exIndex]
        launchMutation {
            mutationMutex.withLock {
                val exIndex = currentExerciseIndex(exIndex, requestedRow)
                val workoutExId = resolveWorkoutExerciseId(exIndex, exerciseId) ?: return@withLock
                try {
                    workoutRepo.deleteSetAndCompact(workoutExId, setId)
                    val setIndex = _workoutState.value.setLog[exIndex].orEmpty().indexOfFirst { it.id == setId }
                    if (setIndex >= 0) dispatch(WorkoutAction.DeleteSet(exIndex, setIndex))
                    persistDraftNow(_workoutState.value)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Timber.e(error, "Failed to delete set")
                    _mutationError.value = error.message ?: "The set was not deleted. Try again."
                }
            }
        }
    }

    fun logPendingWarmup(exIndex: Int, exerciseId: String, pending: PendingWarmup, restSeconds: Int = 45) {
        val requestedRow = workoutExerciseIdByIndex[exIndex]
        launchMutation {
            mutationMutex.withLock {
                val exIndex = currentExerciseIndex(exIndex, requestedRow)
                val workoutExId = resolveWorkoutExerciseId(exIndex, exerciseId) ?: return@withLock
                try {
                    val warmupCount = _workoutState.value.setLog[exIndex].orEmpty().count { it.type == "warmup" }
                    workoutRepo.insertSetAt(
                        workoutExId,
                        warmupCount + 1,
                        SetInput(uid = pending.id, weight = pending.weightKg, reps = pending.reps.toDouble(), restSeconds = restSeconds, isWarmup = true),
                    )
                    dispatch(WorkoutAction.LogPendingWarmup(exIndex, pending.id))
                    applyRestAfterLoggedSet(exIndex, restSeconds)
                    refreshTimerAfterLoggedSet()
                    persistDraftNow(_workoutState.value)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Timber.e(error, "Failed to log warmup")
                    _mutationError.value = error.message ?: "The warmup was not saved. Try again."
                }
            }
        }
    }

    private fun persistSetUpdate(exIndex: Int, exerciseId: String, setId: String, input: SetInput) {
        launchMutation {
            mutations.commit<WorkoutSetEntity>(
                write = {
                    check(_workoutState.value.setLog.values.any { sets -> sets.any { it.id == setId } }) {
                        "This set was removed before the edit could be saved."
                    }
                    workoutRepo.updateSet(setId, input)
                },
                publish = { saved ->
                    val current = _workoutState.value
                    _workoutState.value = current.copy(setLog = current.setLog.mapValues { (_, sets) ->
                        sets.map { old -> if (old.id != saved.uid) old else old.copy(
                            weight = saved.weight, reps = saved.reps, rpe = saved.rpe, rir = saved.rir?.toInt(),
                            note = saved.notes?.takeIf { it.isNotBlank() },
                            type = when { saved.isWarmup -> "warmup"; saved.isDropset -> "drop"; saved.isAmrap -> "amrap"; saved.toFailure -> "failure"; else -> "normal" },
                            durationSec = if (old.trackingType.startsWith("duration")) saved.reps else old.durationSec,
                        ).let { it.copy(orm = com.ironlog.app.ui.state.loggedSetEstimatedOneRm(it)) } }
                    })
                    persistDraft(_workoutState.value)
                },
            )
        }
    }

    fun clearMutationError() { _mutationError.value = null }

    private fun launchMutation(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            mutations.awaitReady()
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.e(error, "Workout mutation failed")
            _mutationError.value = error.message ?: "The change was not saved. Try again."
        }
    }

    private suspend fun resolveWorkoutExerciseId(exIndex: Int, exerciseId: String): String? {
        check(activeWorkoutId != null) { "This workout has already ended." }
        check(exerciseIdByIndex[exIndex] == exerciseId) { "This exercise changed. Retry from its current card." }
        return checkNotNull(workoutExerciseIdByIndex[exIndex]) { "This exercise is not saved yet. Retry after it loads." }
    }

    private fun currentExerciseIndex(fallback: Int, rowUid: String?): Int {
        if (rowUid == null) return fallback
        return checkNotNull(workoutExerciseIdByIndex.entries.firstOrNull { it.value == rowUid }?.key) {
            "This exercise was removed before the change could be saved."
        }
    }

    private fun bindWorkoutExerciseRows(rows: List<WorkoutExerciseEntity>, exerciseIdsInUiOrder: List<String>? = null) {
        val orderedRows = rows.sortedBy { it.orderIndex }
        val ids = exerciseIdsInUiOrder ?: orderedRows.map { it.exerciseUid }
        workoutExerciseIdByIndex = buildWorkoutExerciseIndexMap(
            exerciseIdsInUiOrder = ids,
            displayOrder = persistedOrderedIndices,
            workoutExerciseRows = orderedRows.map {
                WorkoutExerciseBinding(
                    workoutExerciseId = it.uid,
                    exerciseId = it.exerciseUid,
                    orderIndex = it.orderIndex,
                )
            },
        )
        exerciseIdByIndex = workoutExerciseIdByIndex.mapNotNull { (index, rowUid) ->
            orderedRows.firstOrNull { it.uid == rowUid }?.exerciseUid?.let { index to it }
        }.toMap()
        val rowsByUid = orderedRows.associateBy { it.uid }
        val current = _workoutState.value
        val defaultNotes = workoutExerciseIdByIndex.mapNotNull { (index, uid) ->
            rowsByUid[uid]?.notes?.takeIf { it.isNotBlank() }?.let { index to it }
        }.toMap()
        val defaultSupersets = workoutExerciseIdByIndex.mapNotNull { (index, uid) ->
            rowsByUid[uid]?.supersetGroup?.takeIf { it.isNotBlank() }?.let { index to it }
        }.toMap()
        _workoutState.value = current.copy(
            exerciseNotes = defaultNotes + current.exerciseNotes,
            supersetGroups = defaultSupersets + current.supersetGroups,
        )
        // Binding may complete after the first Compose exercise emission. It owns the initial
        // load so an early unbound request cannot permanently suppress previous-session data.
        loadGhostData(ids)
    }

    private val celebratedRecordSets = mutableSetOf<String>()

    private suspend fun checkForPr(set: LoggedSet) {
        val workoutUid = activeWorkoutId ?: return
        if (set.id in celebratedRecordSets) return
        val events = retainedRecords(workoutUid).filter { it.setUid == set.id }
        if (events.isEmpty()) return
        celebratedRecordSets += set.id
        val labels = events.map { recordTitle(it.key.kind) }.distinct().take(3)
        recordBanner.show("🏆 New PR · ${labels.joinToString(" & ")}")
    }

    private suspend fun retainedRecords(workoutUid: String) = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        val history = com.ironlog.app.data.repository.HistoryRepository().completedSnapshotBlocking(workoutUid)
        com.ironlog.app.domain.training.PersonalRecordEngine.project(history, settingsRepo.getPersonalBestResetAt())
            .filter { it.workoutId == workoutUid && it.isImprovement }
    }

    fun finishWorkout() {
        _showCompletionSheet.value = true
    }

    /**
     * Durably clears exercise-level notes for this active session without touching set notes,
     * session notes, previous-session reminders, the source plan, or completed workouts.
     */
    suspend fun clearExerciseNotesNow() {
        mutations.awaitReady()
        mutationMutex.withLock {
            val workoutId = checkNotNull(activeWorkoutId) { "No active workout was found." }
            val clearedState = workoutReducer(_workoutState.value, WorkoutAction.ClearExerciseNotes)
            val sanitizedDraft = json.encodeToString(draftPayload(clearedState))

            // Invalidate any queued draft captured before this destructive edit. pause() also
            // waits for an in-flight gated write, so it cannot overwrite the sanitized draft.
            draftWrites.pause()
            try {
                withContext(NonCancellable) {
                    workoutRepo.clearActiveWorkoutExerciseNotes(workoutId, sanitizedDraft)
                    _workoutState.value = clearedState
                }
            } finally {
                draftWrites.resume()
            }
        }
    }

    /**
     * Persist workout completion, then call [onDone].
     *
     * [onDone] must be invoked INSIDE the coroutine, AFTER all DB work completes.
     * Calling it outside (as the previous code did) would destroy the NavBackStackEntry /
     * ViewModel mid-coroutine, cancelling the clearActiveWorkoutId() call and leaving the
     * floating pill stuck on-screen.
     */
    fun completeWorkout(
        rating: Int,
        totalVolumeKg: Double,
        notes: String = "",
        onError: (String) -> Unit = {},
        onDone: (WorkoutCompletionCelebration) -> Unit = {},
    ) {
        viewModelScope.launch {
            try {
                mutations.awaitReady()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _showCompletionSheet.value = false
                onError(error.message ?: "The workout is not ready.")
                return@launch
            }
            mutationMutex.withLock {
            val id = activeWorkoutId
            if (id.isNullOrBlank()) {
                _showCompletionSheet.value = false
                onError("No active workout was found.")
                return@launch
            }
            var streakDays = 0
            var hadPr = false
            draftWrites.pause()
            try {
                hadPr = retainedRecords(id).isNotEmpty()
                commitWorkoutTerminalMutation {
                    workoutRepo.completeWorkout(
                        workoutId = id,
                        durationStartEpochMs = timerStartEpochMs,
                        durationSecondsOverride = timerStartEpochMs?.let { startWall ->
                            (WorkoutTimerClock.elapsedSinceStartMs(
                                startWallMs = startWall,
                                startElapsedMs = timerStartElapsedMs ?: 0L,
                                startBootCount = timerStartBootCount,
                                now = currentClockSnapshot(),
                            ) / 1_000L).coerceIn(0L, 86_400L).toInt()
                        },
                        metadata = com.ironlog.app.data.model.WorkoutMetadataInput(
                            rating = if (rating in 1..5) rating.toDouble() else null,
                            notes = notes.ifBlank { null },
                        ),
                        exerciseNotesByUid = _workoutState.value.exerciseNotes.map { (index, note) ->
                            checkNotNull(workoutExerciseIdByIndex[index]) {
                                "An exercise note is not bound to a saved row. Reopen this session and retry."
                            } to note
                        }.toMap(),
                    )
                }
            } catch (e: Exception) {
                draftWrites.resume()
                if (e is CancellationException) throw e
                Timber.e(e, "Failed to complete workout %s", id)
                persistDraft(_workoutState.value)
                _showCompletionSheet.value = false
                onError(e.message ?: "The workout could not be completed. Your active session was preserved.")
                return@launch
            }

            // The durable workout and active-session keys are committed atomically. Clear the
            // in-memory ID immediately so screen disposal cannot recreate the deleted draft.
            activeWorkoutId = null
            _activeWorkoutIdSignal.value = null
            mutations.close()
            timerStartEpochMs = null
            timerStartElapsedMs = null
            timerStartBootCount = -1
            _elapsedSeconds.value = 0
            _timerStarted.value = false
            _showCompletionSheet.value = false
            var milestoneAlertsEnabled = false
            afterWorkoutCommit(
                cleanup = listOf(
                    { WorkoutForegroundService.stop(getApplication(), id) },
                    { com.ironlog.app.services.WorkoutNotificationActionInbox.clearSession(id) },
                    { WorkoutNotificationBridge.clearWorkout(getApplication()) },
                    { WorkoutNotificationBridge.cancelReminderAfterDataMutation(getApplication()) },
                    { streakDays = withContext(com.ironlog.app.data.objectbox.DatabaseIo) { computeDailyWorkoutStreakDays() } },
                    { workoutRepo.recordPostWorkoutMetrics(id, totalVolumeKg, hadPr); Unit },
                    { com.ironlog.app.widget.WidgetUpdateWorker.enqueueOneTime(getApplication()); Unit },
                    { milestoneAlertsEnabled = settingsRepo.getBoolean("milestone_alerts_enabled", true) },
                ),
                onCleanupFailure = { Timber.e(it, "Post-completion cleanup failed for %s", id) },
                onDone = {
                    onDone(WorkoutCompletionCelebration(
                        hasPrCelebration = milestoneAlertsEnabled && hadPr,
                        hasStreak30Celebration = milestoneAlertsEnabled && streakDays >= 30,
                    ))
                },
            )
            }
        }
    }

    private fun computeDailyWorkoutStreakDays(): Int {
        val completed = ObjectBox.store.boxFor(WorkoutEntity::class.java).query(WorkoutEntity_.status.equal("completed"))
            .build().use { it.find() }
        if (completed.isEmpty()) return 0
        val dates = completed.map {
            Instant.ofEpochMilli(it.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        }.toSet()
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        if (!dates.contains(today) && !dates.contains(yesterday)) return 0
        var streak = 0
        var cursor = if (dates.contains(today)) today else yesterday
        while (dates.contains(cursor)) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    /**
     * Mark the active workout as abandoned (clears active_workout_id and related settings keys),
     * then call [onDone] once the DB write is confirmed.
     */
    fun discardWorkout(onError: (String) -> Unit = {}, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                mutations.awaitReady()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onError(error.message ?: "The workout is not ready.")
                return@launch
            }
            mutationMutex.withLock {
            val id = activeWorkoutId
            draftWrites.pause()
            if (!id.isNullOrBlank()) {
                try {
                    commitWorkoutTerminalMutation { workoutRepo.abandonWorkout(id) }
                } catch (e: Exception) {
                    draftWrites.resume()
                    if (e is CancellationException) throw e
                    Timber.e(e, "Failed to abandon workout %s", id)
                    persistDraft(_workoutState.value)
                    onError(e.message ?: "The workout could not be discarded. Your session was preserved.")
                    return@launch
                }
            }
            activeWorkoutId = null
            _activeWorkoutIdSignal.value = null
            mutations.close()
            timerStartEpochMs = null
            timerStartElapsedMs = null
            timerStartBootCount = -1
            _elapsedSeconds.value = 0
            _timerStarted.value = false
            dispatch(WorkoutAction.HydrateState(WorkoutState()))
            afterWorkoutCommit(
                cleanup = listOf(
                    { if (!id.isNullOrBlank()) WorkoutForegroundService.stop(getApplication(), id) },
                    { if (!id.isNullOrBlank()) com.ironlog.app.services.WorkoutNotificationActionInbox.clearSession(id) },
                    { WorkoutNotificationBridge.clearWorkout(getApplication()) },
                    { WorkoutNotificationBridge.cancelReminderAfterDataMutation(getApplication()) },
                ),
                onCleanupFailure = { Timber.e(it, "Post-discard cleanup failed for %s", id) },
                onDone = onDone,
            )
            }
        }
    }

    private fun draftPayload(state: WorkoutState): WorkoutDraftDto = WorkoutDraftDto(
        inputs = state.inputs.mapKeys { it.key.toString() }.mapValues { (_, v) -> WorkoutInputDto(v.weight, v.reps) },
        setLog = state.setLog.mapKeys { it.key.toString() }.mapValues { (_, sets) ->
            sets.map {
                LoggedSetDto(
                    id = it.id,
                    weight = it.weight,
                    reps = it.reps,
                    type = it.type,
                    rpe = it.rpe,
                    rir = it.rir,
                    note = it.note,
                    orm = it.orm,
                    trackingType = it.trackingType,
                    durationSec = it.durationSec,
                )
            }
        },
        exerciseNotes = state.exerciseNotes.mapKeys { it.key.toString() },
        supersetGroups = state.supersetGroups.mapKeys { it.key.toString() },
        restTimer = RestTimerDto(
            active = state.restTimer.active,
            endTime = state.restTimer.endTime,
            endElapsedTime = state.restTimer.endElapsedTime,
            bootCount = state.restTimer.bootCount,
            total = state.restTimer.total,
            paused = state.restTimer.paused,
            pausedAt = state.restTimer.pausedAt,
            pausedRemainingMs = state.restTimer.pausedRemainingMs,
            triggerExIndex = state.restTimer.triggerExIndex,
        ),
        addedExercises = state.addedExercises.map {
            AddedExerciseDto(
                exerciseId = it.exerciseId,
                name = it.name,
                trackingType = it.trackingType,
                equipment = it.equipment,
                sets = it.sets,
                reps = it.reps,
            )
        },
        removedBaseExerciseIndices = state.removedBaseExerciseIndices.toList().sorted(),
        targetOverrides = state.targetOverrides.mapKeys { it.key.toString() }.mapValues { (_, target) ->
                TargetOverrideDto(target.sets, target.reps, target.range?.toString())
        },
        pendingWarmups = state.pendingWarmups.mapKeys { it.key.toString() }.mapValues { (_, warmups) ->
            warmups.map { PendingWarmupDto(it.id, it.weightKg, it.reps) }
        },
        orderedIndices = persistedOrderedIndices,
        swappedExercises = state.swappedExercises.mapNotNull { (k, v) ->
            val ex = v as? com.ironlog.app.data.model.LegacyExerciseShape ?: return@mapNotNull null
            k.toString() to SwappedExerciseDto(
                id = ex.id.ifBlank { ex.exerciseId },
                isBodyweight = ex.isBodyweight,
                name = ex.name,
                trackingType = ex.trackingType,
                equipment = ex.equipment,
            )
        }.toMap(),
    )

    private data class DraftWrite(val workoutId: String, val revision: Long, val payload: String)

    private fun captureDraftWrite(): DraftWrite? {
        // Never overwrite a saved draft while its initialization/restoration is in flight.
        if (!initialization.value.ready) return null
        val id = activeWorkoutId ?: return null
        val revision = draftWrites.capture() ?: return null
        return DraftWrite(id, revision, json.encodeToString(draftPayload(_workoutState.value)))
    }

    private fun writeDraft(write: DraftWrite) {
        draftWrites.writeIfCurrent(write.revision) {
            // A terminal transaction may have committed immediately before coroutine cancellation.
            // Check its durable active identity in the same transaction as the draft write.
            ObjectBox.store.runInTx {
                if (settingsRepo.getStringBlocking("active_workout_id") == write.workoutId) {
                    settingsRepo.setStringBlocking("active_workout_draft_${write.workoutId}", write.payload, "json")
                }
            }
        }
    }

    @Suppress("UNUSED_PARAMETER") // Preserve callers; the authoritative VM snapshot may be newer than composition.
    fun persistDraft(state: WorkoutState) {
        val write = captureDraftWrite() ?: return
        viewModelScope.launch {
            try {
                withContext(com.ironlog.app.data.objectbox.DatabaseIo) { writeDraft(write) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _mutationError.value = error.message ?: "The workout draft was not saved. Try again."
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private suspend fun persistDraftNow(state: WorkoutState) {
        val write = captureDraftWrite() ?: return
        withContext(com.ironlog.app.data.objectbox.DatabaseIo) { writeDraft(write) }
    }

    @Suppress("UNUSED_PARAMETER")
    fun persistDraftBlocking(state: WorkoutState) {
        val write = captureDraftWrite() ?: return
        runCatching { writeDraft(write) }
            .onFailure { _mutationError.value = it.message ?: "The workout draft was not saved. Try again." }
    }

    private suspend fun restoreDraftIfAny() {
            val id = activeWorkoutId ?: return
            val raw = settingsRepo.getString("active_workout_draft_$id").orEmpty()
            if (raw.isBlank()) return
            val dto = json.decodeFromString(WorkoutDraftDto.serializer(), raw)
            val restored = WorkoutState(
                inputs = dto.inputs.mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to com.ironlog.app.ui.state.WorkoutInput(v.weight, v.reps) } }.toMap(),
                setLog = dto.setLog.mapNotNull { (k, sets) ->
                    k.toIntOrNull()?.let { idx ->
                        idx to sets.map {
                            com.ironlog.app.ui.state.LoggedSet(
                                id = it.id,
                                weight = it.weight,
                                reps = it.reps,
                                type = it.type,
                                rpe = it.rpe,
                                rir = it.rir,
                                note = it.note,
                                orm = it.orm,
                                trackingType = it.trackingType,
                                durationSec = it.durationSec,
                            )
                        }
                    }
                }.toMap(),
                exerciseNotes = dto.exerciseNotes.mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to v } }.toMap(),
                supersetGroups = dto.supersetGroups.mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to v } }.toMap(),
                restTimer = com.ironlog.app.ui.state.RestTimerState(
                    active = dto.restTimer.active,
                    endTime = dto.restTimer.endTime,
                    endElapsedTime = dto.restTimer.endElapsedTime,
                    bootCount = dto.restTimer.bootCount,
                    total = dto.restTimer.total,
                    paused = dto.restTimer.paused,
                    pausedAt = dto.restTimer.pausedAt,
                    pausedRemainingMs = dto.restTimer.pausedRemainingMs,
                    triggerExIndex = dto.restTimer.triggerExIndex,
                ),
                addedExercises = dto.addedExercises.map {
                    AddedExerciseEntry(
                        exerciseId = it.exerciseId,
                        name = it.name,
                        trackingType = it.trackingType,
                        equipment = it.equipment,
                        sets = it.sets,
                        reps = it.reps,
                    )
                },
                removedBaseExerciseIndices = dto.removedBaseExerciseIndices.toSet(),
                targetOverrides = dto.targetOverrides.mapNotNull { (key, value) ->
                key.toIntOrNull()?.let { it to com.ironlog.app.ui.state.TargetOverride(value.sets, value.reps, com.ironlog.app.domain.training.RepTarget.parse(value.repRange)) }
                }.toMap(),
                pendingWarmups = dto.pendingWarmups.mapNotNull { (key, warmups) ->
                    key.toIntOrNull()?.let { index ->
                        index to warmups.map { PendingWarmup(it.id, it.weightKg, it.reps) }
                    }
                }.toMap(),
            )
            // Restore swapped-exercise overlays. Reconstruct a minimal LegacyExerciseShape so the UI
            // shows the swapped exercise name/trackingType immediately on resume.
            val restoredSwaps: Map<Int, Any> = dto.swappedExercises.mapNotNull { (idxStr, sw) ->
                val idx = idxStr.toIntOrNull() ?: return@mapNotNull null
                idx to com.ironlog.app.data.model.LegacyExerciseShape(
                    id = sw.id,
                    exerciseId = sw.id,
                    name = sw.name,
                    primaryMuscles = emptyList(),
                    primaryMuscle = null,
                    secondaryMuscles = emptyList(),
                    equipment = sw.equipment,
                    category = "",
                    trackingType = sw.trackingType,
                    isCustom = false,
                    aliases = emptyList(),
                    isBodyweight = sw.isBodyweight,
                    movementPattern = null,
                    difficulty = null,
                    apparatus = null,
                    equipmentDetail = null,
                    sourceTags = emptyList(),
                    notes = "",
                )
            }.toMap()

            _workoutState.value = restored.copy(swappedExercises = restoredSwaps)

            // Restore exercise display order if persisted.
            if (dto.orderedIndices.isNotEmpty()) {
                persistedOrderedIndices = dto.orderedIndices
                _restoredOrderedIndices.value = dto.orderedIndices
            }

            // If the draft already contains sets the timer should already be running
            // (the user logged sets before backgrounding the app).
            val hasExistingSets = restored.setLog.values.any { it.isNotEmpty() }
            if (hasExistingSets && !_timerStarted.value) refreshTimerAfterLoggedSet()
    }

    fun dismissCompletionSheet() {
        _showCompletionSheet.value = false
    }

    fun swapExercise(
        exIndex: Int, activeExerciseId: String, newExercise: LegacyExerciseShape,
        planTarget: com.ironlog.app.data.repository.PlanSwapTarget? = null,
        onCommitted: (String) -> Unit = {},
    ) {
        val requestedRow = workoutExerciseIdByIndex[exIndex]
        launchMutation {
            mutationMutex.withLock {
                val exIndex = currentExerciseIndex(exIndex, requestedRow)
                if (_workoutState.value.setLog[exIndex].orEmpty().isNotEmpty()) {
                    _mutationError.value = "Remove this exercise's logged sets before swapping it."
                    return@withLock
                }
                val workoutExId = resolveWorkoutExerciseId(exIndex, activeExerciseId) ?: return@withLock
                val newExerciseId = newExercise.id.ifBlank { newExercise.exerciseId }
                runCatching { workoutRepo.swapWorkoutExercise(workoutExId, newExerciseId, checkNotNull(activeWorkoutId), activeExerciseId, planTarget) }
                    .onSuccess {
                        workoutExerciseIdByIndex = workoutExerciseIdByIndex + (exIndex to workoutExId)
                        exerciseIdByIndex = exerciseIdByIndex + (exIndex to newExerciseId)
                        val baseCount = workoutExerciseIdByIndex.size - _workoutState.value.addedExercises.size
                        dispatch(WorkoutAction.SwapExercise(exIndex, newExercise, baseCount))
                        onCommitted(workoutExId)
                        persistDraftNow(_workoutState.value)
                    }
                    .onFailure { if (it is CancellationException) throw it; _mutationError.value = it.message ?: "Exercise swap was not saved." }
            }
        }
    }

    fun addExerciseToWorkout(entry: AddedExerciseEntry, onCommitted: () -> Unit = {}) {
        launchMutation {
            mutations.commit<WorkoutExerciseEntity>(
                write = { workoutRepo.addExerciseToWorkout(checkNotNull(activeWorkoutId), entry.exerciseId) },
                publish = { row ->
                    val index = (workoutExerciseIdByIndex.keys.maxOrNull() ?: -1) + 1
                    workoutExerciseIdByIndex = workoutExerciseIdByIndex + (index to row.uid)
                    exerciseIdByIndex = exerciseIdByIndex + (index to entry.exerciseId)
                    dispatch(WorkoutAction.AddExercise(entry))
                    onCommitted()
                },
            )
        }
    }

    fun persistSuperset(exIndex: Int, exerciseId: String, group: String?) {
        val rowUid = workoutExerciseIdByIndex[exIndex]
        launchMutation {
            mutations.commit<Pair<Int, WorkoutExerciseEntity>>(
                write = {
                    val index = currentExerciseIndex(exIndex, rowUid)
                    val uid = checkNotNull(resolveWorkoutExerciseId(index, exerciseId))
                    index to workoutRepo.updateWorkoutExerciseSuperset(uid, group)
                },
                publish = { (index, saved) -> dispatch(WorkoutAction.AssignSuperset(index, saved.supersetGroup.takeIf { it.isNotBlank() })) },
            )
        }
    }

    fun removeExercise(action: WorkoutAction.RemoveExercise, onCommitted: (Int) -> Unit = {}) {
        val rowUid = workoutExerciseIdByIndex[action.exIndex]
        launchMutation {
            mutations.commit<Int>(
                write = {
                    val uid = checkNotNull(rowUid) { "This exercise is still loading. Retry." }
                    val index = currentExerciseIndex(action.exIndex, uid)
                    workoutRepo.deleteWorkoutExercise(uid)
                    index
                },
                publish = { index ->
                    val currentBaseCount = workoutExerciseIdByIndex.size - _workoutState.value.addedExercises.size
                    onCommitted(index)
                    workoutExerciseIdByIndex = workoutExerciseIdByIndex.filterKeys { it != index }
                        .mapKeys { (key, _) -> if (key > index) key - 1 else key }
                    exerciseIdByIndex = exerciseIdByIndex.filterKeys { it != index }
                        .mapKeys { (key, _) -> if (key > index) key - 1 else key }
                    persistedOrderedIndices = persistedOrderedIndices.filter { it != index }.map { if (it > index) it - 1 else it }
                    _workoutState.value = workoutReducer(_workoutState.value, action.copy(exIndex = index, baseExercisesCount = currentBaseCount))
                    persistDraft(_workoutState.value)
                },
            )
        }
    }

    suspend fun rehydrateSetLogFromDatabase(exerciseIdsInUiOrder: List<String>): Boolean {
        mutations.awaitReady()
        val workoutId = activeWorkoutId ?: return false
        if (exerciseIdsInUiOrder.isEmpty()) return false
        return mutationMutex.withLock {
                if (activeWorkoutId != workoutId) return@withLock false
                try {
                    val detail = workoutRepo.getWorkoutDetailSnapshot(workoutId) ?: return@withLock false
                    val catalog = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
                        ObjectBox.store.boxFor(com.ironlog.app.data.objectbox.ExerciseEntity::class.java).all.associateBy { it.uid }
                    }
                    bindWorkoutExerciseRows(detail.exercises, exerciseIdsInUiOrder)
                    val tracking = exerciseIdsInUiOrder.mapIndexed { index, id ->
                        val row = catalog[id]
                        val metadata = com.ironlog.app.ui.model.HistoryExercise(
                            name = row?.name.orEmpty(), trackingType = row?.trackingType,
                            category = row?.category, equipment = row?.equipment,
                            isBodyweight = row?.isBodyweight ?: false,
                        )
                        index to when (com.ironlog.app.domain.training.TrainingSetPolicy.tracking(metadata)) {
                            com.ironlog.app.domain.training.TrackingMode.BODYWEIGHT_REPS -> "bodyweight_reps"
                            com.ironlog.app.domain.training.TrackingMode.ADDED_LOAD_REPS -> "bodyweight_plus_weight_reps"
                            com.ironlog.app.domain.training.TrackingMode.ASSISTED_REPS -> "assisted_bodyweight"
                            com.ironlog.app.domain.training.TrackingMode.DURATION -> "duration"
                            com.ironlog.app.domain.training.TrackingMode.WEIGHTED_DURATION -> "duration_weight"
                            com.ironlog.app.domain.training.TrackingMode.DURATION_DISTANCE -> "duration_distance"
                            else -> row?.trackingType ?: "weight_reps"
                        }
                    }.toMap()
                    _workoutState.value = com.ironlog.app.ui.state.restorePersistedSetLog(
                        _workoutState.value, detail.sets, workoutExerciseIdByIndex, tracking,
                    )
                    persistDraftNow(_workoutState.value)
                    true
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    _mutationError.value = error.message ?: "Saved sets could not be restored. Try again."
                    false
                }
            }
    }
}

@Serializable
private data class WorkoutDraftDto(
    val version: Int = 3,
    val inputs: Map<String, WorkoutInputDto> = emptyMap(),
    val setLog: Map<String, List<LoggedSetDto>> = emptyMap(),
    val exerciseNotes: Map<String, String> = emptyMap(),
    val supersetGroups: Map<String, String?> = emptyMap(),
    val restTimer: RestTimerDto = RestTimerDto(),
    val addedExercises: List<AddedExerciseDto> = emptyList(),
    val removedBaseExerciseIndices: List<Int> = emptyList(),
    val targetOverrides: Map<String, TargetOverrideDto> = emptyMap(),
    val pendingWarmups: Map<String, List<PendingWarmupDto>> = emptyMap(),
    val orderedIndices: List<Int> = emptyList(),
    /** Persists mid-workout exercise swaps so they survive minimize/resume. Key = exIndex (String). */
    val swappedExercises: Map<String, SwappedExerciseDto> = emptyMap(),
)

@Serializable
private data class TargetOverrideDto(val sets: Int = 0, val reps: Int = 0, val repRange: String? = null)

@Serializable
private data class PendingWarmupDto(val id: String = "", val weightKg: Double = 0.0, val reps: Int = 0)

/** Minimal snapshot of a swapped exercise — enough to rebuild the UI overlay after resume. */
@Serializable
private data class SwappedExerciseDto(
    val id: String = "",
    val name: String = "",
    val trackingType: String = "weight_reps",
    val equipment: String = "",
    val isBodyweight: Boolean = false,
)

@Serializable
private data class WorkoutInputDto(val weight: String = "", val reps: String = "")

@Serializable
private data class LoggedSetDto(
    val id: String = "",
    val weight: Double = 0.0,
    val reps: Double = 0.0,
    val type: String = "normal",
    val rpe: Double? = null,
    val rir: Int? = null,
    val note: String? = null,
    val orm: Double = 0.0,
    val trackingType: String = "weight_reps",
    val durationSec: Double? = null,
)

@Serializable
private data class RestTimerDto(
    val active: Boolean = false,
    val endTime: Long? = null,
    val endElapsedTime: Long? = null,
    val bootCount: Int = -1,
    val total: Int = 0,
    val paused: Boolean = false,
    val pausedAt: Long? = null,
    val pausedRemainingMs: Long? = null,
    val triggerExIndex: Int? = null,
)

/**
 * Builds a short progression suggestion string based on the last session's ghost data.
 * Returns null if there's not enough data to make a suggestion.
 *
 * The engine checks completed targets, tracking type and effort; weights remain in kg.
 */

@Serializable
private data class AddedExerciseDto(
    val exerciseId: String = "",
    val name: String = "",
    val trackingType: String = "weight_reps",
    val equipment: String? = null,
    val sets: Int = 3,
    val reps: Int = 8,
)
