package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.*
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RecoveryEvidenceTest {
    @Test fun `chest and abdominal overlays retain duplicate named exercise rows and their set counts`() {
        for (muscles in listOf(mapOf("upperChest" to .5, "lowerChest" to .5),
            mapOf("upperAbs" to .5, "lowerAbs" to .5))) {
            val region = if (muscles.keys.first().contains("Chest")) "chest" else "abs"
            val rows = listOf(1, 3).mapIndexed { index, count -> HistoryExercise(
                id = "row-$index", name = "Repeated movement", trackingType = "weight_reps",
                muscleContributions = muscles,
                sets = List(count) { HistoryExerciseSet(weight = 30.0, reps = 8.0) }) }
            val result = RecoveryReadinessEngine.snapshot(listOf(HistoryEntry("session", "2026-09-01T09:00:00Z", exercises = rows)), nowEpochMs = now)
            val evidence = result.bodyWorkloadEvidence.getValue(region)
            assertEquals(listOf(1, 3), evidence.map { it.workingSets })
            evidence.forEach { assertEquals(1.0, it.contribution, 1e-12) }
        }
    }

    @Test fun `blank imported history identities retain separate deterministic overlay evidence`() {
        val exercise = HistoryExercise(name = "Repeated chest", trackingType = "weight_reps",
            muscleContributions = mapOf("midChest" to 1.0),
            sets = listOf(HistoryExerciseSet(weight = 30.0, reps = 8.0)))
        val history = List(2) { HistoryEntry("", "2026-09-01T09:00:00Z", exercises = listOf(exercise, exercise.copy(sets = List(3) { exercise.sets.first() }))) }
        val first = RecoveryReadinessEngine.snapshot(history, nowEpochMs = now)
        assertEquals(listOf(1, 3, 1, 3), first.bodyWorkloadEvidence.getValue("chest").map { it.workingSets })
        assertEquals(first, RecoveryReadinessEngine.snapshot(history, nowEpochMs = now))
    }

    @Test fun `single mapped fatigued region is not described as most recovered`() {
        val advice = RecoveryReadinessEngine.suggestions(mapOf("Push" to .4)).joinToString(" ")
        assertFalse(advice.contains("most recovered"))
        assertTrue(advice.contains("reduce volume"))
    }
    @Test fun `single recovered region does not imply full body evidence`() {
        val advice = RecoveryReadinessEngine.suggestions(mapOf("Push" to .95)).joinToString(" ")
        assertFalse(advice.contains("most recovered"))
        assertTrue(advice.contains("Push"))
    }
    private val now = Instant.parse("2026-09-01T10:00:00Z").toEpochMilli()
    @Test fun `no workload with positive checkin is unknown not ready`() {
        val regions = RecoveryReadinessEngine.readinessByRegion(emptyList(), nowEpochMs = now)
        assertTrue(regions.isEmpty())
        val score = RecoveryReadinessEngine.score(regions, ManualRecoveryInput(1, 5, 5, recordedAt = now), now)
        assertEquals("unknown", score.state)
        assertNull(score.scoreOrNull)
    }
    @Test fun `unknown region pain remains explicit without inventing other region evidence`() {
        val snapshot = RecoveryReadinessEngine.snapshot(emptyList(), setOf("Push"), nowEpochMs = now)
        assertEquals(mapOf("Push" to 0.0), snapshot.readiness)
        assertTrue(snapshot.workloadEvidence.isEmpty())
        assertEquals("pain flagged", snapshot.score.state)
    }
    @Test fun `snapshot explanations only include valid mapped working sets`() {
        val ex = HistoryExercise(name = "Custom chest", primaryMuscle = "chest", sets = listOf(
            HistoryExerciseSet(weight = 30.0, reps = 10.0), HistoryExerciseSet(weight = 90.0, reps = 10.0, isWarmup = true)))
        val history = listOf(HistoryEntry("source", "2026-09-01T09:00:00Z", exercises = listOf(ex)))
        val snapshot = RecoveryReadinessEngine.snapshot(history, nowEpochMs = now)
        assertTrue("Chest workload is mapped", "Push" in snapshot.readiness)
        assertFalse("No leg workload was recorded", "Legs" in snapshot.readiness)
        val evidence = snapshot.workloadEvidence.getValue("Push").single()
        assertEquals("source", evidence.workoutId)
        assertEquals(1, evidence.workingSets)
        assertEquals("Custom chest", evidence.exerciseName)
    }
    @Test fun `date only workload uses explicitly selected timezone`() {
        val history = listOf(HistoryEntry("local", "2026-09-01", exercises = listOf(
            HistoryExercise(name = "Bench Press", sets = listOf(HistoryExerciseSet(weight = 60.0, reps = 8.0))))))
        val instant = Instant.parse("2026-08-31T20:00:00Z").toEpochMilli()
        assertTrue(RecoveryReadinessEngine.snapshot(history, nowEpochMs = instant, zoneId = ZoneId.of("Asia/Kolkata")).readiness.isNotEmpty())
        assertTrue(RecoveryReadinessEngine.snapshot(history, nowEpochMs = instant, zoneId = ZoneId.of("America/Los_Angeles")).readiness.isEmpty())
    }
}
