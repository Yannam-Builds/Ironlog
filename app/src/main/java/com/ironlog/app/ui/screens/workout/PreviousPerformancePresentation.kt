package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.training.*
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Inline evidence and the copy picker use the same dimensions and precision as copied inputs. */
internal fun previousSetLabel(weight: Double, quantity: Double, tracking: TrackingMode, unit: String): String {
    fun number(value: Double) = String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
    val normalizedUnit = if (unit.lowercase(Locale.ROOT).trimEnd('s') == "lb") "lbs" else "kg"
    val load = PreviousPerformancePolicy.inputLoad(weight, normalizedUnit, tracking).ifBlank { "0" } +
        if (normalizedUnit == "lbs") " lb" else " kg"
    val reps = number(quantity)
    return when (tracking) {
        TrackingMode.DURATION -> "$reps s"
        TrackingMode.WEIGHTED_DURATION -> "$load · $reps s"
        TrackingMode.DURATION_DISTANCE -> "${number(weight)} km · $reps s"
        TrackingMode.ASSISTED_REPS -> "$load assistance × $reps"
        TrackingMode.BODYWEIGHT_REPS -> "BW × $reps"
        TrackingMode.ADDED_LOAD_REPS -> if (weight > 0) "BW + $load × $reps" else "BW × $reps"
        else -> "$load × $reps"
    }
}

/** Check all retained evidence, independently of the bounded contextual list displayed in the sheet. */
internal fun hasCompatiblePreviousSource(
    history: List<HistoryEntry>, current: HistoryExercise, dayUid: String?, now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): Boolean {
    val context = PreviousPerformanceContext(current.exerciseId, dayUid, TrainingSetPolicy.tracking(current),
        current.equipment.orEmpty())
    val candidates = history.flatMap { workout ->
        val time = parseHistoryInstant(workout.date, zone)?.toEpochMilli() ?: return@flatMap emptyList()
        workout.exercises.mapIndexed { index, exercise ->
            PreviousPerformanceCandidate(workout.id, exercise.id, workout.planDayUid, time, index,
                PreviousPerformanceContext(exercise.exerciseId, workout.planDayUid, TrainingSetPolicy.tracking(exercise),
                    exercise.equipment.orEmpty()),
                exercise.sets.filter { TrainingSetPolicy.isValidWorkingSet(exercise, it) &&
                    (it.completedAt == null || it.completedAt <= now.toEpochMilli()) }, workout.imported)
        }
    }
    return PreviousPerformancePolicy.select(candidates, context,
        if (dayUid == null) PreviousPerformanceScope.ANY_WORKOUT else PreviousPerformanceScope.SAME_PLAN_DAY,
        now.toEpochMilli()) != null
}
