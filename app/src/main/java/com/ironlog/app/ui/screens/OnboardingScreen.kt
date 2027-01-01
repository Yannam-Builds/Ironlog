package com.ironlog.app.ui.screens

import com.ironlog.app.data.seed.forStarterSchedule
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.appPadding

import androidx.activity.compose.BackHandler
import com.ironlog.app.data.model.FullPlanObject
import com.ironlog.app.data.seed.PROGRAM_TEMPLATES
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.seed.toPlanObject
import com.ironlog.app.domain.gamification.BaselineCalibrationEngine
import com.ironlog.app.ui.screens.onboarding.OnboardingDraft
import com.ironlog.app.ui.screens.onboarding.buildOnboardingTrainingProfilePreview
import com.ironlog.app.ui.screens.onboarding.onboardingCalibrationFromDraft
import com.ironlog.app.ui.screens.onboarding.OnboardingViewModel
import com.ironlog.app.ui.screens.onboarding.unclaimedBaselineDraft
import com.ironlog.app.ui.screens.onboarding.steps.*
import kotlinx.coroutines.launch
import com.ironlog.app.ui.screens.onboarding.OnboardingFlowHeader
import com.ironlog.app.ui.screens.onboarding.quickStartSummary
import com.ironlog.app.ui.screens.onboarding.rememberOnboardingMotion

/**
 * Root onboarding composable — 10-screen IronLog setup flow.
 * Explicit navigation and a final retry-safe completion step.
 * [onComplete] receives the captured draft and optional starter plan for atomic save.
 */
@Composable
fun OnboardingScreen(
    onComplete: suspend (OnboardingDraft, FullPlanObject?) -> Unit,
    vm: OnboardingViewModel = viewModel(),
) {
    val c = useTheme()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val isCompleting by vm.isCompleting.collectAsStateWithLifecycle()
    val baselineResult = remember(draft) {
        BaselineCalibrationEngine().calculate(onboardingCalibrationFromDraft(draft))
    }
    val profilePreview = remember(draft, baselineResult) {
        buildOnboardingTrainingProfilePreview(
            trainingAgeMonths = draft.trainingAgeMonths,
            historicalTrainingDaysPerWeek = draft.historicalTrainingDaysPerWeek,
            hasPastTraining = draft.hasPastTraining,
            hasGymAccess = draft.hasGymAccess,
            baselineResult = baselineResult,
        )
    }
    val pagerState = rememberPagerState(pageCount = { 10 })
    val scope = rememberCoroutineScope()
    var completionError by remember { mutableStateOf<String?>(null) }

    fun finish(snapshot: OnboardingDraft) = scope.launch {
        try {
            vm.completeSetup {
                val starter = snapshot.starterTemplateId?.let { id -> PROGRAM_TEMPLATES.firstOrNull { it.id == id } }
                onComplete(snapshot, starter?.forStarterSchedule(snapshot.weeklyGoalDays)?.toPlanObject())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            completionError = e.message ?: "Could not finish setup. Please try again."
        }
    }
    // One page move at a time: a double tap or a Back during the slide cannot skip a page.
    var navigating by remember { mutableStateOf(false) }
    val motion = rememberOnboardingMotion()
    fun goTo(page: Int) {
        if (navigating || vm.isCompleting.value || pagerState.isScrollInProgress) return
        if (page !in 0 until pagerState.pageCount || page == pagerState.currentPage) return
        navigating = true
        scope.launch {
            try {
                if (motion) pagerState.animateScrollToPage(page) else pagerState.scrollToPage(page)
            } finally {
                navigating = false
            }
        }
    }
    fun advance() = goTo(pagerState.currentPage + 1)
    fun goBack() = goTo(pagerState.currentPage - 1)
    BackHandler(enabled = isCompleting || navigating || pagerState.isScrollInProgress || pagerState.currentPage > 0) {
        goBack()
    }

    val stageLabels = remember {
        listOf("Welcome", "Profile", "Baseline", "Progression", "Schedule", "Goal", "Coaching", "Permissions", "Starter plan", "Ready to train")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        if (pagerState.currentPage > 0) {
            OnboardingFlowHeader(
                title = stageLabels[pagerState.currentPage],
                step = pagerState.currentPage,
                totalSteps = pagerState.pageCount - 1,
                backEnabled = !isCompleting,
                motion = motion,
                onBack = ::goBack,
            )
        }
        HorizontalPager(
            state             = pagerState,
            userScrollEnabled = false,
            modifier          = Modifier.weight(1f),
        ) { page ->
                when (page) {
                    0 -> Step1Awakening(
                        isCompleting = isCompleting,
                        quickStartSummary = quickStartSummary(draft),
                        onAdvance = { advance() },
                        onSkip = { finish(unclaimedBaselineDraft(draft).copy(starterTemplateId = null)) },
                    )
                    1 -> Step2Registration(
                        userName         = draft.userName,
                        onUserNameChange = vm::updateUserName,
                        onNext           = { advance() },
                    )
                    2 -> Step3Baseline(
                        yearOfBirth = draft.yearOfBirth,
                        weightUnit = draft.weightUnit,
                        onWeightUnitChange = vm::updateWeightUnit,
                        bodyweightKg = draft.bodyweightKg,
                        trainingAgeMonths = draft.trainingAgeMonths,
                        historicalTrainingDaysPerWeek = draft.historicalTrainingDaysPerWeek,
                        hasPastTraining = draft.hasPastTraining,
                        hasGymAccess = draft.hasGymAccess,
                        pushups = draft.baselinePushups,
                        pullups = draft.baselinePullups,
                        benchKg = draft.baselineBenchKg,
                        latPulldownKg = draft.baselineLatPulldownKg,
                        mileRunSeconds = draft.baselineMileRunSeconds,
                        onYearOfBirthChange = vm::updateYearOfBirth,
                        onBodyweightChange = vm::updateBodyweightKg,
                        onTrainingAgeChange = vm::updateTrainingAgeMonths,
                        onHistoricalTrainingDaysPerWeekChange = vm::updateHistoricalTrainingDaysPerWeek,
                        onPastTrainingChange = vm::setHasPastTraining,
                        onGymAccessChange = vm::setHasGymAccess,
                        onPushupsChange = vm::updateBaselinePushups,
                        onPullupsChange = vm::updateBaselinePullups,
                        onBenchChange = vm::updateBaselineBenchKg,
                        onLatPulldownChange = vm::updateBaselineLatPulldownKg,
                        onMileRunChange = vm::updateBaselineMileRunSeconds,
                        profilePreview = profilePreview,
                        onNext = { advance() },
                    )
                    3 -> Step3Classification(
                        selectedProgressionStyle = draft.progressionStyle,
                        onSelect                 = { style, goal -> vm.setClassification(style, goal) },
                        onNext                   = { advance() },
                    )
                    4 -> Step4Quota(
                        selectedDayIndices = draft.selectedDayIndices,
                        onDayToggle        = vm::toggleDayIndex,
                        onNext             = { advance() },
                    )
                    5 -> Step5GoalMode(
                        selectedGoalMode = draft.goalMode,
                        onSelect         = vm::setGoalMode,
                        onNext           = { advance() },
                    )
                    6 -> Step6AiAbilities(
                        cloudApiKey      = draft.cloudAiApiKey,
                        cloudModelName   = draft.cloudAiModelName,
                        cloudProvider    = draft.cloudAiProviderPreset,
                        cloudBaseUrl     = draft.cloudAiBaseUrl,
                        onBaseUrlChange  = vm::updateCloudBaseUrl,
                        onApiKeyChange   = vm::updateCloudApiKey,
                        onModelChange    = vm::updateCloudModelName,
                        onProviderChange = { provider, model -> vm.updateCloudProvider(provider, model) },
                        onNext           = { vm.useCloudCoaching(); advance() },
                        onSkip           = { vm.useLocalCoaching(); advance() },
                        cloudActive      = draft.intelligenceMode == com.ironlog.app.domain.intelligence.INTELLIGENCE_MODE_CLOUD_AI,
                    )
                    7 -> Step7Permissions(
                        healthConnectGranted   = draft.healthConnectGranted,
                        notificationsGranted   = draft.notificationsGranted,
                        onHealthConnectGranted = vm::setHealthConnectGranted,
                        onNotificationsGranted = vm::setNotificationsGranted,
                        onNext                 = { advance() },
                    )
                    8 -> Step9ProgramSetup(
                        draft = draft,
                        onSkip = { vm.selectStarterTemplate(null); advance() },
                        onApplyTemplate = { template -> vm.selectStarterTemplate(template.id); advance() },
                        onSelectionChange = vm::selectStarterTemplate,
                    )
                    9 -> Step8Complete(
                        userName = draft.userName,
                        weeklyGoalDays = draft.weeklyGoalDays,
                        weightUnit = draft.weightUnit,
                        goalMode = draft.goalMode,
                        progressionStyle = draft.progressionStyle,
                        intelligenceMode = draft.intelligenceMode,
                        healthConnectGranted = draft.healthConnectGranted,
                        notificationsGranted = draft.notificationsGranted,
                        profilePreview = profilePreview,
                        isCompleting = isCompleting,
                        starterPlanName = draft.starterTemplateId?.let { id -> PROGRAM_TEMPLATES.firstOrNull { it.id == id }?.name },
                        onStartTraining = { finish(draft) },
                        selectedDayIndices = draft.selectedDayIndices,
                        onEdit = { page -> goTo(page) },
                    )

                }
            }
    }

    completionError?.let { message ->
        AlertDialog(
            onDismissRequest = { completionError = null },
            title = { Text("Setup not saved") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { completionError = null }) { Text("OK") }
            },
        )
    }
}
