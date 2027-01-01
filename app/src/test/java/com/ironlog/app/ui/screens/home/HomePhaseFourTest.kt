package com.ironlog.app.ui.screens.home

import com.ironlog.app.data.repository.ProgressionPolicySnapshot
import com.ironlog.app.domain.intelligence.ResolvedProgressionPolicy
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import com.ironlog.app.ui.model.UiPlanDay
import com.ironlog.app.ui.model.UiPlanExercise
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HomePhaseFourTest {
    private val policies = ProgressionPolicySnapshot(ResolvedProgressionPolicy.conservativeDefault(), emptyMap())
    private val exercise = UiPlanExercise("row", "bench", "Bench Press", 3, "8", 90)
    private val day = UiPlanDay("day", "Push", exercises = listOf(exercise))
    private fun session(id: String, date: String, vararg loads: Double) = HistoryEntry(
        id, date, exercises = listOf(HistoryExercise(
            exerciseId = "bench", name = "Bench Press", trackingType = "weight_reps",
            sets = loads.map { HistoryExerciseSet(weight = it, reps = 8.0) },
        )),
    )
    private fun target(history: List<HistoryEntry>) = buildAdaptiveTargets(day, history, policies).single()

    @Test fun `three descending sets from one session do not imply plateau`() {
        assertFalse(target(listOf(session("a", "2020-01-01", 100.0, 90.0, 80.0))).plateau)
    }

    @Test fun `plateau compares best sets of three chronologically ordered sessions`() {
        val older = session("a", "2020-01-01", 100.0, 70.0)
        val middle = session("b", "2020-01-02", 100.0, 60.0)
        val newest = session("c", "2020-01-03", 100.0, 50.0)
        assertTrue(target(listOf(middle, older, newest)).plateau)
        assertEquals("2020-01-03", target(listOf(middle, older, newest)).advice?.sourceDate)
    }

    @Test fun `duplicates future invalid dates and ineligible sets cannot manufacture plateau`() {
        val a = session("a", "2020-01-01", 100.0, 90.0, 80.0)
        assertFalse(target(listOf(a, a, a)).plateau)
        assertFalse(target(listOf(a, session("b", "2999-01-01", 100.0), session("c", "broken", 100.0))).plateau)
        val timed = session("b", "2020-01-02", 100.0).let { it.copy(exercises = it.exercises.map { ex -> ex.copy(trackingType = "duration_weight") }) }
        assertFalse(target(listOf(a, timed, session("c", "2020-01-03", Double.NaN))).plateau)
    }

    @Test fun `a newer improvement overrides the older flat sessions regardless of list order`() {
        assertFalse(target(listOf(
            session("c", "2020-01-03", 110.0, 90.0, 80.0),
            session("a", "2020-01-01", 100.0), session("b", "2020-01-02", 100.0),
        )).plateau)
    }

    @Test fun `warmups high reps timed and assisted performances cannot supply e1rm samples`() {
        val flat = (1..3).map { session("$it", "2020-01-0$it", 100.0, 100.0, 100.0) }
        fun alter(transform: (HistoryExercise) -> HistoryExercise) = flat.map { workout ->
            workout.copy(exercises = workout.exercises.map(transform))
        }
        assertFalse(target(alter { it.copy(sets = it.sets.map { set -> set.copy(isWarmup = true) }) }).plateau)
        assertFalse(target(alter { it.copy(sets = it.sets.map { set -> set.copy(reps = 31.0) }) }).plateau)
        assertFalse(target(alter { it.copy(trackingType = "duration_weight") }).plateau)
        assertFalse(target(alter { it.copy(trackingType = "assisted_bodyweight") }).plateau)
    }

    private val source get() = File(requireNotNull(System.getProperty("user.dir")))
        .resolve("src/main/java/com/ironlog/app/ui/screens/home/HomeScreen.kt").readText()

    @Test fun `strength entry is unconditional and active identity does not require a title`() {
        assertFalse(source.contains("if (activePlan != null) {\n            item"))
        assertTrue(source.contains("observedSettings[\"active_workout_id\"]"))
        assertTrue(source.contains("onBrowsePrograms = onOpenProgramPicker"))
        assertTrue(source.contains("Start empty workout"))
    }

    @Test fun `all three intelligence modes share action recommendation and no periodic durable refresh`() {
        assertFalse(source.contains("activePlan?.days?.firstOrNull()"))
        val refreshEffect = source.substringBefore("gamificationVm.refreshFromHistory").substringAfterLast("LaunchedEffect(")
        assertFalse(refreshEffect.contains("nowEpochMs"))
    }

    @Test fun `weekly summary is consolidated shareable and milestones open status`() {
        assertFalse(source.contains("WeeklyGoalCard("))
        assertTrue(source.contains("onShare = {"))
        assertTrue(source.contains("onOpen = onOpenStatusWindow"))
        assertTrue(source.contains("bodyweight_goal"))
        assertFalse(source.contains("color = if (delta <= 0) c.success else c.warning"))
    }
}
