package com.ironlog.app.ui.screens.stats

import com.ironlog.app.domain.training.OneRmFormula
import com.ironlog.app.ui.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class Phase5AnalyticsCompletionTest {
    private val now = Instant.parse("2026-10-26T12:00:00Z")
    private fun session(date: String, sets: List<HistoryExerciseSet>, tracking: String = "weight_reps", equipment: String = "barbell") =
        HistoryEntry(date, date, exercises = listOf(HistoryExercise(exerciseId = "bench", name = "Bench", trackingType = tracking,
            equipment = equipment, sets = sets, muscleContributions = mapOf("midChest" to .6, "triceps" to .4))))
    @Test fun `drill resolves persisted contributions and excludes flagged warmups and invalid work`() {
        val history = listOf(session("2026-10-25", listOf(HistoryExerciseSet(weight=50.0,reps=10.0),
            HistoryExerciseSet(weight=100.0,reps=10.0,isWarmup=true), HistoryExerciseSet(weight=50.0,reps=0.0))))
        val row = muscleDrillExercises(history, "midChest").single()
        assertEquals(1, row.second)
        assertEquals(500.0, row.third, 0.0)
        assertEquals(1, actualWorkingSetCount(history))
        val assisted = listOf(session("2026-10-25",listOf(HistoryExerciseSet(weight=50.0,reps=10.0)),tracking="assisted_bodyweight"))
        assertEquals(0.0,muscleDrillExercises(assisted,"midChest").single().third,0.0)

        assertTrue(muscleDrillExercises(history, "quads").isEmpty())
    }
    @Test fun `program periods share the same dynamic duration and reject future dates`() {
        assertEquals(28, programAnalyticsDays(4))
        val history = listOf(0L,27L,28L,55L,56L,-1L).map { age -> session(now.atZone(ZoneOffset.UTC).toLocalDate().minusDays(age).toString(), emptyList()) }
        val windows = analyticsWindows(history, 28, false, now, ZoneOffset.UTC)
        assertEquals(2, windows.first.size)
        assertEquals(2, windows.second.size)
        assertEquals(Triple(0,0,0), analyticsBalance(0,0,0))
    }
    @Test fun `chart uses local legacy dates ignores malformed future rows and labels midpoint`() {
        val history = listOf(session("2026-10-25",emptyList()), session("2026-10-25T22:00:00Z",emptyList()),
            session("bad",emptyList()), session("2999-01-01",emptyList()))
        val points = analyticsSessionChart(history, "30D", now, ZoneOffset.UTC)
        assertEquals(2, points.sumOf { it.value })
        assertTrue(points[points.size/2].label.isNotBlank())
        assertEquals(2, analyticsSessionChart(history, "All", now, ZoneOffset.UTC).sumOf { it.value })
        assertEquals(6f, boundedChartControlY(-10f,6f,100f),0f)
        assertEquals(100f, boundedChartControlY(120f,6f,100f),0f)
    }
    @Test fun `exact rep matrix never fabricates heavier low-rep sets and keeps equipment separate`() {
        val history = listOf(session("2026-10-25",listOf(HistoryExerciseSet(weight=60.0,reps=5.0),HistoryExerciseSet(weight=80.0,reps=8.0))),
            session("2026-10-24", listOf(HistoryExerciseSet(weight=90.0,reps=5.0)),equipment="machine"),
            session("2026-10-23",listOf(HistoryExerciseSet(weight=200.0,reps=5.0)),tracking="assisted_bodyweight"))
        val records = achievedRepRecords(history,"Bench",now=now,zone=ZoneOffset.UTC)
        assertEquals(3, records.size)
        assertFalse(records.any { it.reps == 1 })
        assertEquals(60.0,records.single { it.reps==5 && it.equipment=="barbell" }.weightKg,0.0)
        assertEquals("2026-10-25", records.single { it.reps==8 }.occurredAt.atZone(ZoneOffset.UTC).toLocalDate().toString())
        assertTrue(achievedRepRecords(history,"Bench",Instant.parse("2026-10-25T23:00:00Z"),now,ZoneOffset.UTC).isEmpty())
    }
    @Test fun `formula estimates are distinct finite and preserve actual single reps`() {
        assertEquals(100.0,OneRmFormula.EPLEY.estimate(100.0,1.0)!!,0.0)
        assertEquals(120.0,OneRmFormula.EPLEY.estimate(100.0,6.0)!!,.00001)
        assertEquals(3600.0/31,OneRmFormula.BRZYCKI.estimate(100.0,6.0)!!,.00001)
        assertEquals(100.0*Math.pow(6.0,.1),OneRmFormula.LOMBARDI.estimate(100.0,6.0)!!,.00001)
        assertNull(OneRmFormula.BRZYCKI.estimate(100.0,37.0))
        assertEquals(OneRmFormula.EPLEY,OneRmFormula.fromSetting("corrupt"))
        val history=listOf(session("2026-10-25",listOf(HistoryExerciseSet(weight=100.0,reps=6.0))))
        val row=buildExerciseTrendLocal(history,"Bench",formula=OneRmFormula.BRZYCKI).single()
        assertEquals(3600.0/31,row.e1rm,.00001)
        assertEquals(100.0,row.estimateSetWeightKg!!,0.0)
        assertEquals(6.0,row.estimateSetReps!!,0.0)
    }
}
