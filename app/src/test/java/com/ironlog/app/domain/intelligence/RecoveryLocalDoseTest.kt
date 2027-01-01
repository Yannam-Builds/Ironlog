package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class RecoveryLocalDoseTest {
    private val start = Instant.parse("2026-09-01T10:00:00Z")
    private val chest = HistoryExercise(name = "Custom chest press", primaryMuscle = "chest",
        trackingType = "weight_reps", muscleContributions = mapOf("Chest" to 1.0),
        sets = List(3) { HistoryExerciseSet(weight = 60.0, reps = 8.0, rir = 2.0) })
    private fun snapshot(exercises: List<HistoryExercise>, hours: Long = 24) = RecoveryReadinessEngine.snapshot(
        listOf(HistoryEntry("session", start.toString(), exercises = exercises)),
        nowEpochMs = start.plusSeconds(hours * 3600).toEpochMilli())

    @Test fun `unrelated leg dose and failure cannot change local chest recovery`() {
        val legs = HistoryExercise(name = "Squat", primaryMuscle = "quads", trackingType = "weight_reps",
            muscleContributions = mapOf("Quads" to 1.0),
            sets = List(8) { HistoryExerciseSet(weight = 100.0, reps = 8.0, rir = 0.0, type = "failure") })
        val alone = snapshot(listOf(chest))
        val combined = snapshot(listOf(chest, legs))
        assertEquals(alone.readiness.getValue("Push"), combined.readiness.getValue("Push"), 1e-12)
        assertEquals(alone.workloadEvidence["Push"], combined.workloadEvidence["Push"])
        assertTrue(combined.readiness.getValue("Legs") < 1.0)
    }

    @Test fun `failure flag RIR and RPE encode the same effort once`() {
        val base = HistoryExerciseSet(weight = 60.0, reps = 8.0)
        val encodings = listOf(base.copy(type = "failure"), base.copy(toFailure = true),
            base.copy(rir = 0.0), base.copy(rpe = 10.0), base.copy(type = "failure", toFailure = true, rir = 0.0, rpe = 10.0))
        val values = encodings.map { snapshot(listOf(chest.copy(sets = listOf(it)))).readiness.getValue("Push") }
        values.forEach { assertEquals(values.first(), it, 1e-12) }
    }

    @Test fun `duration crossing twelve seconds does not gain a repetition multiplier`() {
        val timed = chest.copy(name = "Custom chest hold", trackingType = "duration_weight")
        fun result(seconds: Double) = snapshot(listOf(timed.copy(sets = listOf(
            HistoryExerciseSet(weight = 60.0, reps = seconds, rir = 2.0))))).readiness.getValue("Push")
        // The current model counts timed sets, not seconds of work; do not invent a rep threshold.
        assertEquals(result(11.0), result(12.0), 1e-12)
    }

    @Test fun `local dose is finite deterministic and decays monotonically`() {
        listOf(1, 3, 8, 100).forEach { sets ->
            val exercise = chest.copy(sets = List(sets) { chest.sets.first() })
            var previous = 0.0
            listOf(0L, 1L, 8L, 24L, 48L, 168L).forEach { hours ->
                val first = snapshot(listOf(exercise), hours)
                assertEquals(first, snapshot(listOf(exercise), hours))
                val value = first.readiness.getValue("Push")
                assertTrue(value.isFinite() && value in 0.0..1.0 && value >= previous)
                previous = value
            }
        }
        assertTrue(snapshot(listOf(chest.copy(sets = List(8) { chest.sets.first() })) ).readiness.getValue("Push") <=
            snapshot(listOf(chest)).readiness.getValue("Push"))
    }
}
