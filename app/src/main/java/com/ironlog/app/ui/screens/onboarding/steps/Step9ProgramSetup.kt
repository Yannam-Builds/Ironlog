package com.ironlog.app.ui.screens.onboarding.steps

import com.ironlog.app.data.seed.forStarterSchedule
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ironlog.app.data.seed.PROGRAM_TEMPLATES
import com.ironlog.app.data.seed.ProgramTemplate
import com.ironlog.app.domain.intelligence.ProgramRecommendationEngine
import com.ironlog.app.domain.intelligence.ProgramRecommendationProfile
import com.ironlog.app.ui.screens.onboarding.OnboardingChoiceCard
import com.ironlog.app.ui.screens.onboarding.OnboardingDraft
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSecondaryButton
import com.ironlog.app.ui.screens.onboarding.onboardingGoalLabel
import com.ironlog.app.ui.screens.onboarding.onboardingWeeklyTargetLabel
import com.ironlog.app.ui.screens.onboarding.starterPlanDetails
import com.ironlog.app.ui.theme.appCardSpacedBy
import com.ironlog.app.ui.theme.appGapDp

@Composable
fun Step9ProgramSetup(
    draft: OnboardingDraft,
    onSkip: () -> Unit,
    onApplyTemplate: (ProgramTemplate) -> Unit,
    onSelectionChange: (String?) -> Unit,
) {
    val recommendations = remember(
        draft.goalMode,
        draft.weeklyGoalDays,
        draft.trainingAgeMonths,
        draft.hasPastTraining,
        draft.hasGymAccess,
    ) {
        ProgramRecommendationEngine.rank(
            PROGRAM_TEMPLATES.map { it.forStarterSchedule(draft.weeklyGoalDays) },
            ProgramRecommendationProfile(
                goalMode = draft.goalMode,
                weeklyDays = draft.weeklyGoalDays,
                trainingAgeMonths = draft.trainingAgeMonths,
                hasPastTraining = draft.hasPastTraining,
                hasGymAccess = draft.hasGymAccess,
            ),
        ).take(4)
    }
    val details = remember(recommendations) { starterPlanDetails(recommendations) }

    val selected = recommendations.firstOrNull { it.template.id == draft.starterTemplateId }?.template
    val recommended = recommendations.firstOrNull()?.template
    val equipment = if (draft.hasGymAccess) "gym equipment" else "limited equipment"
    OnboardingScrollablePage(
        footer = {
            val plan = selected ?: recommended
            if (plan != null) {
                OnboardingPrimaryButton(
                    text = if (selected == null) "Review recommended plan" else "Review selected plan",
                    onClick = { onApplyTemplate(plan) },
                )
                OnboardingSecondaryButton(text = "Continue without a plan", onClick = onSkip)
            } else {
                OnboardingPrimaryButton(text = "Continue without a plan", onClick = onSkip)
            }
        },
    ) {
        OnboardingPageHeader(
            title = "Choose a starter plan",
            body = "Your preferences are ${onboardingWeeklyTargetLabel(draft.selectedDayIndices)}, ${onboardingGoalLabel(draft.goalMode).lowercase()} and $equipment. You can change or import a plan anytime from Plans.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))

        Column(Modifier.selectableGroup(), verticalArrangement = appCardSpacedBy(10.dp)) {
            recommendations.forEachIndexed { index, recommendation ->
                val plan = recommendation.template
                val fitsSchedule = plan.days.size == draft.weeklyGoalDays
                OnboardingChoiceCard(
                    selected = selected?.id == plan.id,
                    onClick = { onSelectionChange(plan.id) },
                    eyebrow = if (index == 0) "Recommended" else null,
                    title = plan.name,
                    description = if (fitsSchedule) plan.description else "${plan.description.trimEnd().trimEnd('.')}. ${recommendation.reason}",
                    meta = details[plan.id],
                )
            }
        }
    }
}
