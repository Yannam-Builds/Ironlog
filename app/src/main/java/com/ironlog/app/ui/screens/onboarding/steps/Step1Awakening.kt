package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.ironlog.app.R
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingRow
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSection
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appSpacedBy

/**
 * Welcome mirrors the Home greeting (title on the left, Forge Fox at Home size on the right) and puts the
 * two ways in directly underneath as Settings-style rows, so each choice says what it will do.
 */
@Composable
fun Step1Awakening(
    onAdvance: () -> Unit,
    onSkip: () -> Unit,
    isCompleting: Boolean = false,
    quickStartSummary: String = "Athlete · Strength · Mon, Wed, Fri · kg · on-device coaching",
) {
    val c = useTheme()
    OnboardingScrollablePage(footer = null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = appSpacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            OnboardingPageHeader(
                title = "Welcome to IronLog",
                body = "Log sets, follow a training plan, and record runs or rides with GPS. Your training history stays on this device.",
                modifier = Modifier.weight(1f),
            )
            AsyncImage(
                model = R.drawable.forgefox_01_neutral,
                contentDescription = null,
                modifier = Modifier.size(60.dp),
            )
        }
        Spacer(Modifier.height(appGapDp(24.dp)))
        OnboardingSection(title = "Get started") {
            OnboardingRow(
                title = "Personalize setup",
                description = "Baseline, schedule, goal, coaching and a starter plan. Every step can be skipped.",
                status = "9 short steps",
                enabled = !isCompleting,
                onClick = onAdvance,
            )
            OnboardingRow(
                title = "Quick start with defaults",
                description = "Opens Home now with these defaults. No starter plan or baseline is saved, and you can change any of it in Settings.",
                status = if (isCompleting) "Opening IronLog…" else quickStartSummary,
                statusColor = c.muted,
                divider = false,
                enabled = !isCompleting,
                onClick = onSkip,
            )
        }
    }
}
