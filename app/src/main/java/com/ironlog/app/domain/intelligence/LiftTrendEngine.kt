package com.ironlog.app.domain.intelligence

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import java.time.Instant
import java.time.ZoneId

/** UNCLEAR = enough data, but the change is within normal session-to-session noise. */
enum class LiftTrendState { INSUFFICIENT, UNCLEAR, PROGRESSING, STALLED, REGRESSING }

/** One exposure = the best eligible estimate from one distinct session. */
data class LiftExposure(val workoutId: String, val date: String, val estimatedOneRmKg: Double, val effortRecorded: Boolean)

data class LiftTrend(
    val state: LiftTrendState,
    val exposures: List<LiftExposure>,
    val reason: String,
    /** Bayesian tracker output when the trend came from [StrengthTracker]. */
    val estimate: StrengthEstimate? = null,
) {
    companion object {
        fun insufficient(exposures: List<LiftExposure> = emptyList()) = LiftTrend(
            LiftTrendState.INSUFFICIENT, exposures,
            "Fewer than three comparable sessions with recorded effort; no trend is claimed.",
        )
    }
}

/**
 * Multi-session progression memory. Estimates use reps to failure (reps + recorded RIR,
 * or 10 - RPE) and are capped at 10 reps to failure, where rep-based 1RM equations stay
 * usable. Sets without recorded effort never become trend evidence. Coaching heuristic,
 * not a physiological measurement.
 */
object LiftTrendEngine {
    const val MAX_REPS_TO_FAILURE = 10.0
    const val WINDOW = 6
    private const val PROGRESS_RATIO = 1.01
    private const val STALL_TOLERANCE = 1.005
    private const val REGRESSION_RATIO = 0.97

    /** Effort margin from a set: the stricter of RIR and 10 - RPE, or null when absent. */
    fun effortMargin(set: HistoryExerciseSet): Double? {
        val rir = set.rir?.toDouble()?.takeIf { it.isFinite() && it in 0.0..10.0 }
        val rpe = set.rpe?.takeIf { it.isFinite() && it in 1.0..10.0 }?.let { 10.0 - it }
        return listOfNotNull(rir, rpe).minOrNull()
    }

    /**
     * RIR-adjusted Epley estimate. [rirCorrection] is an opt-in, user-calibrated bias
     * (see [RirCalibration]); it defaults to zero so no correction is assumed.
     */
    fun effortAdjustedOneRm(exercise: HistoryExercise, set: HistoryExerciseSet, rirCorrection: Double = 0.0): Double? {
        val margin = effortMargin(set) ?: return null
        // Load eligibility is delegated to the shared policy (load-and-reps tracking only).
        TrainingSetPolicy.estimatedOneRm(exercise, set) ?: return null
        val repsToFailure = set.reps + margin + rirCorrection.coerceIn(0.0, 3.0)
        if (!repsToFailure.isFinite() || repsToFailure > MAX_REPS_TO_FAILURE) return null
        if (repsToFailure <= 1.0) return set.weight
        return (set.weight * (1.0 + repsToFailure / 30.0)).takeIf { it.isFinite() && it > 0.0 }
    }

    fun exposures(
        history: List<HistoryEntry>,
        matches: (HistoryExercise) -> Boolean,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        rirCorrection: Double = 0.0,
    ): List<LiftExposure> = history.mapNotNull { session ->
        val at = parseHistoryInstant(session.date, zoneId) ?: return@mapNotNull null
        if (at.isAfter(now)) return@mapNotNull null
        val best = session.exercises.filter(matches).flatMap { ex ->
            ex.sets.filter { TrainingSetPolicy.isValidWorkingSet(ex, it) }
                .mapNotNull { effortAdjustedOneRm(ex, it, rirCorrection) }
        }.maxOrNull() ?: return@mapNotNull null
        Triple(session, at, best)
    }.sortedWith(compareByDescending<Triple<HistoryEntry, Instant, Double>> { it.second }.thenBy { it.first.id })
        .distinctBy { it.first.id.ifBlank { it.first.date } }
        .take(WINDOW)
        .asReversed()
        .map { (session, _, best) -> LiftExposure(session.id, session.date, best, effortRecorded = true) }

    /**
     * Lift trend from the Bayesian [StrengthTracker], using up to a year of sessions. Sessions
     * without logged effort count with an assumed RIR and wider noise. [experienceYears] defaults to years since the first logged session
     * (the same definition the priors were fitted on); [bodyweightKg] refines the prior.
     */
    fun trend(
        history: List<HistoryEntry>,
        exerciseId: String,
        exerciseName: String,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        rirCorrection: Double = 0.0,
        bodyweightKg: Double? = null,
        experienceYears: Double? = null,
    ): LiftTrend {
        val matches = { hx: HistoryExercise ->
            (exerciseId.isNotBlank() && hx.exerciseId == exerciseId) || hx.name.equals(exerciseName, ignoreCase = true)
        }
        val since = now.minusSeconds(365L * 86_400)
        val observations = history.mapNotNull { session ->
            val at = parseHistoryInstant(session.date, zoneId) ?: return@mapNotNull null
            if (at.isAfter(now) || at.isBefore(since)) return@mapNotNull null
            val sets = session.exercises.filter(matches).flatMap { ex ->
                ex.sets.filter { TrainingSetPolicy.isValidWorkingSet(ex, it) && TrainingSetPolicy.estimatedOneRm(ex, it) != null }
            }
            // Median, not best: the best of several noisy sets biases the estimate upward
            // (about +1.4% in simulation; seen as a high estimate in phone QA).
            fun best(margin: (HistoryExerciseSet) -> Double?) = sets.mapNotNull { set ->
                val m = margin(set) ?: return@mapNotNull null
                val rtf = set.reps + m + rirCorrection.coerceIn(0.0, 3.0)
                if (rtf > MAX_REPS_TO_FAILURE) null else WeightDependentOneRm.estimate(set.weight, rtf)
            }.sorted().takeIf { it.isNotEmpty() }?.let { v ->
                if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2.0
            }
            // Logged effort wins; otherwise assume RIR 2 with wider measurement noise.
            val logged = best(::effortMargin)
            val observation = if (logged != null) StrengthObservation(at, logged) else {
                val assumed = best { StrengthTracker.ASSUMED_RIR } ?: return@mapNotNull null
                StrengthObservation(at, assumed, StrengthTracker.UNLOGGED_OBSERVATION_SD, effortAssumed = true)
            }
            session to observation
        }.distinctBy { it.first.id.ifBlank { it.first.date } }
        if (observations.size < 3) return LiftTrend.insufficient()
        val experience = experienceYears ?: history.mapNotNull { parseHistoryInstant(it.date, zoneId) }
            .filter { !it.isAfter(now) }.minOrNull()?.let { (now.epochSecond - it.epochSecond) / (365.25 * 86_400) } ?: 0.0
        val latestBest = observations.maxByOrNull { it.second.at }!!.second.estimatedOneRmKg
        val lift = StrengthTracker.liftFor(exerciseName)
        val prior = StrengthTracker.priorAnnualGain(lift, experience, bodyweightKg?.takeIf { it > 20.0 }?.let { latestBest / it })
        val estimate = StrengthTracker.track(observations.map { it.second }, prior) ?: return LiftTrend.insufficient()
        val exposures = observations.sortedBy { it.second.at }.takeLast(WINDOW)
            .map { (session, o) -> LiftExposure(session.id, session.date, o.estimatedOneRmKg, effortRecorded = true) }
        fun pct(v: Double?) = v?.let { String.format(java.util.Locale.US, "%+.1f%%", it * 100) } ?: "n/a"
        val weeks = StrengthTracker.WINDOW_DAYS / 7
        val reason = when (estimate.state) {
            LiftTrendState.REGRESSING -> "Smoothed estimate ${pct(estimate.windowChange)} over $weeks weeks, beyond normal session-to-session noise. Hold the load and check recovery before adding more."
            LiftTrendState.STALLED -> "Smoothed estimate ${pct(estimate.windowChange)} over $weeks weeks against about ${pct(estimate.expectedWindowChange)} expected for your profile. Change the rep target or drop one set for this lift."
            LiftTrendState.PROGRESSING -> "Smoothed estimate ${pct(estimate.windowChange)} over $weeks weeks."
            LiftTrendState.UNCLEAR -> "Recent changes are within normal session-to-session noise; keep following the plan."
            LiftTrendState.INSUFFICIENT -> LiftTrend.insufficient().reason
        }
        return LiftTrend(estimate.state, exposures, reason, estimate)
    }

    /**
     * Legacy last-three-sessions rule, kept for comparison only. In gym-style simulations it
     * raised stall/regression alarms on 72% of genuinely progressing lifters; [trend] uses
     * [StrengthTracker] instead. Oldest-first exposures; needs three; looks at no more than [WINDOW].
     */
    fun classify(oldestFirst: List<LiftExposure>): LiftTrend {
        val series = oldestFirst.takeLast(WINDOW)
        if (series.size < 3) return LiftTrend.insufficient(series)
        val values = series.map { it.estimatedOneRmKg }
        val latestTwo = values.takeLast(2)
        val priorBest = values.dropLast(2).maxOrNull() ?: values.first()
        if (latestTwo.all { it < priorBest * REGRESSION_RATIO }) return LiftTrend(
            LiftTrendState.REGRESSING, series,
            "The last two sessions estimate below your recent best. Hold the load and check recovery before adding more.",
        )
        val lastThree = values.takeLast(3)
        val bestBeforeLastThree = values.dropLast(3).maxOrNull()
        val stalled = if (bestBeforeLastThree != null) {
            lastThree.all { it <= bestBeforeLastThree * STALL_TOLERANCE }
        } else {
            lastThree.last() <= lastThree.first() * STALL_TOLERANCE && lastThree.max() <= lastThree.first() * STALL_TOLERANCE
        }
        if (stalled) return LiftTrend(
            LiftTrendState.STALLED, series,
            "No estimated gain across the last three sessions at recorded effort. Change the rep target or drop one set for this lift.",
        )
        return if (values.last() >= values.first() * PROGRESS_RATIO) LiftTrend(
            LiftTrendState.PROGRESSING, series, "Estimated strength is rising across recent sessions.",
        ) else LiftTrend(
            LiftTrendState.STALLED, series,
            "Estimated strength is flat across recent sessions. Change the rep target or drop one set for this lift.",
        )
    }
}

/** One opt-in AMRAP check: what the user predicted in reserve versus what they actually had. */
data class RirCalibrationSample(val predictedRir: Double, val actualRepsInReserve: Double)

/**
 * Personal RIR bias from opt-in AMRAP checks on isolation lifts. People tend to under-predict
 * reps in reserve, so a positive offset means "you had more left than you said".
 * Needs three samples; the median is clamped to 0..3 reps.
 */
object RirCalibration {
    const val MIN_SAMPLES = 3

    fun offset(samples: List<RirCalibrationSample>): Double? {
        val gaps = samples.filter {
            it.predictedRir.isFinite() && it.actualRepsInReserve.isFinite() &&
                it.predictedRir in 0.0..5.0 && it.actualRepsInReserve in 0.0..15.0
        }.map { it.actualRepsInReserve - it.predictedRir }.sorted()
        if (gaps.size < MIN_SAMPLES) return null
        val median = if (gaps.size % 2 == 1) gaps[gaps.size / 2] else (gaps[gaps.size / 2 - 1] + gaps[gaps.size / 2]) / 2.0
        return median.coerceIn(0.0, 3.0)
    }

    /** Only isolation lifts, only when the user opted in, never with a pain flag. */
    fun shouldOfferAmrap(optedIn: Boolean, isCompound: Boolean, painFlagged: Boolean, isLastWorkingSet: Boolean): Boolean =
        optedIn && !isCompound && !painFlagged && isLastWorkingSet
}

private val COMPOUND_FAMILIES = setOf(
    "squat", "hinge", "lunge", "horizontal_press", "incline_press", "decline_press",
    "vertical_press", "vertical_pull", "horizontal_pull",
)
private val ISOLATION_FAMILIES = setOf(
    "chest_fly", "lateral_raise", "front_raise", "rear_delt", "biceps_curl", "hammer_curl",
    "triceps_overhead", "triceps_pushdown", "leg_extension", "leg_curl", "calf_raise",
    "core_crunch", "leg_raise", "plank", "shrug",
)

/** Compound vs isolation from the shared movement-family detector; null when unknown. */
fun isCompoundExercise(name: String): Boolean? = when (detectFamily(name)) {
    in COMPOUND_FAMILIES -> true
    in ISOLATION_FAMILIES -> false
    else -> null
}
