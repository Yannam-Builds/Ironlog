package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import org.junit.Assert.*
import org.junit.Test

class BodyRecoverySnapshotTest {
    @Test fun `sternocostal workload remains separate from aggregated chest`() {
        val result = snapshot("midChest", "upperChest")
        assertTrue(result.bodyReadiness.getValue("midChest") < 1.0)
        assertTrue(result.bodyReadiness.getValue("chest") < result.bodyReadiness.getValue("midChest"))
        assertEquals(1, result.bodyWorkloadEvidence.getValue("midChest").size)
        assertEquals(2, result.bodyWorkloadEvidence.getValue("chest").size)
    }
    @Test fun `head workload remains independent and absent siblings stay unknown`() {
        val result = snapshot("bicepsLong")
        assertTrue(result.bodyReadiness.getValue("bicepsLong") < 1.0)
        assertFalse(result.bodyReadiness.containsKey("bicepsShort"))
        assertFalse(result.bodyReadiness.containsKey("brachialis"))
        assertEquals(result.bodyReadiness.getValue("bicepsLong"), result.bodyReadiness.getValue("biceps"), 0.00001)
        assertEquals(1, result.bodyWorkloadEvidence.getValue("biceps").size)
    }

    @Test fun `head pain does not flag sibling but parent pain conservatively flags children`() {
        val head = bodyRecoveryPainRegions(setOf("tricepsLong"))
        assertEquals(setOf("tricepsLong"), head)
        assertTrue(bodyRecoveryPainRegions(setOf("triceps")).containsAll(setOf("tricepsLong", "tricepsMedial", "tricepsLateral")))
    }

    @Test fun `parent dose sums child contributions before applying recovery decay`() {
        val doses = bodyRecoveryContributions(mapOf("bicepsLong" to 0.3, "bicepsShort" to 0.4, "brachialis" to 0.3))
        assertEquals(0.7, doses.getValue("biceps"), 0.00001)
        assertEquals(0.3, doses.getValue("brachialis"), 0.00001)
    }
    private val now = java.time.Instant.parse("2026-10-12T12:00:00Z").toEpochMilli()
    private fun exercise(muscle: String) = HistoryExercise(name = "Custom movement", trackingType = "weight_reps",
        muscleContributions = mapOf(muscle to 1.0), sets = listOf(HistoryExerciseSet(weight = 20.0, reps = 8.0)))
    private fun snapshot(vararg muscles: String) = RecoveryReadinessEngine.snapshot(listOf(
        HistoryEntry("workout", "2026-10-12T11:00:00Z", exercises = muscles.map(::exercise))), nowEpochMs = now)

    @Test fun `biceps workload does not color triceps and coarse coaching remains arms`() {
        val result = snapshot("bicepsLong")
        assertTrue(result.bodyReadiness.getValue("biceps") < 1.0)
        assertFalse(result.bodyReadiness.containsKey("triceps"))
        assertEquals("Custom movement", result.bodyWorkloadEvidence.getValue("biceps").single().exerciseName)
        assertTrue(result.readiness.getValue("Arms") < 1.0)
    }

    @Test fun `lat workload is independent of traps and retains exact evidence`() {
        val result = snapshot("lats")
        assertTrue(result.bodyReadiness.getValue("lats") < 1.0)
        assertFalse(result.bodyReadiness.containsKey("traps"))
        assertFalse(result.bodyWorkloadEvidence.containsKey("traps"))
    }

    @Test fun `unknown broad arms metadata cannot fabricate individual workload`() {
        val result = RecoveryReadinessEngine.snapshot(listOf(HistoryEntry("old", "2026-10-12T11:00:00Z",
            exercises = listOf(exercise("Arms").copy(primaryMuscle = "arms")))), nowEpochMs = now)
        assertTrue(result.bodyReadiness.isEmpty())
        assertTrue(result.readiness.containsKey("Arms"))
    }

    @Test fun `fine pain flags and legacy group flags retain restrictions independently`() {
        val fine = RecoveryReadinessEngine.snapshot(emptyList(), setOf("biceps"), nowEpochMs = now)
        assertEquals(0.0, fine.bodyReadiness.getValue("biceps"), 0.0)
        assertFalse(fine.bodyReadiness.containsKey("triceps"))
        assertEquals(0.0, fine.readiness.getValue("Arms"), 0.0)
        val legacy = RecoveryReadinessEngine.snapshot(emptyList(), setOf("Arms"), nowEpochMs = now)
        assertEquals(0.0, legacy.bodyReadiness.getValue("biceps"), 0.0)
        assertEquals(0.0, legacy.bodyReadiness.getValue("triceps"), 0.0)
    }
}
