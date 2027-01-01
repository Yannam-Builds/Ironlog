package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class TrainingIntelligenceCompletionTest {
    private val clock = Clock.fixed(Instant.parse("2026-10-26T20:00:00Z"), ZoneOffset.UTC)
    private fun exercise(id: String = "bench", weight: Double = 100.0, count: Int = 1) = HistoryExercise(
        exerciseId = id, name = "Barbell Bench Press", primaryMuscle = "Chest", secondaryMuscles = listOf("Triceps", "Shoulders"),
        trackingType = "weight_reps", muscleContributions = mapOf("midChest" to .6, "frontDelts" to .2, "tricepsLong" to .2),
        sets = List(count) { HistoryExerciseSet(weight = weight, reps = 5.0) },
    )
    private fun session(id: String, date: String, vararg exercises: HistoryExercise) = HistoryEntry(id, date, exercises = exercises.toList())

    @Test fun `reference credits do not renormalize primary and secondary groups`() {
        val result = TrainingIntelligenceEngine.build(listOf(session("now", "2026-10-26T12:00:00Z", exercise(count = 3))), clock = clock)
        assertEquals(3.0, result.volumeLandmarks.getValue("Chest").referenceSets, .001)
        assertEquals(1.5, result.volumeLandmarks.getValue("Arms").referenceSets, .001)
        assertEquals(1.5, result.volumeLandmarks.getValue("Shoulders").referenceSets, .001)
        assertEquals(1.8, result.fractionalExposureByMuscle.getValue("Chest"), .001)
        assertEquals(3.0, result.fractionalExposureByMuscle.values.sum(), .001)
    }

    @Test fun `half credit below reference band remains low rather than rounding into band`() {
        val ex = exercise(count = 19).copy(primaryMuscle = "Shoulders", secondaryMuscles = listOf("Chest"))
        val result = TrainingIntelligenceEngine.build(listOf(session("now", "2026-10-26T12:00:00Z", ex)), clock = clock)
        assertEquals(9.5, result.volumeLandmarks.getValue("Chest").referenceSets, .001)
        assertEquals("low", result.volumeLandmarks.getValue("Chest").status)
    }

    @Test fun `two improving exercises in one session count two PRs`() {
        val history = listOf(
            session("base", "2026-10-24T12:00:00Z", exercise("a", 80.0), exercise("b", 80.0)),
            session("next", "2026-10-25T12:00:00Z", exercise("a", 90.0), exercise("b", 90.0)),
        )
        val result = TrainingIntelligenceEngine.build(history, clock = clock)
        assertEquals(2, result.prLast30)
        assertEquals(1f, result.prVelocity30d, .001f)
    }

    @Test fun `repeated exercise rows establish one baseline per session`() {
        val result = TrainingIntelligenceEngine.build(listOf(session("first", "2026-10-25T12:00:00Z", exercise(weight = 80.0), exercise(weight = 100.0))), clock = clock)
        assertEquals(0, result.prLast30)
    }

    @Test fun `dumbbell squat does not trigger axial heavy load warning`() {
        val history = (24..26).map { day -> session("$day", "2026-10-${day}T12:00:00Z", exercise().copy(name = "Dumbbell Squat", equipment = "Dumbbell")) }
        assertFalse(TrainingIntelligenceEngine.build(history, clock = clock).neuralFatigue.isFlagged)
        val barbell = history.map { it.copy(exercises = listOf(exercise().copy(name = "Barbell Squat", equipment = "Barbell"))) }
        assertTrue(TrainingIntelligenceEngine.build(barbell, clock = clock).neuralFatigue.isFlagged)
    }

    @Test fun `performance windows compare relative e1RM rather than session tonnage`() {
        val history = (20..22).flatMap { day -> listOf(
            session("am-$day", "2026-10-${day}T08:00:00Z", exercise(weight = 100.0)),
            session("pm-$day", "2026-10-${day}T18:00:00Z", exercise(weight = 80.0, count = 10)),
        ) }
        assertTrue(TrainingIntelligenceEngine.build(history, clock = clock).bestWindow.startsWith("Morning leads your relative e1RM"))
    }

    @Test fun `progression prompt converts kilograms to preferred display unit`() {
        val prompt = buildProgressionExplanationPrompt("Bench", 100.0, 5, "steady", ResolvedProgressionPolicy.conservativeDefault(), "lbs")
        assertTrue(prompt.contains("220 lb"))
        assertFalse(prompt.contains("100.0 kg"))
    }
}
