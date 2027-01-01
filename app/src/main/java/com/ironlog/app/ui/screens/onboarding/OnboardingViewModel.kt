package com.ironlog.app.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import com.ironlog.app.domain.intelligence.INTELLIGENCE_MODE_BUILTIN
import com.ironlog.app.domain.intelligence.INTELLIGENCE_MODE_CLOUD_AI
import com.ironlog.app.domain.intelligence.normalizeCloudEndpoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import java.time.Year

data class OnboardingDraft(
    val userName: String = "",
    val progressionStyle: String = "LINEAR",
    val goalMode: String = "STRENGTH",
    val weeklyGoalDays: Int = 3,
    val historicalTrainingDaysPerWeek: Int = 3,
    val selectedDayIndices: Set<Int> = setOf(0, 2, 4),
    val weightUnit: String = "kg",
    val cloudAiApiKey: String = "",
    val cloudAiModelName: String = "gemini-2.0-flash-lite",
    val cloudAiProviderPreset: String = "gemini",
    val cloudAiBaseUrl: String = "",
    val starterTemplateId: String? = null,
    val intelligenceMode: String = INTELLIGENCE_MODE_BUILTIN,
    val healthConnectGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    // Step 3 — Baseline calibration fields
    val yearOfBirth: Int = 2000,
    val bodyweightKg: Int = 0,
    val trainingAgeMonths: Int = 0,
    val hasPastTraining: Boolean = false,
    val hasGymAccess: Boolean = true,
    val baselinePushups: Int = 0,
    val baselinePullups: Int = 0,
    val baselineBenchKg: Int = 0,
    val baselineLatPulldownKg: Int = 0,
    val baselineMileRunSeconds: Int = 0,
)

/** Defaults are picker suggestions, not athlete claims. The fast explore path must stay empty. */
internal fun unclaimedBaselineDraft(draft: OnboardingDraft): OnboardingDraft = draft.copy(
    bodyweightKg = 0,
    trainingAgeMonths = 0,
    hasPastTraining = false,
    baselinePushups = 0,
    baselinePullups = 0,
    baselineBenchKg = 0,
    baselineLatPulldownKg = 0,
    baselineMileRunSeconds = 0,
)

class OnboardingViewModel : ViewModel() {

    private val _draft = MutableStateFlow(OnboardingDraft())
    val draft: StateFlow<OnboardingDraft> = _draft.asStateFlow()

    private val completionMutex = Mutex()
    private val _isCompleting = MutableStateFlow(false)
    val isCompleting: StateFlow<Boolean> = _isCompleting.asStateFlow()
    private var completed = false

    suspend fun completeSetup(commit: suspend () -> Unit): Boolean {
        if (!completionMutex.tryLock()) return false
        try {
            if (completed) return false
            _isCompleting.value = true
            commit()
            completed = true
            return true
        } finally {
            _isCompleting.value = false
            completionMutex.unlock()
        }
    }

    fun selectStarterTemplate(id: String?) { _draft.update { it.copy(starterTemplateId = id) } }
    fun updateCloudBaseUrl(url: String) {
        _draft.update { current ->
            val edited = current.copy(cloudAiBaseUrl = url.trim())
            if (normalizeCloudEndpoint(onboardingCloudBaseUrl(current)) == normalizeCloudEndpoint(onboardingCloudBaseUrl(edited))) {
                edited
            } else {
                edited.copy(cloudAiApiKey = "", intelligenceMode = INTELLIGENCE_MODE_BUILTIN)
            }
        }
    }
    fun useLocalCoaching() { _draft.update { it.copy(intelligenceMode = INTELLIGENCE_MODE_BUILTIN) } }
    fun useCloudCoaching() { _draft.update { it.copy(intelligenceMode = INTELLIGENCE_MODE_CLOUD_AI) } }

    fun updateUserName(name: String) {
        _draft.update { it.copy(userName = name.take(30)) }
    }

    fun updateWeeklyGoalDays(days: Int) {
        _draft.update { it.copy(weeklyGoalDays = days.coerceIn(1, 7)) }
    }

    fun updateHistoricalTrainingDaysPerWeek(days: Int) {
        _draft.update { it.copy(historicalTrainingDaysPerWeek = days.coerceIn(1, 7)) }
    }

    fun toggleDayIndex(index: Int) {
        val current = _draft.value.selectedDayIndices
        val updated = if (index in current && current.size > 1) current - index else current + index
        _draft.update { it.copy(selectedDayIndices = updated, weeklyGoalDays = updated.size) }
    }

    fun updateWeightUnit(unit: String) {
        _draft.update { it.copy(weightUnit = if (unit.equals("lbs", ignoreCase = true)) "lbs" else "kg") }
    }

    private var goalExplicitlyChosen = false

    fun setClassification(progressionStyle: String, defaultGoalMode: String) {
        _draft.update { it.copy(progressionStyle = progressionStyle, goalMode = if (goalExplicitlyChosen) it.goalMode else defaultGoalMode) }
    }

    fun setGoalMode(mode: String) {
        goalExplicitlyChosen = true
        _draft.update { it.copy(goalMode = mode) }
    }

    fun updateCloudProvider(provider: String, defaultModel: String) {
        val preset = provider.lowercase()
        _draft.update { current ->
            if (preset == current.cloudAiProviderPreset) {
                current.copy(cloudAiModelName = defaultModel)
            } else {
                current.copy(
                    cloudAiProviderPreset = preset, cloudAiModelName = defaultModel, cloudAiBaseUrl = "",
                    cloudAiApiKey = "", intelligenceMode = INTELLIGENCE_MODE_BUILTIN,
                )
            }
        }
    }

    fun updateCloudApiKey(key: String) {
        _draft.update {
            it.copy(
                cloudAiApiKey    = key.trim(),
                intelligenceMode = if (key.isNotBlank()) {
                    INTELLIGENCE_MODE_CLOUD_AI
                } else {
                    INTELLIGENCE_MODE_BUILTIN
                },
            )
        }
    }

    fun updateCloudModelName(model: String) {
        _draft.update { it.copy(cloudAiModelName = model) }
    }

    fun setHealthConnectGranted(granted: Boolean) {
        _draft.update { it.copy(healthConnectGranted = granted) }
    }

    fun setNotificationsGranted(granted: Boolean) {
        _draft.update { it.copy(notificationsGranted = granted) }
    }

    // Baseline calibration update methods
    fun updateYearOfBirth(year: Int) { _draft.update { it.copy(yearOfBirth = year.coerceIn(1900, Year.now().value)) } }
    fun updateBodyweightKg(kg: Int) { _draft.update { it.copy(bodyweightKg = kg.coerceIn(20, 500)) } }
    fun updateTrainingAgeMonths(months: Int) { _draft.update { it.copy(trainingAgeMonths = months.coerceIn(0, 960)) } }
    fun setHasPastTraining(has: Boolean) { _draft.update { it.copy(hasPastTraining = has) } }
    fun setHasGymAccess(has: Boolean) { _draft.update { it.copy(hasGymAccess = has) } }
    fun updateBaselinePushups(n: Int) { _draft.update { it.copy(baselinePushups = n.coerceIn(0, 1_000)) } }
    fun updateBaselinePullups(n: Int) { _draft.update { it.copy(baselinePullups = n.coerceIn(0, 500)) } }
    fun updateBaselineBenchKg(kg: Int) { _draft.update { it.copy(baselineBenchKg = kg.coerceIn(0, 1_000)) } }
    fun updateBaselineLatPulldownKg(kg: Int) { _draft.update { it.copy(baselineLatPulldownKg = kg.coerceIn(0, 1_000)) } }
    fun updateBaselineMileRunSeconds(seconds: Int) { _draft.update { it.copy(baselineMileRunSeconds = seconds.coerceIn(0, 7_200)) } }
}
