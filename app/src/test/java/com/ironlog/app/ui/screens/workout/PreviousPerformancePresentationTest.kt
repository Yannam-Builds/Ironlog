package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.training.TrackingMode
import com.ironlog.app.ui.model.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PreviousPerformancePresentationTest {
    @Test fun `distance and timed evidence retains dimensions in pounds`() {
        assertEquals("1.625 km · 300.5 s", previousSetLabel(1.625, 300.5, TrackingMode.DURATION_DISTANCE, "lbs"))
        assertEquals("30.5 s", previousSetLabel(0.0, 30.5, TrackingMode.DURATION, "lbs"))
        assertEquals("22.046226 lb · 30.5 s", previousSetLabel(10.0, 30.5, TrackingMode.WEIGHTED_DURATION, "lbs"))
    }

    @Test fun `load and repetition decimals and bodyweight semantics remain visible`() {
        assertEquals("80.125 kg × 5.5", previousSetLabel(80.125, 5.5, TrackingMode.LOAD_REPS, "kg"))
        assertEquals("20 kg assistance × 8", previousSetLabel(20.0, 8.0, TrackingMode.ASSISTED_REPS, "kg"))
        assertEquals("BW × 8", previousSetLabel(0.0, 8.0, TrackingMode.BODYWEIGHT_REPS, "kg"))
        assertEquals("BW + 5.125 kg × 8", previousSetLabel(5.125, 8.0, TrackingMode.ADDED_LOAD_REPS, "kg"))
    }

    private val now = Instant.parse("2026-10-12T12:00:00Z")
    private val current = HistoryExercise(exerciseId = "bench", name = "Bench", equipment = "barbell",
        trackingType = "weight_reps", sets = listOf(HistoryExerciseSet(weight = 80.0, reps = 5.0)))
    private fun history(id: String, exercise: HistoryExercise = current, day: String = "heavy") =
        HistoryEntry(id, "2026-10-11T12:00:00Z", planDayUid = day, exercises = listOf(exercise))

    @Test fun `incompatible same day evidence remains context but cannot hide empty source state`() {
        val rows = listOf(history("machine", current.copy(equipment = "machine")), history("light", day = "light"))
        assertEquals(1, recentPerformances(rows, current, "heavy", now).size)
        assertFalse(hasCompatiblePreviousSource(rows, current, "heavy", now))
        assertTrue(hasCompatiblePreviousSource(rows, current, null, now))
    }

    @Test fun `bounded context list does not hide an older compatible source`() {
        val rows = (1..25).map { history("machine$it", current.copy(equipment = "machine")) } + history("valid")
        assertTrue(hasCompatiblePreviousSource(rows, current, "heavy", now))
        val warmups = current.copy(sets = listOf(current.sets.single().copy(isWarmup = true)))
        assertFalse(hasCompatiblePreviousSource(listOf(history("warmup", warmups)), current, "heavy", now))
        assertFalse(hasCompatiblePreviousSource(listOf(history("future").copy(date = "2026-10-13")), current, "heavy", now))
    }
}
