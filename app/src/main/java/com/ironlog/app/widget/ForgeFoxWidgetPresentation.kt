package com.ironlog.app.widget

import androidx.compose.ui.graphics.Color

internal data class ForgeWidgetPurposeContent(
    val label: String,
    val headline: String,
    val detail: String,
    val route: String,
    val showWeeklyCompletion: Boolean = false,
)

/** Provider preference selects purpose; actual dimensions independently select safe geometry. */
internal fun forgeWidgetPurposeContent(
    state: WidgetState,
    preferredLayout: ForgeWidgetLayoutClass,
): ForgeWidgetPurposeContent = when (preferredLayout) {
    ForgeWidgetLayoutClass.SMALL -> ForgeWidgetPurposeContent(
        label = "Iron Ledger",
        headline = state.grade.ifBlank { "Uncalibrated" }.take(40),
        detail = "Level ${state.level.coerceAtLeast(1)}",
        route = "statusWindow",
    )
    ForgeWidgetLayoutClass.TALL -> ForgeWidgetPurposeContent(
        label = "Training week",
        headline = "${state.weekSessionsCount.coerceAtLeast(0)} / ${state.weeklyGoal.coerceAtLeast(1)} days",
        detail = "${state.dailyStreakDays.coerceAtLeast(0)}-day streak",
        route = "Home",
        showWeeklyCompletion = true,
    )
    ForgeWidgetLayoutClass.WIDE,
    ForgeWidgetLayoutClass.MEDIUM -> ForgeWidgetPurposeContent(
        label = when {
            state.primaryActionRoute == "ActiveWorkout" -> "In progress"
            state.isRecoveryDay -> "Recovery"
            else -> "Next workout"
        },
        headline = when {
            state.primaryActionRoute == "ActiveWorkout" -> "Workout in progress"
            state.isRecoveryDay -> "Rest and recover"
            state.recommendedDayName == "No Plan" -> "Choose a program"
            else -> state.recommendedDayName.ifBlank { "Plan your training" }.take(80)
        },
        detail = when {
            state.primaryActionRoute == "ActiveWorkout" -> "Resume workout"
            state.isRecoveryDay -> "Review recovery"
            state.recommendedDayName == "No Plan" -> "Browse programs"
            else -> state.primaryActionLabel.ifBlank { "Open IronLog" }.take(60)
        },
        route = when {
            // A navigation-only widget returns to Home; Home owns authoritative session resume.
            state.primaryActionRoute == "ActiveWorkout" -> "Home"
            state.isRecoveryDay -> "RecoveryMap"
            state.recommendedDayName == "No Plan" -> "ProgramPicker"
            else -> state.primaryActionRoute.takeIf {
                it in setOf("Home", "RecoveryMap", "statusWindow", "ProgramPicker")
            } ?: "Home"
        },
    )
}

internal fun weeklyCompletionText(state: WidgetState): String {
    val days = forgeWidgetWeek(state) ?: return "Completion dates unavailable"
    val completed = days.filter { it.completed }.map { it.name }
    return if (completed.isEmpty()) "No completed days" else "Done: ${completed.joinToString(", ")}"
}

internal fun resolveForgeWidgetLayoutClass(
    width: Float,
    height: Float,
    preferredLayout: ForgeWidgetLayoutClass,
): ForgeWidgetLayoutClass {
    if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) {
        return preferredLayout
    }

    return when {
        width >= 240f && width > height * 1.28f -> ForgeWidgetLayoutClass.WIDE
        height >= 240f && height > width * 1.12f -> ForgeWidgetLayoutClass.TALL
        width <= 150f || height <= 150f -> ForgeWidgetLayoutClass.SMALL
        else -> ForgeWidgetLayoutClass.MEDIUM
    }
}

internal fun forgeWidgetAccent(state: WidgetState): Color = when {
    state.primaryActionRoute == "ActiveWorkout" -> Color(0xFF9A9DFF)
    state.isRecoveryDay -> Color(0xFF9EC5EB)
    else -> when (state.visualState) {
        WidgetVisualState.AT_RISK, WidgetVisualState.NO_EXCUSES -> Color(0xFFF0C486)
        WidgetVisualState.WORKOUT_DONE, WidgetVisualState.NEW_PB,
        WidgetVisualState.COMEBACK, WidgetVisualState.MISSION_COMPLETE -> Color(0xFFA8D9BB)
        else -> Color(0xFF9A9DFF)
    }
}

internal data class ForgeWidgetDay(val name: String, val completed: Boolean)

internal fun forgeWidgetWeek(state: WidgetState): List<ForgeWidgetDay>? {
    if (state.weeklyCompletion.size != 7) return null
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    return days.zip(state.weeklyCompletion, ::ForgeWidgetDay)
}
