package com.ironlog.app.domain.intelligence

import java.time.Instant
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Weight-dependent 1RM estimate (Marzagao 2026, fitted on 303,494 near-failure sets across
 * 388 exercises): 1RM = w * (1 + (r - 1)^0.85 / (-2.55 + 4.58 ln w)), with k(w) >= 0.5.
 * The paper reports about 17% better cross-set consistency than Epley on held-out users; it
 * had no measured 1RMs, so absolute accuracy is not established. [repsToFailure] is reps
 * performed plus reps in reserve.
 */
object WeightDependentOneRm {
    fun estimate(weightKg: Double, repsToFailure: Double): Double? {
        if (!weightKg.isFinite() || weightKg <= 0.0 || !repsToFailure.isFinite() || repsToFailure < 1.0 || repsToFailure > 30.0) return null
        if (repsToFailure == 1.0) return weightKg
        val k = max(0.5, -2.55 + 4.58 * ln(weightKg))
        return (weightKg * (1.0 + (repsToFailure - 1.0).pow(0.85) / k)).takeIf { it.isFinite() && it > 0.0 }
    }
}

/** One estimate of the day's 1RM, in kg, with its measurement noise in log units. */
data class StrengthObservation(
    val at: Instant,
    val estimatedOneRmKg: Double,
    val sdLog: Double = StrengthTracker.OBSERVATION_SD,
    val effortAssumed: Boolean = false,
)

data class StrengthEstimate(
    /** Smoothed current 1RM and a ~68% band, in kg. */
    val oneRmKg: Double,
    val lowKg: Double,
    val highKg: Double,
    val state: LiftTrendState,
    /** Smoothed change over the comparison window, as a fraction (0.02 = +2%). */
    val windowChange: Double?,
    /** What the population prior expected over the same window. */
    val expectedWindowChange: Double?,
    val priorAnnualGain: Double,
    val observations: Int,
    /** Sessions where effort was not logged and RIR [StrengthTracker.ASSUMED_RIR] was assumed. */
    val assumedEffortSessions: Int = 0,
    /** Times a sustained shift was detected and the estimate re-anchored. */
    val changePointsDetected: Int = 0,
)

/**
 * Bayesian strength tracker: a one-state Kalman filter on ln(1RM). True strength drifts at
 * the population rate for the lifter's profile (fitted on OpenPowerlifting) plus a random
 * walk; each session's best effort-adjusted estimate is a noisy measurement of it.
 *
 * Validation (tools/ml): on 49,478 held-out powerlifting histories it predicted the next meet
 * with 5.31% mean error versus 5.42% for "no change" and 5.56% without the prior; tuning chose
 * no personal drift term, so individual rates are not claimed. In gym-style simulations it
 * cut 1RM estimate error about threefold versus the latest raw set and kept false
 * stall/regression alarms near 11% over an 84-day window, against 72% for a
 * last-three-sessions rule.
 */
object StrengthTracker {
    /** Random walk of true strength, per sqrt(year). */
    const val LEVEL_WALK_SD = 0.06
    /** Day-to-day performance (~0.035) plus a one-rep RIR misjudgement (~0.033), in log units. */
    const val OBSERVATION_SD = 0.045
    /**
     * Sessions without logged RIR/RPE assume [ASSUMED_RIR]. A lifter's habitual effort only
     * shifts the level, not the trend, but per-set scatter widens the noise. Simulation
     * (tools/ml/gym_sim_v2.py): false alarms ~5%, real stalls caught ~13% (vs ~27% logged).
     */
    const val UNLOGGED_OBSERVATION_SD = 0.065
    const val ASSUMED_RIR = 2.0
    /**
     * Change detection (found in phone QA: a sharp 8% drop left the estimate 6% high). A
     * two-sided CUSUM on standardised innovations; when it crosses [CUSUM_THRESHOLD] the level
     * variance is inflated by [CHANGE_SD]^2 so the filter re-anchors. In simulation this cut
     * the error after a 1%/week decline from 4.9% to 2.0% and after a sudden drop from 5.0% to
     * 1.3%, without more false alarms; on held-out meets error went from 5.32% to 5.30%.
     */
    const val CUSUM_SLACK = 0.5
    const val CUSUM_THRESHOLD = 4.0
    const val CHANGE_SD = 0.06
    const val WINDOW_DAYS = 84L
    const val Z = 1.64
    const val MIN_OBSERVATIONS = 3
    const val MIN_WINDOW_OBSERVATIONS = 4

    private const val YEAR_SECONDS = 365.25 * 86_400.0

    fun track(observations: List<StrengthObservation>, annualPriorGain: Double): StrengthEstimate? {
        val obs = observations.filter { it.estimatedOneRmKg.isFinite() && it.estimatedOneRmKg > 0.0 }.sortedBy { it.at }
        if (obs.isEmpty()) return null
        val rate = annualPriorGain.takeIf { it.isFinite() } ?: 0.0
        fun r(o: StrengthObservation) = o.sdLog.takeIf { it.isFinite() && it > 0.0 }?.let { it * it } ?: (OBSERVATION_SD * OBSERVATION_SD)
        val q = LEVEL_WALK_SD * LEVEL_WALK_SD
        val xs = DoubleArray(obs.size)
        val ps = DoubleArray(obs.size)
        var x = ln(obs[0].estimatedOneRmKg)
        var p = r(obs[0])
        xs[0] = x; ps[0] = p
        var cusumUp = 0.0
        var cusumDown = 0.0
        var changes = 0
        for (i in 1 until obs.size) {
            val dt = ((obs[i].at.epochSecond - obs[i - 1].at.epochSecond).coerceAtLeast(0L)) / YEAR_SECONDS
            x += rate * dt
            p += q * dt
            val z = (ln(obs[i].estimatedOneRmKg) - x) / sqrt(p + r(obs[i]))
            cusumUp = max(0.0, cusumUp + z - CUSUM_SLACK)
            cusumDown = kotlin.math.min(0.0, cusumDown + z + CUSUM_SLACK)
            if (cusumUp > CUSUM_THRESHOLD || cusumDown < -CUSUM_THRESHOLD) {
                p += CHANGE_SD * CHANGE_SD
                cusumUp = 0.0; cusumDown = 0.0
                changes++
            }
            val k = p / (p + r(obs[i]))
            x += k * (ln(obs[i].estimatedOneRmKg) - x)
            p *= 1.0 - k
            xs[i] = x; ps[i] = p
        }
        val sd = sqrt(p)
        val last = obs.last().at
        val windowStart = last.minusSeconds(WINDOW_DAYS * 86_400)
        val then = obs.indices.lastOrNull { !obs[it].at.isAfter(windowStart) }
        var state = if (obs.size < MIN_OBSERVATIONS) LiftTrendState.INSUFFICIENT else LiftTrendState.UNCLEAR
        var change: Double? = null
        var expected: Double? = null
        if (then != null && obs.size - 1 - then >= MIN_WINDOW_OBSERVATIONS) {
            val span = (last.epochSecond - obs[then].at.epochSecond) / YEAR_SECONDS
            val d = xs.last() - xs[then]
            val dSd = sqrt(ps.last() + ps[then])
            val e = rate * span
            change = exp(d) - 1.0
            expected = exp(e) - 1.0
            state = when {
                d + Z * dSd < 0.0 -> LiftTrendState.REGRESSING
                d - e + Z * dSd < 0.0 -> LiftTrendState.STALLED
                d - Z * dSd > 0.0 -> LiftTrendState.PROGRESSING
                else -> LiftTrendState.UNCLEAR
            }
        }
        return StrengthEstimate(
            oneRmKg = exp(xs.last()), lowKg = exp(xs.last() - sd), highKg = exp(xs.last() + sd),
            state = state, windowChange = change, expectedWindowChange = expected,
            priorAnnualGain = rate, observations = obs.size,
            assumedEffortSessions = obs.count { it.effortAssumed },
            changePointsDetected = changes,
        )
    }

    /**
     * Load for [reps] at [rir] reps in reserve from an estimated 1RM, by inverting
     * [WeightDependentOneRm], rounded down to [stepKg]. In simulation (gym_sim_v2.py) this
     * landed within one rep of the target RIR 49% of the time, against 35% from the last
     * session's raw estimate and 19% for double progression.
     */
    fun suggestLoad(oneRmKg: Double, reps: Int, rir: Double, stepKg: Double = 2.5): Double? {
        val rtf = reps + rir
        if (!oneRmKg.isFinite() || oneRmKg <= 0.0 || reps < 1 || !rir.isFinite() || rir < 0.0 || rtf > 30.0) return null
        var lo = 0.05 * oneRmKg
        var hi = oneRmKg
        repeat(60) {
            val mid = (lo + hi) / 2.0
            val est = WeightDependentOneRm.estimate(mid, rtf) ?: return null
            if (est > oneRmKg) hi = mid else lo = mid
        }
        val step = stepKg.takeIf { it.isFinite() && it > 0.0 } ?: return lo
        return (kotlin.math.floor(lo / step + 1e-9) * step).takeIf { it > 0.0 }
    }

    /** Population prior for this lift and lifter profile. */
    fun priorAnnualGain(lift: StrengthLift, experienceYears: Double, relativeStrength: Double?): Double {
        val e = StrengthPriors.EXPERIENCE_EDGES_YEARS.indexOfLast { experienceYears >= it }.coerceIn(0, 3)
        val edges = StrengthPriors.RELATIVE_STRENGTH_EDGES[lift]
        val table = StrengthPriors.ANNUAL_LOG_GAIN[lift]
        if (relativeStrength != null && relativeStrength.isFinite() && relativeStrength > 0.0 && edges != null && table != null) {
            val b = edges.count { relativeStrength >= it }.coerceIn(0, table.size - 1)
            return table[b][e]
        }
        return StrengthPriors.ANNUAL_LOG_GAIN_BY_EXPERIENCE.getValue(lift)[e]
    }

    fun liftFor(exerciseName: String): StrengthLift = when (detectFamily(exerciseName)) {
        "squat" -> StrengthLift.SQUAT
        "hinge" -> if (Regex("deadlift|\\brdl\\b|romanian").containsMatchIn(exerciseName.lowercase())) StrengthLift.DEADLIFT else StrengthLift.OTHER
        "horizontal_press", "incline_press" -> if (exerciseName.lowercase().contains("bench") || exerciseName.lowercase().contains("press")) StrengthLift.BENCH else StrengthLift.OTHER
        else -> StrengthLift.OTHER
    }
}
