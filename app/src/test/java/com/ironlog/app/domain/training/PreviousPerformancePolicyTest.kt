package com.ironlog.app.domain.training

import org.junit.Assert.*
import org.junit.Test

class PreviousPerformancePolicyTest {
    @Test fun `copy input preserves decimal load and converts pounds without changing distance`() {
        assertEquals("80.125", PreviousPerformancePolicy.inputLoad(80.125, "kg"))
        val pounds = PreviousPerformancePolicy.inputLoad(80.125, "lbs").toDouble()
        assertEquals(80.125, com.ironlog.app.util.convertUnitToKg(pounds, "lbs"), 0.000001)
        assertEquals("1.625", PreviousPerformancePolicy.inputLoad(1.625, "lbs", TrackingMode.DURATION_DISTANCE))
    }

    private val context = PreviousPerformanceContext("bench", "monday", TrackingMode.LOAD_REPS, "barbell")
    private fun candidate(id: String, day: String?, time: Long, weight: Double,
        setup: PreviousPerformanceContext = context, row: Int = 0, imported: Boolean = false) =
        PreviousPerformanceCandidate(id, "$id-$row", day, time, row, setup, listOf(weight), imported)

    @Test fun `same plan day chooses heavy Monday while any workout chooses recent light Thursday`() {
        val rows = listOf(candidate("heavy", "monday", 1000, 80.0), candidate("light", "thursday", 2000, 60.0))
        assertEquals(80.0, PreviousPerformancePolicy.select(rows, context, PreviousPerformanceScope.SAME_PLAN_DAY, 3000)?.workingSets?.single())
        assertEquals(60.0, PreviousPerformancePolicy.select(rows, context, PreviousPerformanceScope.ANY_WORKOUT, 3000)?.workingSets?.single())
    }

    @Test fun `missing or unmatched day is empty without any workout fallback`() {
        val rows = listOf(candidate("other", "thursday", 2000, 60.0))
        assertNull(PreviousPerformancePolicy.select(rows, context, PreviousPerformanceScope.SAME_PLAN_DAY, 3000))
        assertNull(PreviousPerformancePolicy.select(rows, context.copy(planDayUid = null), PreviousPerformanceScope.SAME_PLAN_DAY, 3000))
    }

    @Test fun `future empty and incompatible setup are excluded before choosing evidence`() {
        val rows = listOf(candidate("valid", "monday", 1000, 80.125),
            candidate("future", "monday", 4000, 100.0),
            candidate("machine", "monday", 2000, 90.0, context.copy(equipment = "machine")),
            candidate("timed", "monday", 2500, 90.0, context.copy(tracking = TrackingMode.WEIGHTED_DURATION)),
            candidate("empty", "monday", 2800, 90.0).copy(workingSets = emptyList()))
        val result = PreviousPerformancePolicy.select(rows, context, PreviousPerformanceScope.ANY_WORKOUT, 3000)
        assertEquals("valid", result?.workoutId)
        assertEquals(80.125, result?.workingSets?.single())
    }

    @Test fun `duplicate exercise rows retain stable occurrence identity and chronological order`() {
        val rows = listOf(candidate("session", "monday", 1000, 90.0, row = 1),
            candidate("session", "monday", 1000, 80.0, row = 0))
        assertEquals("session-0", PreviousPerformancePolicy.select(rows, context, PreviousPerformanceScope.ANY_WORKOUT, 3000)?.workoutExerciseId)
    }

    @Test fun `import provenance and decimal canonical load survive selection`() {
        val result = PreviousPerformancePolicy.select(listOf(candidate("imported", "monday", 1000, 81.647, imported = true)), context,
            PreviousPerformanceScope.ANY_WORKOUT, 3000)
        assertTrue(result!!.imported)
        assertEquals(81.647, result.workingSets.single(), 0.000001)
    }

    @Test fun `unknown tracking and unrecorded equipment cannot become comparable targets`() {
        assertFalse(PreviousPerformancePolicy.compatible(context, context.copy(tracking = TrackingMode.UNKNOWN)))
        assertFalse(PreviousPerformancePolicy.compatible(context, context.copy(equipment = "")))
        assertFalse(PreviousPerformancePolicy.compatible(context, context.copy(exerciseId = "different")))
        assertTrue(PreviousPerformancePolicy.compatible(context, context.copy(equipment = " BARBELL ")))
    }
}
