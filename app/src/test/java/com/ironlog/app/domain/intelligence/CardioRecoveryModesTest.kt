package com.ironlog.app.domain.intelligence

import com.ironlog.app.data.objectbox.CardioSessionEntity
import org.junit.Assert.*
import org.junit.Test

class CardioRecoveryModesTest {
    private val now = 1800000000000L
    private fun activity(sport: String) = CardioSessionEntity().apply {
        uid = "manual-$sport"; this.sport = sport; status = "COMPLETED"
        startedAtEpochMs = now - 3600000; endedAtEpochMs = now - 1800000
        activeDurationMs = 1800000; distanceMeters = 0.0
    }
    @Test fun `new modes contribute completed duration without requiring synthetic distance`() {
        listOf("WALK", "TREADMILL", "STATIONARY_BIKE", "ROWER", "STAIRMASTER").forEach { sport ->
            val snapshot = RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(activity(sport)))
            assertTrue(sport, snapshot.bodyReadiness.isNotEmpty())
            assertTrue(snapshot.bodyReadiness.values.all { it < 1.0 })
            assertTrue(snapshot.bodyWorkloadEvidence.values.flatten().all { it.cardioMinutes == 30.0 && it.workingSets == 0 })
        }
    }
    @Test fun `rower includes pulling workload and indoor distance does not invent intensity`() {
        val row = activity("ROWER")
        val before = RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(row))
        assertTrue(before.bodyReadiness.containsKey("lats"))
        assertFalse(before.bodyReadiness.containsKey("bicepsLong"))
        row.distanceMeters = 99999999.0
        assertEquals(before, RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(row)))
        row.status = "AUTOPAUSED"
        assertTrue(RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(row)).bodyReadiness.isEmpty())
    }

    @Test fun `indoor workload evidence displays the exact manual activity labels`() {
        val labels = mapOf(
            "TREADMILL" to "Treadmill · manual",
            "STATIONARY_BIKE" to "Stationary bike · manual",
            "STAIRMASTER" to "StairMaster · manual",
            "ROWER" to "Rower · manual",
        )
        for ((sport, label) in labels) {
            val snapshot = RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(activity(sport)))
            assertEquals(setOf(label), snapshot.bodyWorkloadEvidence.values.flatten().map { it.exerciseName }.toSet())
        }
    }
}
