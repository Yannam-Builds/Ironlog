package com.ironlog.app.ui.screens.workout

import com.ironlog.app.ui.model.*
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RecentPerformanceTest {
    private val now = Instant.parse("2026-09-05T10:00:00Z")
    private val exercise = HistoryExercise(exerciseId = "bench", name = "Bench", equipment = "Barbell", trackingType = "weight_reps",
        sets = listOf(HistoryExerciseSet(weight = 60.0, reps = 8.0, rir = 2.0)))
    private fun workout(id: String, date: String = "2026-09-04T10:00:00Z", day: String = "push", ex: HistoryExercise = exercise) =
        HistoryEntry(id, date, name = id, planDayUid = day, exercises = listOf(ex))

    @Test fun `recent history is ordered scoped and excludes future invalid and warmup rows`() {
        val rows = listOf(workout("old", "2026-09-01"), workout("new"),
            workout("future", "2026-09-06"), workout("other day", day = "other"),
            workout("warmups", ex = exercise.copy(sets = listOf(exercise.sets.first().copy(isWarmup = true)))),
            workout("invalid", ex = exercise.copy(sets = listOf(exercise.sets.first().copy(reps = 0.0)))))
        val result = recentPerformances(rows, exercise, "push", now, ZoneId.of("Asia/Kolkata"))
        assertEquals(listOf("new", "old"), result.map { it.workoutId })
        assertTrue(result.all { it.comparable })
    }

    @Test fun `historical equipment or tracking changes are visible as different setups`() {
        val rows = listOf(workout("machine", ex = exercise.copy(equipment = "Machine")),
            workout("hold", ex = exercise.copy(trackingType = "duration_weight")),
            workout("rename", ex = exercise.copy(name = "Old library name")))
        val result = recentPerformances(rows, exercise, null, now)
        assertFalse(result.single { it.workoutId == "machine" }.comparable)
        assertFalse(result.single { it.workoutId == "hold" }.comparable)
        assertTrue(result.single { it.workoutId == "rename" }.comparable)
        assertEquals("Old library name", result.single { it.workoutId == "rename" }.exercise.name)
    }

    @Test fun `timed and assisted displays preserve dimensions and effort unknowns`() {
        val timed = exercise.copy(trackingType = "duration_weight")
        assertEquals("60 kg · 30 s", recentSetLabel(timed, HistoryExerciseSet(weight = 60.0, reps = 30.0), "kg"))
        val assisted = exercise.copy(trackingType = "assisted_bodyweight")
        assertTrue(recentSetLabel(assisted, exercise.sets.first(), "kg").startsWith("60 kg assistance"))
        assertFalse(recentSetLabel(exercise, exercise.sets.first().copy(rir = null), "kg").contains("RIR"))
    }

    @Test fun `history and outgoing text keep seconds and distance separate from reps without sharing effort`() {
        val hold = exercise.copy(trackingType = "duration", sets = listOf(HistoryExerciseSet(weight = 0.0, reps = 42.0)))
        assertEquals("42 s", historySetSummary(hold, "lbs"))
        val row = exercise.copy(trackingType = "duration_distance", sets = listOf(HistoryExerciseSet(weight = 0.75, reps = 150.0)))
        assertEquals("0.75 km · 150 s", historySetSummary(row, "lbs"))
        assertEquals("60 kg × 8", historySetSummary(exercise, "kg"))
    }

    @Test fun `duplicate exercise slots stay separate and result limit is bounded`() {
        val rows = listOf(workout("twice").copy(exercises = listOf(exercise.copy(id = "a"), exercise.copy(id = "b"))))
        assertEquals(2, recentPerformances(rows, exercise, null, now).size)
        assertTrue(recentPerformances(rows, exercise, null, now, limit = 0).isEmpty())
    }
}
