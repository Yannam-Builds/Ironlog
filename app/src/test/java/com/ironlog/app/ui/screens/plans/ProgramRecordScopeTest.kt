package com.ironlog.app.ui.screens.plans

import com.ironlog.app.ui.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ProgramRecordScopeTest {
    private val now = Instant.parse("2026-10-21T12:00:00Z")
    private fun lift(id: String, load: Double, reps: Double = 5.0, warmup: Boolean = false) =
        HistoryExercise(id = "row-$id", exerciseId = id, name = id, equipment = "Barbell",
            trackingType = "weight_reps", sets = listOf(HistoryExerciseSet(id = "set-$id", weight = load, reps = reps, isWarmup = warmup)))
    private fun session(id: String, day: String?, date: String, vararg lifts: HistoryExercise) =
        HistoryEntry(id, date, planDayUid = day, exercises = lifts.toList())
    private val days = listOf(UiPlanDay("plan-day", "Push", exercises = listOf(
        UiPlanExercise("p1", "bench", "Bench", 3, "5", 120),
        UiPlanExercise("p2", "curl", "Curl", 3, "8", 90))))

    @Test fun recordsRequireBothPlanProvenanceAndExerciseIdentity() {
        val history = listOf(
            session("baseline", null, "2026-10-01", lift("bench", 50.0), lift("curl", 10.0)),
            session("unrelated", "other", "2026-10-02", lift("bench", 100.0)),
            session("linked", "plan-day", "2026-10-03", lift("bench", 80.0), lift("squat", 200.0), lift("curl", 12.0)),
        )
        val records = programLiftRecords(history, days, now)
        assertEquals(listOf("curl"), records.map { it.key.exerciseIdentity })
        assertEquals("linked", records.single().workoutId)
        assertEquals(20.0, programRecordGainPercent(records.single()), 0.0001)
        assertTrue(programLiftRecords(history, emptyList(), now).isEmpty())
    }

    @Test fun ranksWithinExerciseGainInsteadOfComparingRawLoadsAndReprojectsAfterDeletion() {
        val history = listOf(
            session("baseline", null, "2026-10-01", lift("bench", 100.0), lift("curl", 10.0)),
            session("record", "plan-day", "2026-10-03", lift("bench", 105.0), lift("curl", 12.0)),
        )
        assertEquals(listOf("curl", "bench"), programLiftRecords(history, days, now).map { it.key.exerciseIdentity })
        assertTrue(programLiftRecords(history.dropLast(1), days, now).isEmpty())
    }

    @Test fun excludesFirstObservationsWarmupsInvalidAndFutureSets() {
        val history = listOf(
            session("first", "plan-day", "2026-10-01", lift("bench", 50.0)),
            session("warmup", "plan-day", "2026-10-02", lift("bench", 200.0, warmup = true)),
            session("invalid", "plan-day", "2026-10-03", lift("bench", Double.NaN)),
            session("future", "plan-day", "2027-10-01", lift("bench", 300.0)),
        )
        assertTrue(programLiftRecords(history, days, now).isEmpty())
    }

    @Test fun resetStartsANewComparisonWindowInsteadOfResurrectingEarlierRecords() {
        val history = listOf(
            session("baseline", null, "2026-10-01", lift("bench", 50.0)),
            session("old-record", "plan-day", "2026-10-02", lift("bench", 60.0)),
            session("new-baseline", "plan-day", "2026-10-04", lift("bench", 65.0)),
        )
        assertTrue(programLiftRecords(history, days, now, Instant.parse("2026-10-03T00:00:00Z")).isEmpty())
    }
}
