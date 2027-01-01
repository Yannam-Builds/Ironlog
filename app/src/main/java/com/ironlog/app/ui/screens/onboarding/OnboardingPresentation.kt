package com.ironlog.app.ui.screens.onboarding

import com.ironlog.app.domain.badges.BadgeDefinitions
import com.ironlog.app.domain.gamification.BaselineCalibrationResult
import com.ironlog.app.domain.gamification.IronLedgerEngine

internal data class OnboardingContentLayoutSpec(
    val horizontalPaddingDp: Int,
    val topPaddingDp: Int,
    val bottomPaddingDp: Int,
)

internal fun onboardingContentLayoutSpec(
    widthDp: Int,
    fontScale: Float,
): OnboardingContentLayoutSpec {
    val needsExtraWidth = widthDp < 360 || fontScale >= 1.3f
    return OnboardingContentLayoutSpec(
        horizontalPaddingDp = if (needsExtraWidth) 18 else 24,
        topPaddingDp = if (needsExtraWidth) 20 else 24,
        bottomPaddingDp = 56,
    )
}

internal data class WheelSheetHeaderLayoutSpec(
    val actionSlotWeight: Float = 1f,
    val titleSlotWeight: Float = 1f,
    val actionMaxLines: Int = 1,
    val titleMaxLines: Int = 1,
    val minTouchTargetDp: Int = 48,
)

internal fun wheelSheetHeaderLayoutSpec(): WheelSheetHeaderLayoutSpec =
    WheelSheetHeaderLayoutSpec()

internal data class WheelRowLayoutSpec(
    val heightDp: Int,
    val visibleRowCount: Int,
    val valueMaxLines: Int = 1,
)

internal fun wheelRowLayoutSpec(fontScale: Float): WheelRowLayoutSpec {
    val safeFontScale = fontScale.coerceAtLeast(1f)
    return WheelRowLayoutSpec(
        heightDp = kotlin.math.ceil(36f * safeFontScale).toInt().coerceAtLeast(54),
        visibleRowCount = if (safeFontScale >= 1.7f) 3 else 5,
    )
}

internal data class BaselinePickerFieldLayoutSpec(
    val labelWeight: Float = 0.44f,
    val valueWeight: Float = 0.56f,
    val labelMaxLines: Int = 2,
    val valueMaxLines: Int = 1,
)

internal fun baselinePickerFieldLayoutSpec(): BaselinePickerFieldLayoutSpec =
    BaselinePickerFieldLayoutSpec()

data class OnboardingTrainingProfilePreview(
    val experienceLabel: String,
    val weeklyRhythmLabel: String,
    val historyLabel: String,
    val equipmentLabel: String,
    val calibrationLabel: String = "Verified workouts refine and build on this baseline",
    val provisionalRankLabel: String,
    val estimatedLifetimeSessions: Int,
    val estimatedStats: Map<String, Int>,
    val seededLevel: Int,
    val seededXp: Long,
    val supportedBadgeLabels: List<String>,
    val supportedBadgeCount: Int,
)

internal fun buildOnboardingTrainingProfilePreview(
    trainingAgeMonths: Int,
    historicalTrainingDaysPerWeek: Int,
    hasPastTraining: Boolean,
    hasGymAccess: Boolean,
    baselineResult: BaselineCalibrationResult,
): OnboardingTrainingProfilePreview = OnboardingTrainingProfilePreview(
    experienceLabel = formatTrainingExperience(trainingAgeMonths.coerceAtLeast(0)),
    weeklyRhythmLabel = historicalTrainingDaysPerWeek.coerceIn(1, 7).let { days ->
        if (days == 1) "1 day / week" else "$days days / week"
    },
    historyLabel = if (hasPastTraining) "Past training reported" else "No prior workout log",
    equipmentLabel = if (hasGymAccess) "Gym equipment available" else "Bodyweight / limited equipment",
    provisionalRankLabel = baselineResult.grade.label,
    estimatedLifetimeSessions = baselineResult.estimatedLifetimeSessions,
    estimatedStats = onboardingPreviewStats(baselineResult.stats),
    seededLevel = IronLedgerEngine().levelFromTotalXp(baselineResult.xp),
    seededXp = baselineResult.xp,
    supportedBadgeLabels = BadgeDefinitions.all
        .filter { it.id in baselineResult.supportedBadgeIds }
        .map { it.title },
    supportedBadgeCount = baselineResult.supportedBadgeIds.size,
)

private fun formatTrainingExperience(months: Int): String = when {
    months <= 0 -> "New to structured training"
    months < 12 -> if (months == 1) "1 month" else "$months months"
    months % 12 == 0 -> if (months == 12) "1 yr" else "${months / 12} yrs"
    else -> "${months / 12} yr ${months % 12} mo"
}

private val ONBOARDING_SHORT_DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** "Mon, Wed, Fri" in week order; an empty set reads as "No days". */
internal fun onboardingDayList(indices: Set<Int>): String =
    indices.filter { it in 0..6 }.sorted().map { ONBOARDING_SHORT_DAYS[it] }
        .ifEmpty { listOf("No days") }.joinToString(", ")

internal fun onboardingWeeklyTargetLabel(indices: Set<Int>): String {
    val count = indices.count { it in 0..6 }
    return if (count == 1) "1 day a week" else "$count days a week"
}

internal fun onboardingGoalLabel(goalMode: String): String = when (goalMode.uppercase()) {
    "STRENGTH" -> "Strength"
    "HYPERTROPHY" -> "Muscle growth"
    "GENERAL_FITNESS" -> "General fitness"
    else -> goalMode.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}

internal fun onboardingProgressionLabel(progressionStyle: String): String =
    OnboardingConfig.baselineOptions.firstOrNull { it.progressionStyle == progressionStyle }?.label
        ?: progressionStyle.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

/**
 * What Quick Start will actually save, read from the current draft so that going Back to Welcome after
 * changing something still describes the real result.
 */
internal fun quickStartSummary(draft: OnboardingDraft): String = listOf(
    draft.userName.trim().ifBlank { "Athlete" },
    onboardingGoalLabel(draft.goalMode),
    onboardingDayList(draft.selectedDayIndices),
    draft.weightUnit.lowercase(),
    if (draft.intelligenceMode == com.ironlog.app.domain.intelligence.INTELLIGENCE_MODE_CLOUD_AI) "cloud coaching" else "on-device coaching",
).joinToString(" · ")

/**
 * Starter plans are already filtered for the athlete's schedule, so repeating "3 days/week" and the same
 * experience level on every card says nothing. Keep only details that tell the options apart.
 */
internal fun starterPlanDetails(recommendations: List<com.ironlog.app.domain.intelligence.ProgramRecommendation>): Map<String, String> {
    val experienceVaries = recommendations.map { it.experienceLabel }.distinct().size > 1
    val daysVary = recommendations.map { it.template.days.size }.distinct().size > 1
    return recommendations.associate { recommendation ->
        val template = recommendation.template
        val perSession = template.days
            .map { day -> day.exercises.count { it.isWarmup != true } }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.let { kotlin.math.round(it).toInt() }
        val parts = buildList {
            if (daysVary) add("${template.days.size} days")
            perSession?.let { add(if (it == 1) "1 exercise per session" else "$it exercises per session") }
            add(recommendation.sessionLengthLabel)
            if (experienceVaries) add(recommendation.experienceLabel)
        }
        template.id to parts.joinToString(" · ")
    }
}
