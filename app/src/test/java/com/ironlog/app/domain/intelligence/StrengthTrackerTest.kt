package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import java.time.Instant
import java.time.ZoneId
import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parity with tools/ml/strength_tracker.py plus statistical checks of the port. */
class StrengthTrackerTest {
    private val t0 = Instant.parse("2026-01-05T10:00:00Z")
    private fun obs(day: Int, kg: Double) = StrengthObservation(t0.plusSeconds(day * 86_400L), kg)

    @Test fun `weight-dependent formula matches the published equation`() {
        assertEquals(134.91058, WeightDependentOneRm.estimate(100.0, 10.0)!!, 1e-4)
        assertEquals(72.03181, WeightDependentOneRm.estimate(60.0, 5.0)!!, 1e-4)
        assertEquals(17.18392, WeightDependentOneRm.estimate(1.5, 8.0)!!, 1e-4) // k(w) floor of 0.5
        assertEquals(80.0, WeightDependentOneRm.estimate(80.0, 1.0)!!, 1e-9)
        assertNull(WeightDependentOneRm.estimate(80.0, 31.0))
    }

    @Test fun `kalman output matches the python reference exactly`() {
        val days = listOf(0, 3, 7, 10, 14, 17, 21, 24, 28, 31, 35, 38, 42, 45, 49, 52, 56, 59, 63, 66, 70, 73, 77, 80, 84, 87, 91)
        val kg = listOf(100, 102, 99, 103, 101, 104, 102, 105, 103, 104, 106, 103, 105, 107, 104, 106, 108, 105, 107, 109, 106, 108, 110, 107, 109, 111, 108)
        val est = StrengthTracker.track(days.zip(kg).map { (d, k) -> obs(d, k.toDouble()) }, 0.08)!!
        assertEquals(107.86776716, est.oneRmKg, 1e-6)
        assertEquals(106.17492570, est.lowKg, 1e-6)
        assertEquals(0.07449452, est.windowChange!!, 1e-6)
        assertEquals(0.01856865, est.expectedWindowChange!!, 1e-6)
        assertEquals(LiftTrendState.PROGRESSING, est.state)
    }

    @Test fun `a sudden drop is detected and the estimate re-anchors like the python reference`() {
        val series = (0 until 40).map { obs(it * 3, if (it < 30) 100.0 else 92.0) }
        val est = StrengthTracker.track(series, 0.05)!!
        assertEquals(92.461477, est.oneRmKg, 1e-5)
        assertEquals(1, est.changePointsDetected)
        assertEquals(LiftTrendState.REGRESSING, est.state)
    }

    @Test fun `clean trends are classified`() {
        fun series(rate: Double) = (0 until 40).map { obs(it * 3, 100.0 * exp(rate * it * 3 / 365.25)) }
        assertEquals(LiftTrendState.PROGRESSING, StrengthTracker.track(series(0.30), 0.08)!!.state)
        assertEquals(LiftTrendState.STALLED, StrengthTracker.track(series(0.0), 0.25)!!.state)
        assertEquals(LiftTrendState.REGRESSING, StrengthTracker.track(series(-0.30), 0.05)!!.state)
        assertEquals(LiftTrendState.INSUFFICIENT, StrengthTracker.track(series(0.1).take(2), 0.05)!!.state)
        // Three weeks is too short to judge anything.
        assertEquals(LiftTrendState.UNCLEAR, StrengthTracker.track(series(0.0).take(7), 0.10)!!.state)
    }

    @Test fun `noisy progressing lifters rarely raise alarms and estimates beat the raw set`() {
        val rng = Random(42)
        var alarms = 0; var trackerErr = 0.0; var rawErr = 0.0; val n = 400
        repeat(n) {
            var x = ln(100.0); var day = 0
            val list = mutableListOf<StrengthObservation>()
            var last = 0.0; var truth = 0.0
            while (day < 168) {
                val dt = 2 + rng.nextInt(3)
                day += dt
                x += 0.10 * dt / 365.25 + rng.nextGaussian() * StrengthTracker.LEVEL_WALK_SD * sqrt(dt / 365.25)
                truth = x
                last = x + rng.nextGaussian() * StrengthTracker.OBSERVATION_SD
                list += obs(day, exp(last))
            }
            val est = StrengthTracker.track(list, 0.10)!!
            if (est.state == LiftTrendState.STALLED || est.state == LiftTrendState.REGRESSING) alarms++
            trackerErr += abs(ln(est.oneRmKg) - truth); rawErr += abs(last - truth)
        }
        assertTrue("false alarm rate ${alarms.toDouble() / n}", alarms.toDouble() / n < 0.20)
        assertTrue("tracker ${trackerErr / n} vs raw ${rawErr / n}", trackerErr < rawErr * 0.6)
    }

    @Test fun `priors follow the fitted data`() {
        val weakNovice = StrengthTracker.priorAnnualGain(StrengthLift.SQUAT, 0.2, 1.0)
        val strongVeteran = StrengthTracker.priorAnnualGain(StrengthLift.SQUAT, 6.0, 3.0)
        assertTrue(weakNovice > strongVeteran)
        assertTrue(weakNovice > 0.15 && strongVeteran < 0.05)
        assertEquals(StrengthPriors.ANNUAL_LOG_GAIN_BY_EXPERIENCE.getValue(StrengthLift.BENCH)[1],
            StrengthTracker.priorAnnualGain(StrengthLift.BENCH, 1.5, null), 1e-12)
        assertEquals(StrengthPriors.ANNUAL_LOG_GAIN_BY_EXPERIENCE.getValue(StrengthLift.OTHER)[0],
            StrengthTracker.priorAnnualGain(StrengthLift.OTHER, 0.0, 2.0), 1e-12)
    }

    @Test fun `exercise names map to the fitted lifts`() {
        assertEquals(StrengthLift.SQUAT, StrengthTracker.liftFor("Barbell Back Squat"))
        assertEquals(StrengthLift.BENCH, StrengthTracker.liftFor("Incline Dumbbell Press"))
        assertEquals(StrengthLift.DEADLIFT, StrengthTracker.liftFor("Romanian Deadlift"))
        assertEquals(StrengthLift.OTHER, StrengthTracker.liftFor("Hip Thrust"))
        assertEquals(StrengthLift.OTHER, StrengthTracker.liftFor("Push-up"))
        assertEquals(StrengthLift.OTHER, StrengthTracker.liftFor("Bicep Curl"))
    }

    @Test fun `trend from logged history uses only sets with recorded effort`() {
        val now = t0.plusSeconds(120L * 86_400)
        val history = (0 until 36).map { i ->
            HistoryEntry("s$i", t0.plusSeconds(i * 3L * 86_400).toString(), exercises = listOf(HistoryExercise(
                exerciseId = "bench", name = "Bench Press", trackingType = "weight_reps",
                sets = listOf(HistoryExerciseSet(weight = 80.0 + i * 0.5, reps = 6.0, rir = 2.0),
                    HistoryExerciseSet(weight = 200.0, reps = 5.0)), // no effort: ignored
            )))
        }
        val trend = LiftTrendEngine.trend(history, "bench", "Bench Press", now, ZoneId.of("UTC"))
        assertEquals(LiftTrendState.PROGRESSING, trend.state)
        val est = trend.estimate!!
        assertEquals(36, est.observations)
        val expectedLast = WeightDependentOneRm.estimate(80.0 + 35 * 0.5, 8.0)!!
        assertTrue("estimate ${est.oneRmKg} near $expectedLast", abs(est.oneRmKg / expectedLast - 1.0) < 0.05)
    }

    @Test fun `suggested load inverts the formula and rounds down to the step`() {
        val exact = StrengthTracker.suggestLoad(120.0, 8, 2.0, stepKg = 0.0)!!
        assertEquals(120.0, WeightDependentOneRm.estimate(exact, 10.0)!!, 1e-6)
        val rounded = StrengthTracker.suggestLoad(120.0, 8, 2.0, stepKg = 2.5)!!
        assertEquals(0.0, rounded % 2.5, 1e-9)
        assertTrue(rounded <= exact && exact - rounded < 2.5)
        assertNull(StrengthTracker.suggestLoad(120.0, 0, 2.0))
        assertNull(StrengthTracker.suggestLoad(120.0, 25, 8.0))
        assertTrue(StrengthTracker.suggestLoad(120.0, 5, 3.0)!! > StrengthTracker.suggestLoad(120.0, 10, 3.0)!!)
    }

    @Test fun `unlogged observations carry wider noise and are counted`() {
        val logged = (0 until 10).map { obs(it * 3, 100.0) }
        val unlogged = logged.map { it.copy(sdLog = StrengthTracker.UNLOGGED_OBSERVATION_SD, effortAssumed = true) }
        val a = StrengthTracker.track(logged, 0.05)!!
        val b = StrengthTracker.track(unlogged, 0.05)!!
        assertEquals(10, b.assumedEffortSessions)
        assertTrue(b.highKg - b.lowKg > a.highKg - a.lowKg)
    }

    @Test fun `bodyweight refines the prior through relative strength`() {
        val history = (0 until 12).map { i ->
            HistoryEntry("s$i", t0.plusSeconds(i * 3L * 86_400).toString(), exercises = listOf(HistoryExercise(
                exerciseId = "squat", name = "Back Squat", trackingType = "weight_reps",
                sets = listOf(HistoryExerciseSet(weight = 100.0, reps = 5.0, rir = 2.0)))))
        }
        val now = t0.plusSeconds(40L * 86_400)
        val light = LiftTrendEngine.trend(history, "squat", "Back Squat", now, ZoneId.of("UTC"), bodyweightKg = 120.0).estimate!!
        val heavy = LiftTrendEngine.trend(history, "squat", "Back Squat", now, ZoneId.of("UTC"), bodyweightKg = 55.0).estimate!!
        assertTrue(light.priorAnnualGain > heavy.priorAnnualGain) // relatively weaker lifter, faster expected gains
    }
}
