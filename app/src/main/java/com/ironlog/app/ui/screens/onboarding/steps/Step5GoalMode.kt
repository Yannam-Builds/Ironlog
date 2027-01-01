package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.screens.onboarding.OnboardingChoiceCard
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.theme.appCardSpacedBy
import com.ironlog.app.ui.theme.appGapDp

private data class GoalOption(val mode: String, val label: String, val description: String)

private val goalOptions = listOf(
    GoalOption("STRENGTH", "Strength", "Lower rep ranges, longer rest, and increasing load."),
    GoalOption("HYPERTROPHY", "Muscle growth", "Moderate reps with an emphasis on weekly volume."),
    GoalOption("GENERAL_FITNESS", "General fitness", "A mix of strength work and conditioning."),
)

@Composable
fun Step5GoalMode(
    selectedGoalMode: String,
    onSelect: (String) -> Unit,
    onNext: () -> Unit,
) {
    OnboardingScrollablePage(footer = { OnboardingPrimaryButton("Continue", onNext) }) {
        OnboardingPageHeader(
            title = "Choose a training goal",
            body = "IronLog uses this to suggest rep ranges, rest periods, and progression.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))
        Column(Modifier.selectableGroup(), verticalArrangement = appCardSpacedBy(10.dp)) {
            goalOptions.forEach { option ->
                OnboardingChoiceCard(
                    selected = option.mode == selectedGoalMode,
                    onClick = { onSelect(option.mode) },
                    title = option.label,
                    description = option.description,
                )
            }
        }
    }
}
