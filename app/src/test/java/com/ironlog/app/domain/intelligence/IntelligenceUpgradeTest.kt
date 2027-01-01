package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import com.ironlog.app.ui.state.GhostSet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceUpgradeTest {
    private val utc = ZoneId.of("UTC")
    private val now = Instant.parse("2026-11-20T12:00:00Z")

    private fun day(daysAgo: Long) = now.minusSeconds(daysAgo * 86_400).toString()
    private fun set(kg: Double, reps: Double, rir: Double? = 2.0) = HistoryExerciseSet(weight = kg, reps = reps, rir = rir)
    private fun lift(name: String, vararg sets: HistoryExerciseSet, id: String = name.lowercase()) =
        HistoryExercise(id = "row-$name", exerciseId = id, name = name, trackingType = "weight_reps", sets = sets.toList())
    private fun session(id: String, daysAgo: Long, vararg exercises: HistoryExercise) =
        HistoryEntry(id, day(daysAgo), exercises = exercises.toList())
    private fun exposure(v: Double) = LiftExposure("w$v", "d", v, true)

    // ── 1. Progression memory ────────────────────────────────────────────────

    @Test fun `trend needs three exposures`() {
        assertEquals(LiftTrendState.INSUFFICIENT, LiftTrendEngine.classify(listOf(exposure(100.0), exposure(105.0))).state)
    }

    @Test fun `rising estimates progress, flat ones stall, two drops regress`() {
        assertEquals(LiftTrendState.PROGRESSING, LiftTrendEngine.classify(listOf(100.0, 101.0, 102.5, 104.0).map(::exposure)).state)
        assertEquals(LiftTrendState.STALLED, LiftTrendEngine.classify(listOf(100.0, 104.0, 104.0, 103.5, 104.2).map(::exposure)).state)
        assertEquals(LiftTrendState.REGRESSING, LiftTrendEngine.classify(listOf(100.0, 104.0, 100.0, 99.0).map(::exposure)).state)
    }

    @Test fun `effort-adjusted estimate needs recorded effort and caps at ten reps to failure`() {
        val ex = lift("Bench Press")
        assertNull(LiftTrendEngine.effortAdjustedOneRm(ex, set(100.0, 8.0, rir = null)))
        assertNull(LiftTrendEngine.effortAdjustedOneRm(ex, set(60.0, 9.0, rir = 2.0)))
        assertEquals(100.0 * (1 + 10.0 / 30.0), LiftTrendEngine.effortAdjustedOneRm(ex, set(100.0, 8.0, rir = 2.0))!!, 1e-9)
        // RPE 8 is two in reserve.
        assertEquals(100.0 * (1 + 7.0 / 30.0), LiftTrendEngine.effortAdjustedOneRm(ex, HistoryExerciseSet(weight = 100.0, reps = 5.0, rpe = 8.0))!!, 1e-9)
        // An opt-in calibration offset adds to reps to failure.
        assertEquals(100.0 * (1 + 7.0 / 30.0), LiftTrendEngine.effortAdjustedOneRm(ex, set(100.0, 5.0, rir = 1.0), rirCorrection = 1.0)!!, 1e-9)
    }

    @Test fun `sessions without logged effort count with an assumed rir and wider uncertainty`() {
        val unlogged = (1..5).map { i -> session("s$i", 30L - i * 3, lift("Squat", set(100.0, 5.0, rir = null))) }
        val logged = (1..5).map { i -> session("s$i", 30L - i * 3, lift("Squat", set(100.0, 5.0, rir = 2.0))) }
        val u = LiftTrendEngine.trend(unlogged, "squat", "Squat", now, utc).estimate!!
        val l = LiftTrendEngine.trend(logged, "squat", "Squat", now, utc).estimate!!
        assertEquals(5, u.assumedEffortSessions)
        assertEquals(0, l.assumedEffortSessions)
        assertEquals(l.oneRmKg, u.oneRmKg, l.oneRmKg * 1e-3) // same assumed effort, near-identical level
        assertTrue(u.highKg - u.lowKg > l.highKg - l.lowKg)  // but a wider band
        // Too few sessions for any trend claim either way.
        assertEquals(LiftTrendState.UNCLEAR, LiftTrendEngine.trend(unlogged, "squat", "Squat", now, utc).state)
    }

    @Test fun `stalled trend holds progression even after a target-meeting session`() {
        val stalled = LiftTrendEngine.classify(listOf(100.0, 104.0, 103.0, 104.0, 103.8).map(::exposure))
        val advice = ProgressionRecommendationEngine.recommend(List(3) { GhostSet(100.0, 8.0, rir = 3.0) },
            "weight_reps", 3, 8, trend = stalled)!!
        assertEquals(ProgressionAction.HOLD, advice.action)
        assertTrue(advice.reason.contains("rep target"))
        val progressing = LiftTrendEngine.classify(listOf(95.0, 98.0, 101.0).map(::exposure))
        assertEquals(ProgressionAction.ADD_LOAD, ProgressionRecommendationEngine.recommend(List(3) { GhostSet(100.0, 8.0, rir = 3.0) },
            "weight_reps", 3, 8, trend = progressing)!!.action)
    }

    @Test fun `rir calibration is a clamped median of at least three samples`() {
        assertNull(RirCalibration.offset(listOf(RirCalibrationSample(2.0, 3.0), RirCalibrationSample(2.0, 3.0))))
        assertEquals(1.0, RirCalibration.offset(listOf(RirCalibrationSample(2.0, 3.0), RirCalibrationSample(1.0, 2.0), RirCalibrationSample(2.0, 6.0)))!!, 1e-9)
        assertEquals(0.0, RirCalibration.offset(List(3) { RirCalibrationSample(3.0, 1.0) })!!, 1e-9)
        assertEquals(3.0, RirCalibration.offset(List(3) { RirCalibrationSample(0.0, 9.0) })!!, 1e-9)
        assertFalse(RirCalibration.shouldOfferAmrap(optedIn = true, isCompound = true, painFlagged = false, isLastWorkingSet = true))
        assertFalse(RirCalibration.shouldOfferAmrap(optedIn = true, isCompound = false, painFlagged = true, isLastWorkingSet = true))
        assertTrue(RirCalibration.shouldOfferAmrap(optedIn = true, isCompound = false, painFlagged = false, isLastWorkingSet = true))
    }

    // ── 2. Goal-aware effort defaults ────────────────────────────────────────

    @Test fun `movement families classify compound and isolation`() {
        assertEquals(true, isCompoundExercise("Barbell Back Squat"))
        assertEquals(true, isCompoundExercise("Bench Press"))
        assertEquals(true, isCompoundExercise("Romanian Deadlift"))
        assertEquals(false, isCompoundExercise("Dumbbell Bicep Curl"))
        assertEquals(false, isCompoundExercise("Lateral Raise"))
        assertNull(isCompoundExercise("Mystery movement"))
    }

    @Test fun `hypertrophy isolation work may go to one rir only on IronLog defaults`() {
        val base = ResolvedProgressionPolicy.conservativeDefault()
        assertEquals(1.0, ProgressionPolicyResolver.goalAdjusted(base, "hypertrophy", isCompound = false).minimumEffortMargin, 1e-9)
        assertEquals(2.0, ProgressionPolicyResolver.goalAdjusted(base, "hypertrophy", isCompound = true).minimumEffortMargin, 1e-9)
        assertEquals(2.0, ProgressionPolicyResolver.goalAdjusted(base, "strength", isCompound = true).minimumEffortMargin, 1e-9)
        assertEquals(base, ProgressionPolicyResolver.goalAdjusted(base, "hypertrophy", isCompound = null))
        val explicit = ProgressionPolicyResolver.resolve("rpe_rir", ProgramRules(rpeTarget = 8, rirTarget = 3), null)
        assertEquals(explicit, ProgressionPolicyResolver.goalAdjusted(explicit, "hypertrophy", isCompound = false))
        val aggressive = ProgressionPolicyResolver.resolve(null, null, "aggressive")
        assertEquals(aggressive, ProgressionPolicyResolver.goalAdjusted(aggressive, "strength", isCompound = true))
    }

    // ── 3. Per-session volume ────────────────────────────────────────────────

    @Test fun `session volume above eleven reference sets is flagged`() {
        val chest = { n: Int -> HistoryExercise(name = "Bench Press", trackingType = "weight_reps", primaryMuscles = listOf("chest"),
            secondaryMuscles = listOf("triceps"), sets = List(n) { set(80.0, 8.0) }) }
        assertTrue(SessionVolumePolicy.warnings(session("a", 1, chest(10))).isEmpty())
        val warnings = SessionVolumePolicy.warnings(session("b", 1, chest(8), chest(5)))
        assertEquals(listOf("Chest"), warnings.map { it.group })
        assertEquals(13.0, warnings.single().referenceSets, 1e-9)
        assertTrue(SessionVolumePolicy.latestWarnings(listOf(session("old", 20, chest(14))), now, utc).isEmpty())
    }

    // ── 4. Reactive deload ───────────────────────────────────────────────────

    private val stalled = LiftTrendEngine.classify(listOf(100.0, 104.0, 103.0, 104.0, 103.8).map(::exposure))
    private val rising = LiftTrendEngine.classify(listOf(95.0, 98.0, 101.0).map(::exposure))
    private fun readiness(early: Int, late: Int) = (0 until 14).map { "d$it" to if (it < 7) early else late }

    @Test fun `deload needs stalled lifts and a falling readiness trend together`() {
        val trends = mapOf("Squat" to stalled, "Bench" to stalled, "Row" to rising)
        val yes = DeloadSignalEngine.evaluate(trends, readiness(80, 70))
        assertTrue(yes.suggested)
        assertEquals(listOf("Bench", "Squat"), yes.affectedLifts)
        assertTrue(yes.reason.contains("Full rest is not needed"))
        assertFalse(DeloadSignalEngine.evaluate(trends, readiness(75, 74)).suggested)
        assertFalse(DeloadSignalEngine.evaluate(mapOf("Squat" to stalled, "A" to rising, "B" to rising, "C" to rising), readiness(80, 60)).suggested)
        assertFalse(DeloadSignalEngine.evaluate(trends, (0 until 14).map { "d$it" to null }).suggested)
    }

    @Test fun `readiness change needs four scored days on each half`() {
        assertNull(DeloadSignalEngine.readinessChange((0 until 14).map { "d$it" to if (it % 3 == 0) 70 else null }))
        assertEquals(-10, DeloadSignalEngine.readinessChange(readiness(80, 70)))
    }

    // ── 5. Bounded readiness calibration ─────────────────────────────────────

    @Test fun `multipliers default to the unchanged model and are clamped`() {
        val history = listOf(session("w", 0, lift("Squat", set(100.0, 5.0))))
        val nowMs = now.toEpochMilli() + 6 * 3_600_000L
        val plain = RecoveryReadinessEngine.snapshot(history, nowEpochMs = nowMs, zoneId = utc)
        assertEquals(plain, RecoveryReadinessEngine.snapshot(history, nowEpochMs = nowMs, zoneId = utc, halfLifeMultipliers = emptyMap()))
        val slow = RecoveryReadinessEngine.snapshot(history, nowEpochMs = nowMs, zoneId = utc, halfLifeMultipliers = mapOf("Legs" to 5.0))
        val capped = RecoveryReadinessEngine.snapshot(history, nowEpochMs = nowMs, zoneId = utc, halfLifeMultipliers = mapOf("Legs" to 1.2))
        assertTrue(slow.readiness.getValue("Legs") < plain.readiness.getValue("Legs"))
        assertEquals(capped.readiness, slow.readiness)
        assertEquals(setOf("Legs"), slow.calibratedRegions)
        assertTrue(plain.calibratedRegions.isEmpty())
    }

    @Test fun `consistent short-gap shortfall slows that region within bounds`() {
        // Squat roughly every 2 days scores low; squats after a 5-day gap score normally.
        val history = mutableListOf<HistoryEntry>()
        var daysAgo = 100L
        var i = 0
        repeat(14) { round ->
            val shortGap = round % 3 != 0
            daysAgo -= if (shortGap) 2 else 5
            history += session("s${i++}", daysAgo, lift("Back Squat", set(if (shortGap) 92.0 else 100.0, 5.0)))
        }
        val m = ReadinessCalibrationEngine.halfLifeMultipliers(history, now, utc)
        val legs = m.getValue("Legs")
        assertTrue(legs > 1.0)
        assertTrue(legs <= ReadinessCalibrationEngine.MAX)
        assertTrue(ReadinessCalibrationEngine.halfLifeMultipliers(emptyList(), now, utc).isEmpty())
    }

    // ── 6. Sleep and HRV stay context ────────────────────────────────────────

    @Test fun `sleep alone moves readiness at most half as far`() {
        val regions = mapOf("Legs" to 0.8)
        val ms = now.toEpochMilli()
        val base = RecoveryReadinessEngine.score(regions, nowEpochMs = ms).score
        val poorSleep = RecoveryReadinessEngine.score(regions, ManualRecoveryInput(sleepQuality = 1, recordedAt = ms), ms).score
        val poorEnergy = RecoveryReadinessEngine.score(regions, ManualRecoveryInput(energy = 1, recordedAt = ms), ms).score
        assertEquals(base - 15, poorEnergy)
        assertTrue(poorSleep in (base - 8)..(base - 7))
    }

    @Test fun `hrv baseline compares a 7-day mean with the personal range`() {
        val today = LocalDate.parse("2026-11-20")
        val normal = (8..37).associate { today.minusDays(it.toLong()) to if (it % 2 == 0) 60.0 else 66.0 }
        assertEquals(HrvBaselineStatus.INSUFFICIENT, HrvBaselinePolicy.evaluate(normal.entries.take(5).associate { it.toPair() }, today).status)
        val low = normal + (0..6).associate { today.minusDays(it.toLong()) to 45.0 }
        assertEquals(HrvBaselineStatus.BELOW_NORMAL, HrvBaselinePolicy.evaluate(low, today).status)
        val typical = normal + (0..6).associate { today.minusDays(it.toLong()) to 63.0 }
        assertEquals(HrvBaselineStatus.WITHIN_NORMAL, HrvBaselinePolicy.evaluate(typical, today).status)
    }
}
