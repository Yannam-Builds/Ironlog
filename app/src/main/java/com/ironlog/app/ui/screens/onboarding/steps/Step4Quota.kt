package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.OnboardingEyebrow
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.onboardingDayList
import com.ironlog.app.ui.screens.onboarding.onboardingSelection
import com.ironlog.app.ui.screens.onboarding.onboardingSelectionSurface
import com.ironlog.app.ui.screens.onboarding.onboardingWeeklyTargetLabel
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appGapDp

private val DAY_LABELS = listOf("M", "T", "W", "T", "F", "S", "S")
private val DAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val DAY_TARGET = 48.dp
private val DAY_GAP = 4.dp

@Composable
fun Step4Quota(
    selectedDayIndices: Set<Int>,
    onDayToggle: (index: Int) -> Unit,
    onNext: () -> Unit,
) {
    val c = useTheme()
    OnboardingScrollablePage(footer = { OnboardingPrimaryButton("Continue", onNext) }) {
        OnboardingPageHeader(
            title = "Pick your training days",
            body = "IronLog plans the week around these days. You can move them or set a reminder in Settings without losing history.",
        )
        Spacer(Modifier.height(appGapDp(24.dp)))
        OnboardingEyebrow("Training days")
        Spacer(Modifier.height(appGapDp(10.dp)))
        DaySelector(selectedDayIndices, onDayToggle)
        Spacer(Modifier.height(appGapDp(14.dp)))
        Text(
            onboardingWeeklyTargetLabel(selectedDayIndices),
            color = c.text,
            fontSize = IronLogType.section.fontSize.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            if (selectedDayIndices.size == 1) "${onboardingDayList(selectedDayIndices)} · keep at least one day"
            else onboardingDayList(selectedDayIndices),
            color = c.subtext,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** One even row when seven 48dp targets fit; otherwise the same 48dp targets wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaySelector(selected: Set<Int>, onDayToggle: (Int) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().semantics {
            isTraversalGroup = true
            contentDescription = "Training days"
        },
    ) {
        // Each touch target is a full seventh of the row; the visible circle sits inside it, so the
        // gaps between circles come from the targets themselves and seven days fit from 336dp up.
        val evenCell = maxWidth / 7
        if (evenCell >= DAY_TARGET) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                DAY_LABELS.indices.forEach { index -> DayCell(index, selected, onDayToggle, evenCell.coerceAtMost(56.dp)) }
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                maxItemsInEachRow = 4,
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DAY_LABELS.indices.forEach { index -> DayCell(index, selected, onDayToggle, DAY_TARGET) }
            }
        }
    }
}

@Composable
private fun DayCell(index: Int, selected: Set<Int>, onDayToggle: (Int) -> Unit, size: Dp) {
    val c = useTheme()
    val isSelected = index in selected
    val selection = onboardingSelection(isSelected)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .semantics {
                contentDescription = DAY_NAMES[index]
                if (isSelected && selected.size == 1) {
                    stateDescription = "Selected. At least one training day is required."
                }
            }
            .toggleable(
                value = isSelected,
                role = Role.Checkbox,
                onValueChange = { if (!isSelected || selected.size > 1) onDayToggle(index) },
            ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(size - DAY_GAP * 1.5f).onboardingSelectionSurface(selection, c.card, CircleShape),
        ) {
            Text(
                DAY_LABELS[index],
                color = selection.content,
                fontSize = IronLogType.body.fontSize.sp,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}
