package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.domain.training.TrackingMode
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import com.ironlog.app.util.formatWeightFromKg
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

internal data class RecentPerformance(
    val workoutId: String,
    val workoutName: String,
    val occurredAt: Instant,
    val exercise: HistoryExercise,
    val comparable: Boolean,
)

/** Read-only view of completed history. Never turns an old set into a new performed set. */
internal fun recentPerformances(
    history: List<HistoryEntry>, current: HistoryExercise, planDayUid: String?,
    now: Instant = Instant.now(), zoneId: ZoneId = ZoneId.systemDefault(), limit: Int = 6,
): List<RecentPerformance> {
    if (current.exerciseId.isBlank() || limit <= 0) return emptyList()
    val mode = TrainingSetPolicy.tracking(current)
    return history.asSequence()
        .filter { planDayUid == null || it.planDayUid == planDayUid }
        .mapNotNull { workout -> parseHistoryInstant(workout.date, zoneId)?.takeUnless { it.isAfter(now) }?.let { workout to it } }
        .sortedWith(compareByDescending<Pair<HistoryEntry, Instant>> { it.second }.thenBy { it.first.id })
        .flatMap { (workout, time) -> workout.exercises.asSequence().filter { it.exerciseId == current.exerciseId }.mapNotNull { exercise ->
            val sets = exercise.sets.filter { TrainingSetPolicy.isValidWorkingSet(exercise, it) }
            if (sets.isEmpty()) null else RecentPerformance(workout.id, workout.name, time, exercise.copy(sets = sets),
                comparable = com.ironlog.app.domain.training.PreviousPerformancePolicy.compatible(
                    com.ironlog.app.domain.training.PreviousPerformanceContext(current.exerciseId, planDayUid, mode, current.equipment.orEmpty()),
                    com.ironlog.app.domain.training.PreviousPerformanceContext(exercise.exerciseId, workout.planDayUid,
                        TrainingSetPolicy.tracking(exercise), exercise.equipment.orEmpty())))
        } }
        .take(limit.coerceAtMost(20)).toList()
}

internal fun historySetSummary(exercise: HistoryExercise, unit: String): String =
    exercise.sets.joinToString(", ") { recentSetLabel(exercise, it, unit, includeEffort = false) }

internal fun recentSetLabel(exercise: HistoryExercise, set: HistoryExerciseSet, unit: String, includeEffort: Boolean = true): String {
    fun number(value: Double) = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    val weight = formatWeightFromKg(set.weight, if (unit == "lb") "lbs" else unit)
    val quantity = number(set.reps)
    val performance = when (TrainingSetPolicy.tracking(exercise)) {
        TrackingMode.DURATION -> "$quantity s"
        TrackingMode.WEIGHTED_DURATION -> "$weight · $quantity s"
        TrackingMode.DURATION_DISTANCE -> "${number(set.weight)} km · $quantity s"
        TrackingMode.ASSISTED_REPS -> "$weight assistance × $quantity"
        TrackingMode.BODYWEIGHT_REPS -> "BW × $quantity"
        TrackingMode.ADDED_LOAD_REPS -> if (set.weight > 0) "BW + $weight × $quantity" else "BW × $quantity"
        else -> "$weight × $quantity"
    }
    if (!includeEffort) return performance
    val effort = set.rir?.takeIf { it.isFinite() && it in 0.0..10.0 }?.let { " · RIR ${number(it)}" }
        ?: set.rpe?.takeIf { it.isFinite() && it in 1.0..10.0 }?.let { " · RPE ${number(it)}" }.orEmpty()
    return performance + effort
}
