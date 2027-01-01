package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.screens.onboarding.OnboardingChoiceCard
import com.ironlog.app.ui.screens.onboarding.OnboardingConfig
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.theme.appCardSpacedBy
import com.ironlog.app.ui.theme.appGapDp

@Composable
fun Step3Classification(
    selectedProgressionStyle: String,
    onSelect: (progressionStyle: String, defaultGoalMode: String) -> Unit,
    onNext: () -> Unit,
) {
    OnboardingScrollablePage(footer = { OnboardingPrimaryButton("Continue", onNext) }) {
        OnboardingPageHeader(
            title = "How fast should weights go up?",
            body = "Sets how quickly IronLog suggests adding load. It also picks a matching goal, which you can change next.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))
        Column(Modifier.selectableGroup(), verticalArrangement = appCardSpacedBy(10.dp)) {
            OnboardingConfig.baselineOptions.forEach { option ->
                OnboardingChoiceCard(
                    selected = option.progressionStyle == selectedProgressionStyle,
                    onClick = { onSelect(option.progressionStyle, option.defaultGoalMode) },
                    title = option.label,
                    description = option.description,
                )
            }
        }
    }
}
