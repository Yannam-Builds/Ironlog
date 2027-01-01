package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.domain.intelligence.INTELLIGENCE_MODE_CLOUD_AI
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingRow
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSection
import com.ironlog.app.ui.screens.onboarding.OnboardingTrainingProfilePreview
import com.ironlog.app.ui.screens.onboarding.onboardingDayList
import com.ironlog.app.ui.screens.onboarding.onboardingGoalLabel
import com.ironlog.app.ui.screens.onboarding.onboardingProgressionLabel
import com.ironlog.app.ui.screens.onboarding.onboardingSpec
import com.ironlog.app.ui.screens.onboarding.rememberOnboardingMotion
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appCardSpacedBy
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy

/** Setup pages a review row returns to. Kept in step with the pager order in OnboardingScreen. */
object OnboardingReviewPage {
    const val PROFILE = 1
    const val BASELINE = 2
    const val PROGRESSION = 3
    const val SCHEDULE = 4
    const val GOAL = 5
    const val COACHING = 6
    const val ACCESS = 7
    const val STARTER_PLAN = 8
}

@Composable
fun Step8Complete(
    userName: String,
    weeklyGoalDays: Int,
    weightUnit: String,
    goalMode: String,
    progressionStyle: String,
    intelligenceMode: String,
    healthConnectGranted: Boolean,
    notificationsGranted: Boolean,
    profilePreview: OnboardingTrainingProfilePreview,
    onStartTraining: () -> Unit,
    isCompleting: Boolean = false,
    starterPlanName: String? = null,
    selectedDayIndices: Set<Int> = emptySet(),
    onEdit: (page: Int) -> Unit = {},
) {
    var baselineExpanded by rememberSaveable { mutableStateOf(false) }
    val c = useTheme()
    val motion = rememberOnboardingMotion()
    val edit: (Int) -> Unit = { page -> if (!isCompleting) onEdit(page) }
    val days = if (selectedDayIndices.isEmpty()) "$weeklyGoalDays days a week" else onboardingDayList(selectedDayIndices)

    OnboardingScrollablePage(
        footer = {
            OnboardingPrimaryButton(
                text = if (isCompleting) "Saving setup…" else "Save and open IronLog",
                enabled = !isCompleting,
                onClick = onStartTraining,
            )
        },
    ) {
        OnboardingPageHeader(
            title = "Review your setup",
            body = "Save these preferences to start training as ${userName.ifBlank { "Athlete" }}. Tap a row to change it.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))

        Column(verticalArrangement = appCardSpacedBy(12.dp)) {
            OnboardingSection(title = "Plan") {
                ReviewRow("Starter plan", starterPlanName ?: "None selected", OnboardingReviewPage.STARTER_PLAN, edit,
                    divider = false, muted = starterPlanName == null)
            }
            OnboardingSection(title = "Training") {
                ReviewRow("Goal", onboardingGoalLabel(goalMode), OnboardingReviewPage.GOAL, edit)
                ReviewRow("Progression", onboardingProgressionLabel(progressionStyle), OnboardingReviewPage.PROGRESSION, edit)
                ReviewRow("Training days", days, OnboardingReviewPage.SCHEDULE, edit)
                ReviewRow("Weight unit", weightUnit.uppercase(), OnboardingReviewPage.BASELINE, edit, divider = false)
            }
            OnboardingSection(title = "Coaching and access") {
                ReviewRow("Coaching", if (intelligenceMode == INTELLIGENCE_MODE_CLOUD_AI) "Cloud" else "On-device",
                    OnboardingReviewPage.COACHING, edit)
                ReviewRow("Health context", if (healthConnectGranted) "Read-only access" else "Not connected",
                    OnboardingReviewPage.ACCESS, edit, muted = !healthConnectGranted)
                ReviewRow("Notifications", if (notificationsGranted) "Allowed" else "Not allowed",
                    OnboardingReviewPage.ACCESS, edit, divider = false, muted = !notificationsGranted)
            }
            OnboardingSection(title = "Profile") {
                ReviewRow("Name", userName.ifBlank { "Athlete" }, OnboardingReviewPage.PROFILE, edit, muted = userName.isBlank())
                val turn by animateFloatAsState(if (baselineExpanded) 180f else 0f, onboardingSpec(motion, 200), label = "baselineChevron")
                OnboardingRow(
                    title = "Baseline estimate",
                    value = profilePreview.provisionalRankLabel,
                    valueColor = c.subtext,
                    divider = false,
                    onClick = { baselineExpanded = !baselineExpanded },
                    onClickLabel = if (baselineExpanded) "Hide baseline details" else "Review baseline estimate",
                    modifier = Modifier.semantics { stateDescription = if (baselineExpanded) "Expanded" else "Collapsed" },
                    trailing = {
                        Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = c.muted, modifier = Modifier.rotate(turn))
                    },
                )
                AnimatedVisibility(
                    visible = baselineExpanded,
                    enter = if (motion) expandVertically() + fadeIn() else fadeIn(onboardingSpec(false)),
                    exit = if (motion) shrinkVertically() + fadeOut() else fadeOut(onboardingSpec(false)),
                ) {
                    BaselineDetails(profilePreview, onAdjust = { edit(OnboardingReviewPage.BASELINE) })
                }
            }
        }
    }
}

@Composable
private fun ReviewRow(
    label: String,
    value: String,
    page: Int,
    onEdit: (Int) -> Unit,
    divider: Boolean = true,
    muted: Boolean = false,
) {
    val c = useTheme()
    OnboardingRow(
        title = label,
        value = value,
        valueColor = if (muted) c.muted else c.text,
        divider = divider,
        onClick = { onEdit(page) },
        onClickLabel = "Change $label",
    )
}

@Composable
private fun BaselineDetails(profilePreview: OnboardingTrainingProfilePreview, onAdjust: () -> Unit) {
    val c = useTheme()
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
        verticalArrangement = appSpacedBy(8.dp),
    ) {
        Text("Baseline ready to save", color = c.text, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.Bold)
        Text(
            "Your self-reported onboarding baseline is an estimate. Logged workouts refine it.",
            color = c.subtext, fontSize = IronLogType.meta.fontSize.sp, lineHeight = IronLogType.meta.lineHeight.sp,
        )
        Text(
            "${profilePreview.provisionalRankLabel} · Level ${profilePreview.seededLevel} · ${profilePreview.seededXp} XP · " +
                "estimated from ${profilePreview.estimatedLifetimeSessions} lifetime sessions",
            color = c.text, fontSize = IronLogType.meta.fontSize.sp, lineHeight = IronLogType.meta.lineHeight.sp,
            fontWeight = FontWeight.SemiBold,
        )
        profilePreview.estimatedStats.entries.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(c.surface, RoundedCornerShape(12.dp))
                            .appPadding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(label, color = c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(value.toString(), color = c.text, fontSize = IronLogType.section.fontSize.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text("Supported starting badges", color = c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold)
        Text(
            profilePreview.supportedBadgeLabels.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                ?: "No exposure milestone badges yet",
            color = c.subtext, fontSize = IronLogType.meta.fontSize.sp, lineHeight = IronLogType.meta.lineHeight.sp,
        )
        Text(
            "Verified workouts add proof XP, preserve this one-time baseline, and refine and build on rank and stats without double counting.",
            color = c.muted, fontSize = IronLogType.meta.fontSize.sp, lineHeight = IronLogType.meta.lineHeight.sp,
        )
        OnboardingRow(title = "Adjust baseline answers", divider = false, onClick = onAdjust)
    }
}
