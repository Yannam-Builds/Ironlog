package com.ironlog.app.ui.screens.home

import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.ironlog.app.services.island.WorkoutIslandPrefs
import com.ironlog.app.services.island.WorkoutEffect
import com.ironlog.app.ui.components.workoutTouchGlint
import com.ironlog.app.ui.components.workoutProgressFill
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import coil3.compose.AsyncImage
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.ironlog.app.ui.animatedCardShine
import com.ironlog.app.ui.components.pressDepth
import com.ironlog.app.ui.components.workoutCardShine
import com.ironlog.app.ui.components.workoutPerimeter
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.repository.BodyMeasurementRepository
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.UiPlanDay
import com.ironlog.app.ui.components.IronGradeBadge
import com.ironlog.app.ui.components.AchievementBadge
import com.ironlog.app.ui.components.InlineDisclosure
import com.ironlog.app.ui.components.ironGradeColor
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogThemeTokens
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.AppDataViewModel
import com.ironlog.app.domain.intelligence.RecoveryReadinessEngine
import com.ironlog.app.domain.intelligence.TrainingIntelligenceEngine
import com.ironlog.app.domain.intelligence.TrainingDayPreferences
import com.ironlog.app.domain.intelligence.WorkoutSuggestionEngine
import android.app.Application
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.ironlog.app.assets.ForgeFoxExpression
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.ui.viewmodel.GamificationViewModel
import com.ironlog.app.ui.viewmodel.GamificationViewModelFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.ironlog.app.util.formatWeightFromKg
import com.ironlog.app.services.ShareService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyItems
import kotlin.math.roundToInt
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.ProgressionPolicySnapshot
import com.ironlog.app.data.repository.ProgressionPolicyStore
import com.ironlog.app.domain.gamification.DailyProofStatus
import com.ironlog.app.domain.gamification.IronGrade
import com.ironlog.app.domain.badges.BadgeDefinitions
import com.ironlog.app.domain.intelligence.ManualRecoveryInput
import com.ironlog.app.domain.intelligence.ProgressionAction
import com.ironlog.app.domain.intelligence.ProgressionAdvice
import com.ironlog.app.domain.intelligence.ProgressionRecommendationEngine
import com.ironlog.app.domain.intelligence.ReadinessCalibrationEngine
import com.ironlog.app.domain.intelligence.RecoverySnapshot
import com.ironlog.app.domain.intelligence.ResolvedProgressionPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.ironlog.app.ui.screens.intelligence.ApexEngineCard
import com.ironlog.app.ui.screens.intelligence.CloudAiCard
import com.ironlog.app.ui.screens.recovery.RecoveryHeatmapCard
import com.ironlog.app.ui.screens.workout.parseRepTarget

@Composable
fun HomeScreen(
    vm: AppDataViewModel = viewModel(),
    onStartWorkout: (planId: String, dayId: String) -> Unit = { _, _ -> },
    onStartEmptyWorkout: () -> Unit = {},
    onOpenCardio: (com.ironlog.app.domain.cardio.CardioSport, String) -> Unit = { _, _ -> },
    onOpenBodyWeight: () -> Unit = {},
    onOpenRecovery: () -> Unit = {},
    onOpenTrainingIntelligence: () -> Unit = {},
    onOpenProgramPicker: () -> Unit = {},
    onOpenProgramInsights: () -> Unit = {},
    onOpenVolumeAnalytics: () -> Unit = {},
    onResumeWorkout: () -> Unit = {},
    onDiscardWorkout: () -> Unit = {},
    onOpenStatusWindow: () -> Unit = {},
) {
    val c = useTheme()
    val context = LocalContext.current
    val gamificationVm: GamificationViewModel = viewModel(
        factory = GamificationViewModelFactory(
            context.applicationContext as Application,
            ObjectBox.store,
        )
    )
    val nowEpochMs = com.ironlog.app.ui.state.rememberPresentationTime().value
    val gamState by gamificationVm.uiState.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    var latestBodyweight by remember { mutableStateOf<Double?>(null) }
    // FIXED: 10 — also fetch date and weekly delta for Body Weight card
    var latestBodyweightDate by remember { mutableStateOf<String?>(null) }
    var weeklyWeightDelta by remember { mutableStateOf<Double?>(null) }
    val bodyRepo = remember { BodyMeasurementRepository() }
    val bodyMeasurements by remember(bodyRepo) { bodyRepo.getBodyMeasurementsFlow() }.collectAsStateWithLifecycle(initialValue = emptyList())
    LaunchedEffect(bodyMeasurements, nowEpochMs) {
            latestBodyweight = runCatching { bodyRepo.getCurrentBodyweightKg() }.getOrNull()
        latestBodyweightDate = runCatching { bodyRepo.getLatestBodyweightDate() }.getOrNull()
        weeklyWeightDelta = runCatching { bodyRepo.getWeeklyBodyweightDelta() }.getOrNull()
    }

    val homeSettingsRepo = remember { SettingsRepository() }
    val painRegions = com.ironlog.app.domain.intelligence.RECOVERY_PAIN_REGIONS
    val observedSettings by remember(homeSettingsRepo) {
        homeSettingsRepo.observeStrings(
            setOf("active_workout_id", "active_workout_day_name", "active_workout_start_ms", "manual_recovery_input", "bodyweight_goal") +
                painRegions.map { "pain_flag_$it" },
        )
    }.collectAsStateWithLifecycle(initialValue = emptyMap())
    // Do not offer to start a new session until the durable active-session key has loaded.
    if ("active_workout_id" !in observedSettings) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator(color = c.accent)
        }
        return
    }
    val activeWorkoutId = observedSettings["active_workout_id"]?.takeIf(String::isNotBlank)
    val activeWorkoutDayName = observedSettings["active_workout_day_name"]?.takeIf(String::isNotBlank)
    val goalWeight = observedSettings["bodyweight_goal"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    val activeWorkoutStartMs = observedSettings["active_workout_start_ms"]?.toLongOrNull() ?: 0L
    val manualRecoveryInput = com.ironlog.app.domain.intelligence.RecoveryCheckInCodec.decode(observedSettings["manual_recovery_input"], nowEpochMs)
    val painFlags = painRegions.filter { observedSettings["pain_flag_$it"] == "true" }.toSet()
    LaunchedEffect(state.history, state.settings.weeklyGoalDays) {
        gamificationVm.refreshFromHistory(state.history, state.settings.weeklyGoalDays)
    }
    LaunchedEffect(nowEpochMs) {
        gamificationVm.refreshForClock(nowEpochMs)
    }

    val streak = gamState.dailyStreakDays
    // CLAUDE-PHONE-001: the stats row counts and averages the SAME 30-day qualifying set; 0 means "--".
    val recentWindow = remember(state.history, nowEpochMs) {
        homeRecentQualifyingSessions(state.history, Instant.ofEpochMilli(nowEpochMs))
    }
    val recentSessions = recentWindow.size
    val avgDurationMin = remember(recentWindow) { homeAverageMinutes(recentWindow) }
    val weeklyGoalDays = state.settings.weeklyGoalDays.coerceIn(1, 7)
    val trainingDayStatus = remember(state.settings.trainingDayIndices, nowEpochMs) {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(ZoneId.systemDefault()).toLocalDate()
        TrainingDayPreferences.status(state.settings.trainingDayIndices, today)
    }
    val weeklyHistory = remember(state.history, nowEpochMs) {
        val now = Instant.ofEpochMilli(nowEpochMs)
        val zone = ZoneId.systemDefault()
        val week = com.ironlog.app.domain.gamification.proofWeekKey(now.atZone(zone).toLocalDate())
        state.history.filter { com.ironlog.app.domain.gamification.CreditedProof.qualifies(it, now, zone) &&
            com.ironlog.app.domain.gamification.parseHistoryLocalDate(it.date, zone)?.let { date -> com.ironlog.app.domain.gamification.proofWeekKey(date) } == week }
    }
    val thisWeekSessions = weeklyHistory.size
    val thisWeekSets = weeklyHistory.sumOf { com.ironlog.app.domain.gamification.CreditedProof.hardSetCount(it) }
    val thisWeekVolumeKg = weeklyHistory.sumOf { it.volume }.roundToInt()
    val goalStreak = gamState.streakWeeks
    // Prefer the plan explicitly marked active; fall back to first (most-recently-updated) plan
    val activePlan = state.plans.firstOrNull { it.isActive } ?: state.plans.firstOrNull()
    val planDays = activePlan?.days ?: emptyList()
    val progressionPlanExerciseIds = remember(activePlan) {
        activePlan?.days.orEmpty().flatMap { it.exercises }.map { it.id }.filter(String::isNotBlank).toSet()
    }
    val conservativeProgressionSnapshot = remember {
        val fallback = ResolvedProgressionPolicy.conservativeDefault()
        ProgressionPolicySnapshot(fallback = fallback, byPlanExerciseId = emptyMap())
    }
    val progressionPolicyStore = remember(homeSettingsRepo) { ProgressionPolicyStore(homeSettingsRepo) }
    val progressionPolicySnapshot by produceState(
        initialValue = conservativeProgressionSnapshot,
        activePlan?.id,
        progressionPlanExerciseIds,
        state.settings.progressionStyle,
    ) {
        value = try {
            progressionPolicyStore.load(activePlan?.id, progressionPlanExerciseIds)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            conservativeProgressionSnapshot
        }
    }
    val progressionInsightPolicy = remember(progressionPolicySnapshot, activePlan, state.history) {
        val latestExercise = state.history.firstOrNull()?.exercises?.firstOrNull()
        val matchingPlanRow = activePlan?.days.orEmpty().asSequence().flatMap { it.exercises.asSequence() }
            .firstOrNull { planExercise ->
                latestExercise != null &&
                    (planExercise.exerciseId == latestExercise.exerciseId || planExercise.name.equals(latestExercise.name, ignoreCase = true))
            }
        progressionPolicySnapshot.forPlanExercise(matchingPlanRow?.id)
    }
    val goalModeLabel = state.settings.goalMode
        .replace("_", " ")
        .split(" ")
        .joinToString(" ") { it.replaceFirstChar { ch -> ch.titlecase() } }

    val recoveryCardio = remember { com.ironlog.app.data.repository.recoveryCardioSessions() }
        .collectAsStateWithLifecycle(initialValue = null).value
    val recoveryHistory = state.history.takeIf { state.initialized }
    val recoveryCalibration = remember(recoveryHistory) {
        lazy { ReadinessCalibrationEngine.halfLifeMultipliers(recoveryHistory.orEmpty()) }
    }
    // Keep the last complete result while a refresh runs so an available recommendation stays in place.
    val recoverySnapshot by produceState<RecoverySnapshot?>(null, recoveryHistory, painFlags, recoveryCardio, nowEpochMs) {
        if (recoveryHistory == null || recoveryCardio == null) return@produceState
        value = withContext(Dispatchers.Default) {
            RecoveryReadinessEngine.snapshot(recoveryHistory, painFlags, nowEpochMs = nowEpochMs,
                cardioSessions = recoveryCardio, halfLifeMultipliers = recoveryCalibration.value)
        }
    }
    val loadedReadiness = recoverySnapshot?.readiness
    val readiness = loadedReadiness.orEmpty()

    val suggestionEngine = remember { WorkoutSuggestionEngine() }
    val orderedPlanDays = remember(planDays, loadedReadiness) {
        homePlanDaysByRecovery(planDays, loadedReadiness, suggestionEngine)
    }
    val recommendationPending = orderedPlanDays == null
    val recommendedDay = orderedPlanDays?.firstOrNull()
    val recommendedDayId: String? = recommendedDay?.id
    val dailyProofAction = remember<(() -> Unit)?>(
        gamState.dailyProofPrimaryRoute,
        activePlan?.id,
        recommendedDayId,
        recommendationPending,
    ) {
        if (recommendationPending && gamState.dailyProofPrimaryRoute == "Home") return@remember null
        {
            when (gamState.dailyProofPrimaryRoute) {
                "ActiveWorkout" -> onResumeWorkout()
                "RecoveryMap" -> onOpenRecovery()
                "statusWindow" -> onOpenStatusWindow()
                "ProgramPicker" -> onOpenProgramPicker()
                "Home" -> {
                    if (activePlan != null && !recommendedDayId.isNullOrBlank()) {
                        onStartWorkout(activePlan.id, recommendedDayId)
                    } else {
                        onOpenProgramPicker()
                    }
                }
                else -> onOpenStatusWindow()
            }
        }
    }
    val recoveryNotice = remember(readiness, recommendedDay, painFlags, trainingDayStatus, planDays.size) {
        when {
            painFlags.isNotEmpty() -> com.ironlog.app.domain.intelligence.WorkoutRecoveryRecommendation(
                "Pain flagged: review Recovery before choosing your session.",
                "Pain flagged: review Recovery before choosing your session.")
            !trainingDayStatus.isTrainingDay -> {
                val nextDay = trainingDayStatus.nextTrainingDate.format(DateTimeFormatter.ofPattern("EEEE"))
                val message = "Rest day in your schedule · next planned day: $nextDay."
                com.ironlog.app.domain.intelligence.WorkoutRecoveryRecommendation(message, message)
            }
            else -> recommendedDay?.let { day ->
                if (planDays.size > 1) {
                    suggestionEngine.recommendation(readiness, day.name, day.exercises.map { it.name })
                } else null
            }
        }
    }

    // Only the two AI cards need the PR trend. Keep it across scrolls, but never scan
    // history for this on the built-in path or before one of those cards is composed.
    val prTrend by remember(state.history, state.prResetAtEpochMs, nowEpochMs) {
        val history = state.history
        val reset = state.prResetAtEpochMs
        val at = nowEpochMs
        lazy(LazyThreadSafetyMode.NONE) {
            TrainingIntelligenceEngine.prTrend(
                history = history,
                clock = java.time.Clock.fixed(Instant.ofEpochMilli(at), ZoneId.systemDefault()),
                prResetAt = reset?.let(Instant::ofEpochMilli),
            )
        }
    }

    // Step 7: thisWeekSets/thisWeekVolumeKg/totalSessions/unlockedMilestones removed (cards moved to StatsScreen)

    LazyColumn(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 120.dp),
        verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(16.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = appSpacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = appSpacedBy(2.dp)) {
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d")),
                        color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    Text(state.settings.userName.ifBlank { "Athlete" }, color = c.text,
                        fontWeight = FontWeight.Bold, fontSize = IronLogType.title.fontSize.sp,
                        lineHeight = 28.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(streakContextSubtitle(streak, state.history.firstOrNull()?.date),
                        color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                }
                AsyncImage(model = ForgeFoxExpression.fromId(gamState.foxExpressionId).drawableRes,
                    contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(64.dp))
            }
        }
        item {
            val liveValues by remember(homeSettingsRepo) {
                homeSettingsRepo.observeStrings(com.ironlog.app.services.ACTIVE_WORKOUT_LIVE_KEYS)
            }.collectAsStateWithLifecycle(initialValue = emptyMap())
            val workoutLive = remember(liveValues) { com.ironlog.app.services.activeWorkoutLive(liveValues) }
            val cardMotionAllowed = com.ironlog.app.ui.components.rememberWorkoutMotionAllowed(
                balancedRendering = com.ironlog.app.ui.screens.settings.renderingEffectiveMode(state.settings.performanceMode) == "balanced",
            )
            StartWorkoutCard(
                goalModeLabel = goalModeLabel,
                activePlanName = activePlan?.name.orEmpty(),
                // Day card shows only a genuine estimate for this plan day (its own logged sessions), else nothing.
                avgDurationMin = remember(state.history, recommendedDayId) { homePlanDayAverageMinutes(state.history, recommendedDayId) },
                planDays = orderedPlanDays ?: planDays,
                recommendedDayId = recommendedDayId,
                recommendationPending = recommendationPending,
                recoveryBlurb = recoveryNotice?.explanation,
                recoverySummary = recoveryNotice?.headline,
                history = state.history,
                pbKeys = state.pb.keys,
                onClick = {
                    if (activePlan != null && recommendedDay != null) onStartWorkout(activePlan.id, recommendedDay.id)
                    else if (!recommendationPending) onStartEmptyWorkout()
                },
                onStartDay = { dayId -> activePlan?.let { onStartWorkout(it.id, dayId) } },
                onStartEmptyWorkout = onStartEmptyWorkout,
                onBrowsePrograms = onOpenProgramPicker,
                activeWorkoutId = activeWorkoutId,
                activeWorkoutDayName = activeWorkoutDayName,
                activeWorkoutStartMs = activeWorkoutStartMs,
                onResumeWorkout = onResumeWorkout,
                onDiscardWorkout = onDiscardWorkout,
                live = workoutLive,
                motionAllowed = cardMotionAllowed,
            )
        }
        item { com.ironlog.app.ui.screens.cardio.CardioHomeEntry(onOpenCardio, onResumeWorkout) }
        // Task 10 — compact XP / rank bar
        item {
            DailyProofCard(
                gamState = gamState,
                onPrimaryAction = dailyProofAction,
                onOpenLedger = onOpenStatusWindow,
            )
        }
        // Recovery card — full width so the body map isn't squished
        item {
            RecoveryHeatmapCard(
                groupReadiness = readiness,
                bodyReadiness = recoverySnapshot?.bodyReadiness.orEmpty(),
                manualRecoveryInput = manualRecoveryInput,
                painFlags = painFlags,
                nowEpochMs = nowEpochMs,
                onTapExpand = onOpenRecovery,
                onOpenVolumeAnalytics = onOpenVolumeAnalytics,
            )
        }
        item { HomeStatsRow(sessions = recentSessions, avgDurationMin = avgDurationMin) }
        if (planDays.isNotEmpty()) {
            item {
                ThisWeekDayChips(
                    planDays = planDays,
                    history = state.history,
                    nowEpochMs = nowEpochMs,
                )
            }
        }
        item {
            WeeklySummaryCard(
                sessions = thisWeekSessions,
                sets = thisWeekSets,
                volumeKg = thisWeekVolumeKg,
                weightUnit = state.settings.weightUnit,
                streak = streak,
                goalDays = weeklyGoalDays,
                goalStreak = goalStreak,
                onShare = {
                    ShareService.shareMinimalCardImage(
                        context = context,
                        title = "Ironlog Weekly Summary",
                        headline = "This Week",
                        metrics = listOf(
                            ShareService.ShareMetric("Workouts", thisWeekSessions.toString()),
                            ShareService.ShareMetric("Sets", thisWeekSets.toString()),
                            ShareService.ShareMetric("Volume", formatWeightFromKg(thisWeekVolumeKg.toDouble(), state.settings.weightUnit)),
                            ShareService.ShareMetric("Streak", "$streak d"),
                        ),
                    )
                },
            )
        }
        // Training Intelligence / APEX ENGINE card — switches based on intelligenceMode setting
        item {
            val sessionsPerWeek = (recentSessions / 4.3f).roundToInt().coerceAtLeast(0)
            val adherencePct = if (weeklyGoalDays > 0) (thisWeekSessions * 100 / weeklyGoalDays).coerceAtMost(100) else 0
            when (state.settings.intelligenceMode) {
                "gemini_nano" -> ApexEngineCard(
                    activePlanDay   = recommendedDay,
                    history         = state.history,
                    lastWorkoutId   = state.history.firstOrNull()?.id,
                    goalMode        = state.settings.goalMode,
                    sessionsPerWeek = sessionsPerWeek,
                    adherencePct    = adherencePct,
                    weeklyGoalDays  = state.settings.weeklyGoalDays,
                    prTrend         = prTrend,
                    readiness       = readiness,
                    progressionPolicy = progressionInsightPolicy,
                    onSwitchToBuiltin = {
                        vm.mutateSettingsAsync { it.copy(intelligenceMode = "builtin") }
                    },
                    onOpenTrainingIntelligence = onOpenTrainingIntelligence,
                )
                "cloud_ai" -> CloudAiCard(
                    activePlanDay   = recommendedDay,
                    history         = state.history,
                    lastWorkoutId   = state.history.firstOrNull()?.id,
                    goalMode        = state.settings.goalMode,
                    sessionsPerWeek = sessionsPerWeek,
                    adherencePct    = adherencePct,
                    weeklyGoalDays  = state.settings.weeklyGoalDays,
                    prTrend         = prTrend,
                    readiness       = readiness,
                    displayName     = state.settings.cloudAiDisplayName.ifBlank { "Cloud AI" },
                    modelName       = state.settings.cloudAiModelName,
                    baseUrl         = state.settings.cloudAiBaseUrl,
                    apiFormat       = state.settings.cloudAiApiFormat,
                    providerPreset  = state.settings.cloudAiProviderPreset,
                    progressionPolicy = progressionInsightPolicy,
                    onSwitchToBuiltin = {
                        vm.mutateSettingsAsync { it.copy(intelligenceMode = "builtin") }
                    },
                    onOpenTrainingIntelligence = onOpenTrainingIntelligence,
                )
                else -> TrainingIntelligenceCard(
                    activePlanName = activePlan?.name,
                    sessionsPerWeek = sessionsPerWeek,
                    adherencePct   = adherencePct,
                    recommendedDay = recommendedDay,
                    history        = state.history,
                    weightUnit     = state.settings.weightUnit,
                    progressionPolicies = progressionPolicySnapshot,
                    nowEpochMs = nowEpochMs,
                    goalMode = state.settings.goalMode,
                    bodyweightKg = latestBodyweight,
                    onOpenInsights = onOpenProgramInsights,
                    onOpenTrainingIntelligence = onOpenTrainingIntelligence,
                )
            }
        }
        // Body Weight card — compact full-width row
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(IronLogRadius.lg.dp))
                    .background(c.card)
                    .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
                    .clickable(onClick = onOpenBodyWeight)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(10.dp)) {
                    Icon(Icons.Outlined.MonitorWeight, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Column(verticalArrangement = appSpacedBy(1.dp)) {
                        Text(
                            "Body weight",
                            color = c.muted,
                            fontSize = IronLogType.eyebrow.fontSize.sp,
                            fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                            letterSpacing = 0.sp,
                        )
                        val weightText = latestBodyweight?.takeIf { it > 0.0 }
                            ?.let { formatWeightFromKg(it, state.settings.weightUnit) }
                            ?: "-- ${state.settings.weightUnit}"
                        Text(
                            weightText,
                            color = c.text,
                            fontSize = IronLogType.title.fontSize.sp,
                            fontWeight = FontWeight(IronLogType.display.fontWeight),
                            letterSpacing = (-0.5).sp,
                        )
                        latestBodyweightDate?.let { date ->
                            Text("Logged $date", color = c.muted, fontSize = IronLogType.micro.fontSize.sp)
                        }
                    }
                }
                weeklyWeightDelta?.let { delta ->
                    if (delta.isFinite() && kotlin.math.abs(delta) >= 0.05) {
                        val sign = if (delta >= 0) "+" else "−"
                        Text(
                            "$sign${formatWeightFromKg(kotlin.math.abs(delta), state.settings.weightUnit)} wk",
                            color = when (homeWeightTrend(latestBodyweight, delta, goalWeight)) {
                                HomeWeightTrend.TOWARD_GOAL -> c.success
                                HomeWeightTrend.AWAY_FROM_GOAL -> c.warning
                                HomeWeightTrend.NEUTRAL -> c.muted
                            },
                            fontSize = IronLogType.meta.fontSize.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        // Athlete profile summary card
        item {
            AthleteProfileCard(
                totalSessions = state.history.size,
                onOpen = onOpenTrainingIntelligence,
            )
        }
        if (gamState.unlockedBadges.isNotEmpty()) {
            item { MilestonesCard(unlocked = gamState.unlockedBadges.toSet(), onOpen = onOpenStatusWindow) }
        }
    }
}

internal fun showDailyProofAction(status: DailyProofStatus): Boolean =
    status == DailyProofStatus.SETUP || status == DailyProofStatus.RECOVER_SMART

internal data class DailyProofVisualSpec(
    val slotWidthDp: Int,
    val slotHeightDp: Int,
    val imageSizeDp: Int,
)

internal fun dailyProofVisualSpec(availableWidthDp: Float): DailyProofVisualSpec = when {
    availableWidthDp < 340f -> DailyProofVisualSpec(slotWidthDp = 72, slotHeightDp = 88, imageSizeDp = 64)
    availableWidthDp < 420f -> DailyProofVisualSpec(slotWidthDp = 80, slotHeightDp = 96, imageSizeDp = 72)
    else -> DailyProofVisualSpec(slotWidthDp = 88, slotHeightDp = 104, imageSizeDp = 80)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DailyProofCard(
    gamState: com.ironlog.app.ui.viewmodel.GamificationUiState,
    onPrimaryAction: (() -> Unit)?,
    onOpenLedger: () -> Unit,
) {
    val c = useTheme()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(IronLogRadius.xl.dp)).background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.xl.dp)).appPadding(14.dp),
        verticalArrangement = appSpacedBy(8.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val visualSpec = dailyProofVisualSpec(maxWidth.value)
            Row(
                Modifier.fillMaxWidth().heightIn(min = visualSpec.slotHeightDp.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = appSpacedBy(4.dp),
                ) {
                    Text("Daily proof", color = c.muted, fontSize = 12.sp, letterSpacing = 0.sp)
                    Text(gamState.dailyProofHeadline, color = c.text, fontSize = 16.sp, lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(gamState.dailyProofDetail, color = c.subtext, fontSize = 13.sp, lineHeight = 18.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.width(visualSpec.slotWidthDp.dp).height(visualSpec.slotHeightDp.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = ForgeFoxExpression.fromId(gamState.foxExpressionId).drawableRes,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(visualSpec.imageSizeDp.dp),
                    )
                }
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = appSpacedBy(2.dp),
        ) {
            Text("${gamState.rank} · Level ${gamState.level}", color = c.subtext, fontSize = 12.sp)
            TextButton(onClick = onOpenLedger, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    if (gamState.dailyStreakDays > 0) "${gamState.dailyStreakDays}d streak · Ledger" else "Open Ledger",
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (showDailyProofAction(gamState.dailyProofStatus)) {
            Button(enabled = onPrimaryAction != null, onClick = { onPrimaryAction?.invoke() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(gamState.dailyProofPrimaryActionLabel)
            }
        }
    }
}

@Composable
private fun ThisWeekDayChips(
    planDays: List<com.ironlog.app.ui.model.UiPlanDay>,
    history: List<HistoryEntry>,
    nowEpochMs: Long,
) {
    val c = useTheme()
    val now = Instant.ofEpochMilli(nowEpochMs)

    Column(verticalArrangement = appSpacedBy(8.dp)) {
        Text(
            "This week",
            color = c.muted,
            fontSize = IronLogType.eyebrow.fontSize.sp,
            fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
            letterSpacing = 0.sp,
        )
        LazyRow(horizontalArrangement = appSpacedBy(8.dp)) {
            lazyItems(planDays) { day ->
                val hit = com.ironlog.app.domain.gamification.hasPlanDayProofThisWeek(history, day.id, day.name, now)
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (hit) c.accent.copy(alpha = 0.18f) else c.surface)
                        .border(1.dp, if (hit) c.accent else c.cardBorder, CircleShape)
                        .appPadding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.name,
                        color = if (hit) c.accent else c.subtext,
                        fontWeight = if (hit) FontWeight.Bold else FontWeight.Medium,
                        fontSize = IronLogType.meta.fontSize.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}


private fun timeGreeting(): String {
    val hour = java.time.LocalTime.now().hour
    return when {
        hour < 5  -> "Good night"
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        hour < 22 -> "Good evening"
        else      -> "Good night"
    }
}

// FIXED: 8 — context-aware subtitle based on streak/recency
private fun streakContextSubtitle(streak: Int, lastWorkoutDate: String?): String {
    if (streak >= 3) return "$streak-day training streak"
    val iso = lastWorkoutDate?.substringBefore('T') ?: return timeGreeting()
    val days = runCatching {
        ChronoUnit.DAYS.between(LocalDate.parse(iso), LocalDate.now()).toInt()
    }.getOrDefault(-1)
    return when (days) {
        0    -> "Training recorded today"
        1    -> "Pick up where you left off"
        in 2..3 -> "$days days since last workout"
        in 4..7 -> "$days days since your last workout"
        else -> timeGreeting()
    }
}

@Composable
private fun ActiveWorkoutTimerText(startMs: Long, c: IronLogThemeTokens) {
    var elapsedSeconds by remember(startMs) {
        mutableLongStateOf(
            if (startMs > 0L) (System.currentTimeMillis() - startMs) / 1000L else 0L
        )
    }
    LaunchedEffect(startMs) {
        if (startMs > 0L) {
            while (true) {
                elapsedSeconds = (System.currentTimeMillis() - startMs) / 1000L
                delay(1000)
            }
        }
    }
    val timerText = remember(elapsedSeconds) {
        val s = elapsedSeconds
        val m = s / 60; val h = m / 60
        if (h > 0) "$h:${(m % 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}"
        else "${m.toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}"
    }
    Text(timerText, color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.body.fontSize.sp)
}

internal fun homePlanDaysByRecovery(
    planDays: List<UiPlanDay>,
    readiness: Map<String, Double>?,
    suggestionEngine: WorkoutSuggestionEngine,
): List<UiPlanDay>? {
    if (planDays.size <= 1) return planDays
    if (readiness == null) return null
    val bestIndex = suggestionEngine.suggestDayIndex(readiness, planDays.map { day -> day.exercises.map { it.name } })
    return listOf(planDays[bestIndex]) + planDays.filterIndexed { index, _ -> index != bestIndex }
}

internal fun homeWorkoutHeading(
    activeWorkoutId: String?,
    activeWorkoutDayName: String?,
    planDays: List<UiPlanDay>,
    recommendedDayId: String?,
    recommendationPending: Boolean = false,
): String = when {
    !activeWorkoutId.isNullOrBlank() -> activeWorkoutDayName?.takeIf(String::isNotBlank) ?: "Workout in progress"
    recommendationPending -> "Your strength session"
    else -> (planDays.firstOrNull { it.id == recommendedDayId } ?: planDays.firstOrNull())
        ?.name?.takeIf(String::isNotBlank) ?: "Your strength session"
}

@Composable
internal fun StartWorkoutCard(
    goalModeLabel: String,
    activePlanName: String,
    avgDurationMin: Int,
    planDays: List<UiPlanDay> = emptyList(),
    recommendedDayId: String? = null,
    recoveryBlurb: String? = null,
    history: List<HistoryEntry> = emptyList(),
    pbKeys: Set<String> = emptySet(),
    onClick: () -> Unit = {},
    onStartDay: (dayId: String) -> Unit = {},
    onStartEmptyWorkout: () -> Unit = {},
    onBrowsePrograms: () -> Unit = {},
    activeWorkoutId: String? = null,
    activeWorkoutDayName: String? = null,
    activeWorkoutStartMs: Long = 0L,
    onResumeWorkout: () -> Unit = {},
    onDiscardWorkout: () -> Unit = {},
    recoverySummary: String? = null,
    live: com.ironlog.app.services.ActiveWorkoutLive = com.ironlog.app.services.ActiveWorkoutLive(),
    motionAllowed: Boolean = false,
    recommendationPending: Boolean = false,
) {
    val c = useTheme()
    // The persisted identity survives empty/freestyle sessions with no day label or timer yet.
    val isWorkoutActive = !activeWorkoutId.isNullOrBlank()
    val recommendedDay = if (recommendationPending) null else planDays.firstOrNull { it.id == recommendedDayId } ?: planDays.firstOrNull()
    val primaryEnabled = isWorkoutActive || !recommendationPending
    var showOtherDays by rememberSaveable(activePlanName) { mutableStateOf(false) }
    val effects by WorkoutIslandPrefs.settings(androidx.compose.ui.platform.LocalContext.current).collectAsStateWithLifecycle()
    val visible = com.ironlog.app.navigation.LocalTabPageIsCurrent.current
    val motionAllowed = motionAllowed && visible
    val pressAllowed = motionAllowed && (if (isWorkoutActive) WorkoutEffect.ACTIVE_PRESS else WorkoutEffect.IDLE_PRESS) in effects.motion
    val morphAllowed = motionAllowed && WorkoutEffect.ACTIVE_TRANSITION in effects.motion
    val shine = (if (isWorkoutActive) WorkoutEffect.ACTIVE_SHINE else WorkoutEffect.IDLE_SHINE) in effects.motion
    val border = WorkoutEffect.ACTIVE_BORDER in effects.motion
    val pulse = WorkoutEffect.ACTIVE_PULSE in effects.motion
    val fill = WorkoutEffect.ACTIVE_FILL in effects.motion
    val tilt = com.ironlog.app.ui.components.rememberTiltSource(
        enabled = motionAllowed && shine &&
            com.ironlog.app.ui.theme.LocalCardShineEnabled.current,
    )
    val perimeter = rememberHomeCardPerimeter(live, motionAllowed, border, pulse)
    val cardShape = RoundedCornerShape(IronLogRadius.xl.dp)
    val primaryPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val iconPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .pressDepth(primaryPress, pressAllowed, pressedScale = 0.99f)
            .clip(cardShape)
            .background(c.card)
            .then(if (shine) Modifier.workoutCardShine(c.accent, tilt, motionAllowed, idle = !isWorkoutActive) else Modifier)
            .then(if (!isWorkoutActive && motionAllowed && WorkoutEffect.IDLE_GLINT in effects.motion) {
                Modifier.workoutTouchGlint(primaryPress, iconPress, c.accent)
            } else Modifier)
            .then(if (isWorkoutActive && fill) Modifier.workoutProgressFill(c.accent) { perimeter.progress.value }
                else Modifier)
            .then(
                if (isWorkoutActive && (border || pulse)) {
                    // One perimeter, two meanings: planned-set progress, or the rest draining (CLAUDE motion pass).
                    Modifier.workoutPerimeter(
                        fraction = { perimeter.fraction() },
                        color = if (perimeter.resting) c.success else c.accent,
                        trackColor = c.accent.copy(alpha = 0.18f),
                        cornerRadius = IronLogRadius.xl.dp,
                        cue = { if (motionAllowed) perimeter.cue.value else 0f },
                        ripple = { if (motionAllowed && pulse) perimeter.ripple.value else 0f },
                        showLine = border,
                    )
                } else {
                    Modifier.border(1.dp, c.accent.copy(alpha = 0.35f), cardShape)
                },
            ),
    ) {
        Column(
            Modifier
                .then(if (morphAllowed) Modifier.animateContentSize(androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)) else Modifier)
                .appPadding(16.dp),
            verticalArrangement = appSpacedBy(12.dp),
        ) {
            // One header/action row; no empty row between the eyebrow and plan name.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.animation.AnimatedContent(
                    targetState = isWorkoutActive,
                    transitionSpec = { homeCardStateTransition(morphAllowed) },
                    modifier = Modifier.weight(1f),
                    label = "cardEyebrow",
                ) { active ->
                    Text(
                        if (active) "Active workout" else "Today's workout",
                        color = c.subtext,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                    )
                }
                Box(
                    Modifier
                        .pressDepth(iconPress, pressAllowed, pressedScale = 0.9f)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = 0.12f))
                        .border(1.dp, c.accent.copy(alpha = 0.20f), CircleShape)
                        .clickable(enabled = primaryEnabled, interactionSource = iconPress, indication = androidx.compose.material3.ripple()) {
                            if (isWorkoutActive) onResumeWorkout() else onClick()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Start transition: the play glyph morphs (scale + fade) into the active indicator.
                    androidx.compose.animation.AnimatedContent(
                        targetState = isWorkoutActive,
                        transitionSpec = { homeCardIconMorph(morphAllowed) },
                        label = "cardIconMorph",
                    ) { active ->
                        Icon(
                            if (active) Icons.Outlined.Loop else Icons.Outlined.PlayArrow,
                            contentDescription = if (active) "Resume workout" else "Start workout",
                            tint = if (primaryEnabled) c.accent else c.muted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // Plan / workout name + badges row
            Column(verticalArrangement = appSpacedBy(6.dp)) {
                Text(
                    homeWorkoutHeading(activeWorkoutId, activeWorkoutDayName, planDays, recommendedDayId, recommendationPending),
                    color = c.text,
                    fontWeight = FontWeight(IronLogType.display.fontWeight),
                    fontSize = 24.sp,
                    lineHeight = 30.sp,
                    letterSpacing = (-0.5).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isWorkoutActive && activePlanName.isNotBlank()) {
                    Text(activePlanName, color = c.subtext, fontSize = IronLogType.body.fontSize.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                FlowRow(
                    horizontalArrangement = appSpacedBy(8.dp),
                    verticalArrangement = appSpacedBy(6.dp),
                ) {
                    if (isWorkoutActive) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(IronLogRadius.full.dp))
                                .background(c.success.copy(alpha = 0.18f))
                                .appPadding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            // FIXED: 1
                            Text("In progress", color = c.success, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                        }
                        ActiveWorkoutTimerText(activeWorkoutStartMs, c)
                        // Numeric twin of the draining perimeter, so the line is never the only rest signal.
                        (perimeter.restText ?: perimeter.restPausedText)?.let { rest ->
                            Text(rest, color = if (perimeter.resting) c.success else c.subtext,
                                fontWeight = FontWeight.Bold, fontSize = IronLogType.meta.fontSize.sp)
                        }
                        if (live.progress.planned > 0) {
                            Text("${live.progress.done}/${live.progress.planned} sets", color = c.subtext,
                                fontSize = IronLogType.meta.fontSize.sp)
                        }
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(IronLogRadius.full.dp))
                                .background(c.accent.copy(alpha = 0.14f))
                                .appPadding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(goalModeLabel, color = c.accent, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                        }
                        if (recommendationPending) {
                            Text("Checking recovery…", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                        } else if (recommendedDay != null) {
                            Text("${recommendedDay.exercises.size} exercises" + if (avgDurationMin > 0) " · avg ${avgDurationMin}m" else "", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                        }
                    }
                }
            }

            if (isWorkoutActive) {
                // Resume CTA
                Box(
                    Modifier
                        .pressDepth(primaryPress, pressAllowed)
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(IronLogRadius.md.dp))
                        .background(c.accent)
                        .clickable(interactionSource = primaryPress, indication = androidx.compose.material3.ripple(), onClick = onResumeWorkout)
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Resume workout", color = c.textOnAccent, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.button.fontSize.sp, letterSpacing = 0.sp)
                }
                // Discard stale workout — clears stuck state after a crash
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(IronLogRadius.sm.dp))
                        .border(1.dp, c.danger.copy(alpha = 0.30f), RoundedCornerShape(IronLogRadius.sm.dp))
                        .clickable(onClick = onDiscardWorkout)
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Discard workout", color = c.danger, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.micro.fontSize.sp, letterSpacing = 0.sp)
                }
            } else if (planDays.isNotEmpty()) {
                // Recovery blurb — shown when engine has a recommendation
                if (recoveryBlurb != null) {
                    HomeRecoveryNotice(recoverySummary, recoveryBlurb)
                }

                Button(
                    enabled = !recommendationPending,
                    onClick = onClick,
                    interactionSource = primaryPress,
                    modifier = Modifier.pressDepth(primaryPress, pressAllowed).fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(IronLogRadius.md.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.textOnAccent),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text("Start workout", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                if (planDays.size > 1) {
                    TextButton(onClick = { showOtherDays = !showOtherDays },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .semantics { stateDescription = if (showOtherDays) "Expanded" else "Collapsed" }) {
                        Text(if (showOtherDays) "Hide other days" else "Start another day · ${planDays.size} days", color = c.subtext)
                    }
                }
                InlineDisclosure(expanded = showOtherDays && planDays.size > 1) {
                LazyRow(
                    horizontalArrangement = appSpacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    lazyItems(planDays, key = { it.id }) { day ->
                        val isRecommended = day.id == recommendedDayId
                        val borderColor = if (isRecommended) c.accent else c.cardBorder
                        val cardBg = if (isRecommended) c.accent.copy(alpha = 0.14f) else c.surface

                        Box(
                            Modifier
                                .width(146.dp)
                                .heightIn(min = 64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardBg)
                                .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
                                .semantics { if (isRecommended) stateDescription = "Recommended for today" }
                                .clickable { onStartDay(day.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                modifier = Modifier.appPadding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = appSpacedBy(4.dp),
                            ) {
                                Text(
                                    day.name.uppercase(),
                                    color = if (isRecommended) c.accent else c.text,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    letterSpacing = 0.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${day.exercises.size} exercises",
                                    color = c.subtext,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    letterSpacing = 0.1.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                }
                // Quick-start without plan
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(IronLogRadius.sm.dp))
                        .border(1.dp, c.accent.copy(alpha = 0.13f), RoundedCornerShape(IronLogRadius.sm.dp))
                        .clickable(onClick = onStartEmptyWorkout)
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(5.dp)) {
                        Icon(Icons.Outlined.Add, null, tint = c.muted, modifier = Modifier.size(12.dp))
                        // FIXED: 1
                        Text("Start without a plan", color = c.muted, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(IronLogRadius.md.dp))
                        .background(c.accent)
                        .clickable(onClick = onStartEmptyWorkout)
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // FIXED: 1
                    Text("Start empty workout", color = c.textOnAccent, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.button.fontSize.sp, letterSpacing = 0.sp)
                }
                TextButton(onClick = onBrowsePrograms, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Browse programs", color = c.text, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                }
            }
        }
    }
}

@Composable
private fun HomeStatsRow(sessions: Int, avgDurationMin: Int) {
    val c = useTheme()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(IronLogRadius.lg.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
            .appPadding(vertical = 18.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeStatMetric(sessions.toString(), "Sessions · 30 days")
        Box(Modifier.width(1.dp).height(36.dp).background(c.faint))
        HomeStatMetric(if (avgDurationMin > 0) "${avgDurationMin}m" else "--", "Avg min · 30 days")
    }
}

@Composable
private fun HomeStatMetric(value: String, label: String) {
    val c = useTheme()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = c.text,
            fontWeight = FontWeight(IronLogType.display.fontWeight),
            fontSize = IronLogType.title.fontSize.sp,
        )
        Text(
            label,
            color = c.muted,
            fontSize = IronLogType.eyebrow.fontSize.sp,
            fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
            letterSpacing = 0.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainingIntelligenceCard(
    activePlanName: String?,
    sessionsPerWeek: Int,
    adherencePct: Int,
    recommendedDay: UiPlanDay?,
    history: List<HistoryEntry>,
    weightUnit: String,
    progressionPolicies: ProgressionPolicySnapshot,
    nowEpochMs: Long,
    goalMode: String = "hypertrophy",
    bodyweightKg: Double? = null,
    onOpenInsights: () -> Unit,
    onOpenTrainingIntelligence: () -> Unit,
) {
    val c = useTheme()
    val cardBg = c.accent.copy(alpha = 0.10f)
    val accentBorder = c.accent.copy(alpha = 0.35f)
    val nextLabel = activePlanName?.let { name -> "Your next session from \"$name\" is ready." }
        ?: "Build adaptive targets around your schedule."

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(IronLogRadius.lg.dp))
            .background(cardBg)
            .border(1.dp, accentBorder, RoundedCornerShape(IronLogRadius.lg.dp))
            .appPadding(16.dp),
        verticalArrangement = appSpacedBy(10.dp),
    ) {
        // Eyebrow
        Text(
            "Training intelligence",
            color = c.muted,
            fontSize = IronLogType.eyebrow.fontSize.sp,
            fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
            letterSpacing = 0.sp,
        )
        // Dynamic headline
        Text(
            nextLabel,
            color = c.text,
            fontSize = IronLogType.section.fontSize.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = IronLogType.section.lineHeight.sp,
        )
        // Subtext
        Text(
            "Log workouts so your targets can adapt to your progress.",
            color = c.muted,
            fontSize = IronLogType.meta.fontSize.sp,
        )
        // Stats row
        Text(
            "$sessionsPerWeek sessions/wk · $adherencePct% adherence",
            color = c.subtext,
            fontSize = IronLogType.micro.fontSize.sp,
            fontWeight = FontWeight.Medium,
        )
        val suggestions = remember(recommendedDay, history, progressionPolicies, nowEpochMs, goalMode, bodyweightKg) {
            buildAdaptiveTargets(recommendedDay, history, progressionPolicies, nowEpochMs, goalMode, bodyweightKg)
        }
        if (suggestions.isNotEmpty()) {
            Column(verticalArrangement = appSpacedBy(8.dp)) {
                suggestions.forEach { s ->
                    val presentation = adaptiveTargetPresentation(s, weightUnit)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = appSpacedBy(4.dp)) {
                        Text(
                            presentation.recommendation,
                            color = c.subtext,
                            fontSize = IronLogType.meta.fontSize.sp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = appSpacedBy(6.dp),
                            verticalArrangement = appSpacedBy(4.dp),
                        ) {
                            Text(
                                presentation.provenance,
                                color = c.muted,
                                fontSize = 12.sp,
                            )
                            presentation.statusLabel?.let { status ->
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(IronLogRadius.full.dp))
                                        .background(c.warning.copy(alpha = 0.12f))
                                        .border(1.dp, c.warning.copy(alpha = 0.45f), RoundedCornerShape(IronLogRadius.full.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        status,
                                        color = c.warning,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // CTA row
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Outline CTA button
            Box(
                Modifier
                    .border(1.dp, c.accent, RoundedCornerShape(IronLogRadius.full.dp))
                    .clickable(onClick = onOpenInsights)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    "OPEN PROGRAM INSIGHTS →",
                    color = c.accent,
                    fontSize = IronLogType.meta.fontSize.sp,
                    fontWeight = FontWeight(IronLogType.button.fontWeight),
                )
            }
        }
        // Recommended plan link
        Text(
            "✦ Open training intelligence →",
            color = c.accent,
            fontSize = IronLogType.meta.fontSize.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onOpenTrainingIntelligence),
        )
    }
}

internal data class AdaptiveTarget(
    val name: String,
    val advice: ProgressionAdvice?,
    val policy: ResolvedProgressionPolicy,
    val plateau: Boolean,
)

internal data class AdaptiveTargetPresentation(
    val recommendation: String,
    val provenance: String,
    val statusLabel: String?,
)

internal fun adaptiveTargetPresentation(
    target: AdaptiveTarget,
    weightUnit: String,
): AdaptiveTargetPresentation {
    val recommendation = when (target.advice?.action) {
        ProgressionAction.ADD_LOAD ->
            "${target.name} → ${formatWeightFromKg(target.advice.weightKg, weightUnit)} × ${target.advice.reps}"
        ProgressionAction.ADD_REPS -> "${target.name} → ${target.advice.reps} reps at the same load"
        ProgressionAction.HOLD -> "${target.name} → Hold the current target"
        null -> "${target.name} → Build to a working weight"
    }
    return AdaptiveTargetPresentation(
        recommendation = recommendation,
        provenance = "${target.policy.label} · ${target.policy.source.label}",
        statusLabel = if (target.plateau) "Plateau" else null,
    )
}

internal fun buildAdaptiveTargets(
    day: UiPlanDay?,
    history: List<HistoryEntry>,
    policies: ProgressionPolicySnapshot,
    nowEpochMs: Long = System.currentTimeMillis(),
    goalMode: String? = null,
    bodyweightKg: Double? = null,
): List<AdaptiveTarget> {
    if (day == null) return emptyList()
    val now = Instant.ofEpochMilli(nowEpochMs)
    val eligibleSessions = history.mapNotNull { session ->
        com.ironlog.app.domain.gamification.parseHistoryInstant(session.date)
            ?.takeIf { !it.isAfter(now) }?.let { session to it }
    }.sortedWith(compareByDescending<Pair<HistoryEntry, Instant>> { it.second }.thenBy { it.first.id })
        .distinctBy { it.first.id }
        .map { it.first }
    return day.exercises.take(3).map { ex ->
        val policy = com.ironlog.app.domain.intelligence.ProgressionPolicyResolver.goalAdjusted(
            policies.forPlanExercise(ex.id), goalMode, com.ironlog.app.domain.intelligence.isCompoundExercise(ex.name))
        val trend = com.ironlog.app.domain.intelligence.LiftTrendEngine.trend(history, ex.exerciseId, ex.name, now, bodyweightKg = bodyweightKg)
        fun matches(hx: com.ironlog.app.ui.model.HistoryExercise): Boolean =
            (ex.exerciseId.isNotBlank() && hx.exerciseId == ex.exerciseId) || hx.name.equals(ex.name, ignoreCase = true)
        val performances = eligibleSessions.mapNotNull { session ->
            val rows = session.exercises.filter(::matches)
            val row = rows.firstOrNull { hx -> hx.sets.any { com.ironlog.app.domain.training.TrainingSetPolicy.isValidWorkingSet(hx, it) } }
            row?.let { session to it }
        }
        val matchingSession = performances.firstOrNull()?.first
        val matchingHistory = performances.firstOrNull()?.second
        val workingSets = matchingHistory?.sets.orEmpty().filter { set ->
            matchingHistory != null && com.ironlog.app.domain.training.TrainingSetPolicy.isValidWorkingSet(matchingHistory, set)
        }
        // One best eligible estimate per distinct session, then compare oldest to newest.
        // Timed/bodyweight/assisted sets and invalid loads cannot become load-based plateau evidence.
        val recentE1rm = eligibleSessions.filter { session -> session.exercises.any(::matches) }
            .take(3).mapNotNull { session ->
            session.exercises.filter(::matches).flatMap { hx ->
                hx.sets.mapNotNull { com.ironlog.app.domain.training.TrainingSetPolicy.estimatedOneRm(hx, it) }
            }.maxOrNull()
        }.asReversed()
        val plateau = (recentE1rm.size == 3 && recentE1rm.zipWithNext().all { (a, b) -> b <= a + 0.25 }) ||
            trend.state == com.ironlog.app.domain.intelligence.LiftTrendState.STALLED ||
            trend.state == com.ironlog.app.domain.intelligence.LiftTrendState.REGRESSING
        if (workingSets.isEmpty()) {
            AdaptiveTarget(ex.name, advice = null, policy = policy, plateau = false)
        } else {
            val ghostSets = workingSets.map { set ->
                com.ironlog.app.ui.state.GhostSet(
                    weight = set.weight,
                    reps = set.reps,
                    type = set.type,
                    rpe = set.rpe,
                    rir = set.rir,
                )
            }
            val advice = ProgressionRecommendationEngine.recommend(
                previous = ghostSets,
                trackingType = matchingHistory?.trackingType ?: ex.trackingType,
                targetSets = ex.sets,
                targetReps = parseRepTarget(ex.reps, 8),
                repTarget = com.ironlog.app.domain.training.RepTarget.forTracking(ex.reps.toString(), matchingHistory?.trackingType ?: ex.trackingType),
                sourceDate = matchingSession?.date,
                policy = policy,
                trend = trend,
            )
            AdaptiveTarget(
                name = ex.name,
                advice = advice,
                policy = policy,
                plateau = plateau,
            )
        }
    }
}

fun getStreak(history: List<HistoryEntry>): Int {
    if (history.isEmpty()) return 0
    val days = history.map { it.date.substringBefore('T') }.toSet().sortedDescending()
    val today = LocalDate.now().toString()
    val yesterday = LocalDate.now().minusDays(1).toString()
    if (days.first() != today && days.first() != yesterday) return 0
    var streak = 0
    var prev = LocalDate.parse(days.first())
    for (d in days) {
        val cur = LocalDate.parse(d)
        val diff = java.time.Duration.between(cur.atStartOfDay(), prev.atStartOfDay()).toDays()
        if (diff <= 1) { streak++; prev = cur } else break
    }
    return streak
}

@Composable
private fun WeeklySummaryCard(
    sessions: Int,
    sets: Int,
    volumeKg: Int,
    weightUnit: String,
    streak: Int,
    goalDays: Int,
    goalStreak: Int,
    onShare: () -> Unit,
) {
    val c = useTheme()
    val displayVol = if (weightUnit == "lbs") (volumeKg * 2.2046226218).roundToInt() else volumeKg
    val volStr = if (displayVol >= 1000) "%.1fk".format(displayVol / 1000.0) else displayVol.toString()
    val progress = (sessions.toFloat() / goalDays.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(IronLogRadius.lg.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
            .appPadding(16.dp),
        verticalArrangement = appSpacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Weekly summary", color = c.muted, fontSize = IronLogType.eyebrow.fontSize.sp, fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = 0.sp)
            TextButton(onClick = onShare) { Text("Share", color = c.text, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold) }
        }
        Text("Weekly goal: $sessions / $goalDays sessions · $goalStreak-week goal streak", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = c.accent, trackColor = c.faint)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = appSpacedBy(0.dp)) {
            SummaryStatPill("Workouts", sessions.toString(), Modifier.weight(1f))
            SummaryStatPill("Sets", sets.toString(), Modifier.weight(1f))
            SummaryStatPill("Volume", "$volStr $weightUnit", Modifier.weight(1f))
            SummaryStatPill("Day streak", "$streak d", Modifier.weight(1f))
        }
    }
}

@Composable
private fun SummaryStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    val c = useTheme()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = appSpacedBy(2.dp)) {
        Text(value, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.section.fontSize.sp)
        Text(label, color = c.muted, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = 0.5.sp)
    }
}

@Composable
private fun AthleteProfileCard(totalSessions: Int, onOpen: () -> Unit) {
    val c = useTheme()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(IronLogRadius.lg.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
            .clickable(onClick = onOpen)
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = appSpacedBy(4.dp)) {
            Text("Training profile", color = c.muted, fontSize = IronLogType.eyebrow.fontSize.sp, fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = 0.sp)
            Text("Program intelligence", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.section.fontSize.sp)
            Text("$totalSessions lifetime logged sessions", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
        }
        Text("→", color = c.accent, fontSize = IronLogType.title.fontSize.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MilestonesCard(unlocked: Set<String>, onOpen: () -> Unit) {
    val c = useTheme()
    val grades = IronGrade.entries.filter { it != IronGrade.UNCALIBRATED && it.label in unlocked }
    val achievements = BadgeDefinitions.all.filter { it.id in unlocked }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(IronLogRadius.lg.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
            .clickable(onClick = onOpen)
            .appPadding(16.dp),
        verticalArrangement = appSpacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Milestones", color = c.muted, fontSize = IronLogType.eyebrow.fontSize.sp, fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = 0.sp)
            TextButton(onClick = onOpen) {
                Text("${grades.size + achievements.size} earned →", color = c.accent, fontSize = IronLogType.meta.fontSize.sp)
            }
        }
        // CLAUDE-PHONE-011 (phone pass): intrinsic row height + fillMaxHeight tiles, so a two-line title
        // ("Muscle Memory") sets one shared height instead of one tile growing alone.
        Row(Modifier.horizontalScroll(rememberScrollState()).height(androidx.compose.foundation.layout.IntrinsicSize.Max),
            horizontalArrangement = appSpacedBy(10.dp)) {
            grades.forEach { grade -> HomeGradeMilestone(grade) }
            achievements.forEach { badge -> HomeAchievementMilestone(badge) }
        }
    }
}

@Composable
private fun HomeGradeMilestone(grade: IronGrade) {
    val c = useTheme()
    val accent = ironGradeColor(grade.label)
    Column(
        Modifier
            .width(108.dp)
            .heightIn(min = HOME_MILESTONE_MIN_HEIGHT) // CLAUDE-PHONE-011: grows for long labels, never clips
            .fillMaxHeight()
            .clip(RoundedCornerShape(IronLogRadius.md.dp))
            .background(c.card)
            .border(1.dp, accent.copy(alpha = 0.36f), RoundedCornerShape(IronLogRadius.md.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = appSpacedBy(6.dp),
    ) {
        IronGradeBadge(rank = grade.label, accent = accent, modifier = Modifier.size(58.dp))
        Text("${grade.label} grade", color = c.text, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun HomeAchievementMilestone(badge: com.ironlog.app.domain.badges.BadgeDefinition) {
    val c = useTheme()
    Column(
        Modifier
            .width(108.dp)
            .heightIn(min = HOME_MILESTONE_MIN_HEIGHT) // CLAUDE-PHONE-011: grows for long labels, never clips
            .fillMaxHeight()
            .clip(RoundedCornerShape(IronLogRadius.md.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.md.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = appSpacedBy(6.dp),
    ) {
        AchievementBadge(definition = badge, unlocked = true, modifier = Modifier.size(56.dp))
        Text(badge.title, color = c.text, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/**
 * CLAUDE-PHONE-001: the same 30-day qualifying set the Home session count always used (CreditedProof eligibility,
 * unparseable dates excluded). Eligibility is unchanged; the average now uses this set too.
 */
internal fun homeRecentQualifyingSessions(
    history: List<com.ironlog.app.ui.model.HistoryEntry>,
    now: Instant,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<com.ironlog.app.ui.model.HistoryEntry> {
    val windowStart = now.minusSeconds(30L * 86400)
    return history.filter { entry ->
        val at = com.ironlog.app.domain.gamification.parseHistoryInstant(entry.date) ?: return@filter false
        com.ironlog.app.domain.gamification.CreditedProof.qualifies(entry, now, zoneId) && !at.isBefore(windowStart)
    }
}

/** Mean duration in whole minutes over [sessions] with a positive duration; 0 means unavailable ("--"). */
internal fun homeAverageMinutes(sessions: List<com.ironlog.app.ui.model.HistoryEntry>): Int {
    val timed = sessions.filter { it.duration > 0 }
    if (timed.isEmpty()) return 0
    return (timed.sumOf { it.duration.toLong() }.toDouble() / timed.size / 60.0).roundToInt().coerceAtLeast(1)
}

/** Duration estimate for one plan day from that day's own logged sessions (latest ten); 0 hides the estimate. */
internal fun homePlanDayAverageMinutes(history: List<com.ironlog.app.ui.model.HistoryEntry>, planDayId: String?): Int {
    if (planDayId.isNullOrBlank()) return 0
    return homeAverageMinutes(history.filter { it.planDayUid == planDayId }.take(10))
}

/** Shared floor for Home milestone tiles: badge + two micro lines + padding. */
internal val HOME_MILESTONE_MIN_HEIGHT = 118.dp
