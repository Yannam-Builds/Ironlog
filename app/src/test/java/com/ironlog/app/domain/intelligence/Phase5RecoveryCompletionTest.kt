package com.ironlog.app.domain.intelligence

import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class Phase5RecoveryCompletionTest {
    private val now = Instant.parse("2026-10-26T12:00:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private fun run(ended: Long = now - hour, sport: String = "RUN") = CardioSessionEntity().apply {
        uid = "cardio-1"; status = "COMPLETED"; this.sport = sport
        endedAtEpochMs = ended; startedAtEpochMs = ended - 2 * hour
        activeDurationMs = 90 * 60_000L; distanceMeters = 20000.0
    }
    private fun strength(at: Long) = HistoryEntry(id = "strength", date = Instant.ofEpochMilli(at).toString(),
        exercises = listOf(HistoryExercise(name = "Squat", primaryMuscle = "Quads",
            sets = listOf(HistoryExerciseSet(weight = 80.0, reps = 8.0)))))

    @Test fun `recent run and ride contribute only supported leg workload`() {
        for (sport in listOf("RUN", "BIKE")) {
            val result = RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(run(sport = sport)))
            assertEquals(setOf("Legs"), result.readiness.keys)
            assertTrue(result.readiness.getValue("Legs") < 1.0)
            assertEquals(setOf("quads", "hamstrings", "glutes", "calves"), result.bodyReadiness.keys)
            assertTrue(result.bodyReadiness.values.all { it < 1.0 })
            assertEquals(90.0, result.workloadEvidence.getValue("Legs").single().cardioMinutes!!, 0.001)
            assertEquals(0, result.workloadEvidence.getValue("Legs").single().workingSets)
        }
    }
    @Test fun `fourteen day window excludes stale workload and includes exact boundary`() {
        val boundary = now - 336 * hour
        assertFalse(RecoveryReadinessEngine.snapshot(listOf(strength(boundary)), nowEpochMs = now).readiness.isEmpty())
        assertFalse(RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(run(boundary))).readiness.isEmpty())
        val old = RecoveryReadinessEngine.snapshot(listOf(strength(boundary - 1)), nowEpochMs = now, cardioSessions = listOf(run(boundary - 1)))
        assertTrue(old.readiness.values.all { it == 1.0 }); assertTrue(old.workloadEvidence.isEmpty()); assertTrue(old.score.hasEvidence)
        assertTrue(old.score.explanation.contains("baseline"))
    }
    @Test fun `uncompleted future malformed and empty cardio summaries are not evidence`() {
        val rejected = listOf(run().apply { status = "PAUSED" }, run(now + 1),
            run().apply { startedAtEpochMs = now }, run().apply { sport = "UNKNOWN" },
            run().apply { activeDurationMs = 0; distanceMeters = Double.NaN })
        val result = RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = rejected)
        assertTrue(result.readiness.isEmpty()); assertFalse(result.score.hasEvidence)
    }
    @Test fun `paused elapsed duration is never used as active workload`() {
        val empty = run().apply { activeDurationMs = 0; distanceMeters = 0.0; elapsedDurationMs = 10 * hour }
        assertTrue(RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(empty)).readiness.isEmpty())
        val invalid = run().apply { activeDurationMs = Long.MAX_VALUE }
        val bounded = run().apply { activeDurationMs = 2 * hour }
        assertEquals(RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(bounded)).readiness,
            RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = now, cardioSessions = listOf(invalid)).readiness)
    }
    @Test fun `detail history ranges still include old source rows without changing current fatigue`() {
        val history = listOf(strength(now - 20 * 24 * hour))
        assertTrue(bodyRecoveryEvidenceWindow(history, emptyList(), "quads", 7, now).isEmpty())
        assertEquals(1, bodyRecoveryEvidenceWindow(history, emptyList(), "quads", 30, now).size)
        assertTrue(RecoveryReadinessEngine.snapshot(history, nowEpochMs = now).workloadEvidence.isEmpty())
        val oldRun = run(now - 20 * 24 * hour)
        assertEquals(1, bodyRecoveryEvidenceWindow(emptyList(), listOf(oldRun), "quads", 30, now).size)
    }
    @Test fun `shared readiness bands include exact sixty five and eighty five boundaries`() {
        assertEquals("fatigued", RecoveryReadinessPolicy.state(64))
        assertEquals("recovering", RecoveryReadinessPolicy.state(65))
        assertEquals("recovering", RecoveryReadinessPolicy.state(84))
        assertEquals("ready", RecoveryReadinessPolicy.state(85))
        assertEquals("recovering", RecoveryReadinessEngine.score(mapOf("Legs" to 0.65)).state)
    }
    @Test fun `today trend matches current snapshot and past points do not inherit check in or pain`() {
        val history = listOf(strength(now - 30 * hour))
        val manual = ManualRecoveryInput(soreness = 5, sleepQuality = 1, energy = 1, recordedAt = now)
        val flags = setOf("quads")
        val cardio = listOf(run(now - 26 * hour))
        val trend = RecoveryReadinessEngine.trend14(history, flags, manual, now, ZoneId.of("UTC"), cardio)
        val baseline = RecoveryReadinessEngine.trend14(history, nowEpochMs = now, zoneId = ZoneId.of("UTC"), cardioSessions = cardio)
        assertEquals(14, trend.size)
        assertEquals(RecoveryReadinessEngine.snapshot(history, flags, manual, now, ZoneId.of("UTC"), cardio).score.scoreOrNull, trend.last().second)
        assertEquals(baseline.dropLast(1), trend.dropLast(1))
        assertNotEquals(baseline.last().second, trend.last().second)
    }

    @Test fun `trend matches daily full snapshots across a clock change without a second history scan`() {
        val zone = ZoneId.of("Europe/Warsaw") // October 25 has 25 hours.
        val localNow = Instant.ofEpochMilli(now).atZone(zone)
        val history = listOf(strength(now - 9 * 24 * hour), strength(now - 33 * hour),
            strength(now - hour), strength(now + hour))
        val cardio = listOf(run(now - 48 * hour), run(now - 5 * hour, "BIKE"))
        val flags = setOf("quads")
        val checkIn = ManualRecoveryInput(energy = 5, recordedAt = now)
        val calibration = mapOf("Legs" to 1.17)
        val expected = (13 downTo 0).map { daysBack ->
            val at = localNow.minusDays(daysBack.toLong())
            at.toLocalDate().toString() to RecoveryReadinessEngine.snapshot(
                history, if (daysBack == 0) flags else emptySet(), checkIn.takeIf { daysBack == 0 },
                at.toInstant().toEpochMilli(), zone, cardio, calibration,
            ).score.scoreOrNull
        }
        var reads = 0
        val counted = object : AbstractList<HistoryEntry>() {
            override val size = history.size
            override fun get(index: Int): HistoryEntry {
                reads++
                return history[index]
            }
        }
        val actual = RecoveryReadinessEngine.trend14(counted, flags, checkIn, now, zone, cardio, calibration)
        assertEquals(expected, actual)
        assertNull(actual.first().second)
        assertTrue("At most one history pass per day, saw $reads reads", reads <= 14 * history.size)
    }
}
