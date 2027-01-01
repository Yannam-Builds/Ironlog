package com.ironlog.app.widget

import com.ironlog.app.domain.intelligence.TrainingSchedulePolicy
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class Phase4WidgetPolicyTest {
    @Test
    fun `widget clicks use private validated entry instead of exported launcher`() {
        val source = File(requireNotNull(System.getProperty("user.dir")))
            .resolve("src/main/java/com/ironlog/app/widget/ForgeFoxWidgetContent.kt").readText()
        assertTrue(source.contains("Intent(context, NotificationEntryActivity::class.java)"))
        assertFalse(source.contains("Intent(context, MainActivity::class.java)"))
    }

    @Test
    fun `same physical size retains three different widget purposes`() {
        val state = WidgetState(grade = "Steel", level = 12, recommendedDayName = "Upper body",
            weekSessionsCount = 2, weeklyGoal = 3, weeklyCompletion = listOf(true, false, true, false, false, false, false))
        val badge = forgeWidgetPurposeContent(state, ForgeWidgetLayoutClass.SMALL)
        val dashboard = forgeWidgetPurposeContent(state, ForgeWidgetLayoutClass.WIDE)
        val warRoom = forgeWidgetPurposeContent(state, ForgeWidgetLayoutClass.TALL)
        assertEquals("Steel", badge.headline)
        assertEquals("Level 12", badge.detail)
        assertEquals("statusWindow", badge.route)
        assertEquals("Upper body", dashboard.headline)
        assertEquals("2 / 3 days", warRoom.headline)
        assertTrue(warRoom.showWeeklyCompletion)
        assertFalse(badge.showWeeklyCompletion)
        assertEquals("Done: Mon, Wed", weeklyCompletionText(state))
        assertEquals("Completion dates unavailable", weeklyCompletionText(state.copy(weeklyCompletion = emptyList())))
        assertEquals("RecoveryMap", forgeWidgetPurposeContent(state.copy(isRecoveryDay = true,
            primaryActionRoute = "statusWindow"), ForgeWidgetLayoutClass.WIDE).route)
        assertEquals("ProgramPicker", forgeWidgetPurposeContent(WidgetState(primaryActionRoute = "Home"), ForgeWidgetLayoutClass.WIDE).route)
        assertEquals("Home", forgeWidgetPurposeContent(state.copy(primaryActionRoute = "ActiveWorkout/arbitrary"), ForgeWidgetLayoutClass.WIDE).route)
        // Geometry still obeys the available slot, regardless of purpose.
        for (preferred in ForgeWidgetLayoutClass.entries) {
            assertEquals(ForgeWidgetLayoutClass.SMALL, resolveForgeWidgetLayoutClass(110f, 110f, preferred))
        }
    }

    @Test
    fun `reminder fallback and full minute boundary respect enabled and selected days`() {
        assertEquals(8 * 60, TrainingSchedulePolicy.reminderMinutes(null))
        assertEquals(8 * 60, TrainingSchedulePolicy.reminderMinutes(Double.NaN))
        assertEquals(8 * 60, TrainingSchedulePolicy.reminderMinutes(1440.0))
        assertEquals(8 * 60 + 30, TrainingSchedulePolicy.reminderMinutes(510.0))
        val monday = LocalDateTime.of(2026, 10, 19, 8, 29)
        val selected = setOf(0, 2, 4)
        val before = widgetWorkoutTiming(monday, selected, 510, true, false)
        val exact = widgetWorkoutTiming(monday.plusMinutes(1), selected, 510, true, false)
        val after = widgetWorkoutTiming(monday.plusMinutes(2), selected, 510, true, false)
        assertEquals(1, before.minutesUntilWorkout)
        assertFalse(before.scheduledWorkoutPassed)
        assertEquals(0, exact.minutesUntilWorkout)
        assertFalse(exact.scheduledWorkoutPassed)
        assertNull(after.minutesUntilWorkout)
        assertTrue(after.scheduledWorkoutPassed)
        assertNull(widgetWorkoutTiming(monday, selected, 510, false, false).scheduledWorkoutHour)
        assertNull(widgetWorkoutTiming(monday.plusDays(1), selected, 510, true, false).scheduledWorkoutHour)
        assertNull(widgetWorkoutTiming(monday, selected, 510, true, true).scheduledWorkoutHour)
    }

    @Test
    fun `safe rest days defer reminders and missed appointments retain catch up urgency`() {
        val selected = setOf(0, 2, 4)
        val tuesday = LocalDate.of(2026, 10, 20)
        assertFalse(TrainingSchedulePolicy.day(tuesday, selected, 2).shouldPrompt)
        assertTrue(TrainingSchedulePolicy.day(tuesday, selected, 3).shouldPrompt)
        assertTrue(TrainingSchedulePolicy.day(tuesday.minusDays(1), selected, 3).shouldPrompt)
        assertFalse(TrainingSchedulePolicy.day(tuesday.minusDays(1), selected, 0).shouldPrompt)
    }

    @Test
    fun `coach state requires a passed morning appointment while outcome priorities remain intact`() {
        val base = WidgetVisualInputs(streakDays = 3, todayCompleted = false, weekSessionsCount = 1,
            weeklyGoal = 3, minutesUntilWorkout = null, scheduledWorkoutHour = 8,
            isAtRisk = false, isRecoveryDay = false, hasRecentNewPb = false, returnedAfterGap = false)
        assertEquals(WidgetVisualState.ACTIVE_STREAK, resolveWidgetVisualState(base))
        assertEquals(WidgetVisualState.NO_EXCUSES, resolveWidgetVisualState(base.copy(scheduledWorkoutPassed = true)))
        assertEquals(WidgetVisualState.RECOVERY_DAY, resolveWidgetVisualState(base.copy(scheduledWorkoutPassed = true, isRecoveryDay = true)))
        assertEquals(WidgetVisualState.WORKOUT_DONE, resolveWidgetVisualState(base.copy(scheduledWorkoutPassed = true, todayCompleted = true)))
    }

    @Test
    fun `active freestyle dashboard offers resume ahead of no plan browsing`() {
        val content = forgeWidgetPurposeContent(WidgetState(recommendedDayName = "No Plan",
            primaryActionRoute = "ActiveWorkout", primaryActionLabel = "Resume workout"), ForgeWidgetLayoutClass.WIDE)
        assertEquals("Home", content.route)
        assertEquals("Resume workout", content.detail)
        assertEquals("Workout in progress", content.headline)
    }

    @Test
    fun `active dashboard offers resume ahead of safe rest presentation`() {
        val content = forgeWidgetPurposeContent(WidgetState(recommendedDayName = "Upper body", isRecoveryDay = true,
            primaryActionRoute = "ActiveWorkout", primaryActionLabel = "Resume workout"), ForgeWidgetLayoutClass.WIDE)
        assertEquals("Home", content.route)
        assertEquals("Resume workout", content.detail)
        assertEquals("Workout in progress", content.headline)
    }
}
