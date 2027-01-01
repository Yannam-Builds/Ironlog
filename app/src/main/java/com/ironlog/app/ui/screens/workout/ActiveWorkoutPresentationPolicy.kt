package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.training.TrackingMode
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import com.ironlog.app.ui.state.GhostData
import com.ironlog.app.ui.state.LoggedSet
import com.ironlog.app.ui.state.RestTimerState
import com.ironlog.app.ui.state.WorkoutInput
import com.ironlog.app.ui.state.GhostSet
import java.util.Locale

internal fun showRestControls(rest: RestTimerState): Boolean =
    rest.active && (rest.paused || rest.endTime != null)

internal fun reorderExerciseKeys(order: List<Int>, from: Any, to: Any): List<Int> {
    fun index(key: Any) = (key as? String)?.substringAfterLast("::", "")?.toIntOrNull()?.let(order::indexOf) ?: -1
    val fromIndex = index(from)
    val toIndex = index(to)
    if (fromIndex !in order.indices || toIndex !in order.indices) return order
    return order.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
}

/** A volume analogy, independent of the actual bar and plate inventory. */
internal fun plateVolumeComparison(totalKg: Double, unit: String): String? {
    if (!totalKg.isFinite() || totalKg <= 0) return null
    val pounds = unit.equals("lbs", ignoreCase = true)
    val mass = if (pounds) 45 else 20
    val count = com.ironlog.app.util.convertKgToUnit(totalKg, unit, 3) / mass
    if (count < 1.0 || !count.isFinite()) return null
    val number = String.format(Locale.US, "%.1f", count).removeSuffix(".0")
    val label = if (pounds) "45 lb" else "20 kg"
    return "≈ $number × $label plates"
}

internal data class ActiveVolumeSummary(
    val totalKg: Double, val matchedCurrentKg: Double, val matchedPreviousKg: Double, val matchedSets: Int,
)

internal fun activeVolumeForExercises(current: Map<Int, List<LoggedSet>>, previous: Map<Int, GhostData>, exercises: List<NormalizedSessionExercise>): ActiveVolumeSummary =
    activeVolumeSummary(current, previous, exercises.mapIndexed { index, exercise -> index to HistoryExercise(
        name = exercise.name, trackingType = exercise.trackingType, equipment = exercise.equipment, isBodyweight = exercise.isBodyweight,
    ) }.toMap())

internal fun activeVolumeSummary(current: Map<Int, List<LoggedSet>>, previous: Map<Int, GhostData>, metadata: Map<Int, HistoryExercise> = emptyMap()): ActiveVolumeSummary {
    var total = 0.0
    var matchedCurrent = 0.0
    var matchedPrevious = 0.0
    var count = 0
    current.forEach { (index, sets) ->
        val working = sets.filter { !it.type.equals("warmup", true) }
        fun volume(tracking: String, weight: Double, reps: Double) = TrainingSetPolicy.externalLoadVolume(
            (metadata[index] ?: HistoryExercise(name = "")).copy(trackingType = tracking), HistoryExerciseSet(weight = weight, reps = reps),
        )
        total += working.sumOf { volume(it.trackingType, it.weight, it.reps) }
        val ghostData = previous[index] ?: return@forEach
        val currentMode = working.firstOrNull()?.let { TrainingSetPolicy.tracking((metadata[index] ?: HistoryExercise(name = "")).copy(trackingType = it.trackingType)) }
        if (ghostData.tracking == TrackingMode.UNKNOWN || ghostData.tracking != currentMode) return@forEach
        val ghosts = ghostData.sets.filter { !it.type.equals("warmup", true) }
        working.zip(ghosts).forEach { (set, ghost) ->
            val currentVolume = volume(set.trackingType, set.weight, set.reps)
            val previousVolume = volume(set.trackingType, ghost.weight, ghost.reps)
            if (currentVolume > 0.0 && previousVolume > 0.0) {
                matchedCurrent += currentVolume
                matchedPrevious += previousVolume
                count++
            }
        }
    }
    return ActiveVolumeSummary(total, matchedCurrent, matchedPrevious, count)
}

internal data class WorkoutInputLabels(val load: String, val quantity: String)

internal fun workoutInputLabels(trackingType: String, isBodyweight: Boolean, unit: String): WorkoutInputLabels {
    val mode = trackingType.lowercase(Locale.ROOT)
    val suffix = unit.uppercase(Locale.ROOT)
    return WorkoutInputLabels(
        when {
            mode == "duration_distance" -> "DISTANCE (KM)"
            mode == "assisted_bodyweight" -> "ASSIST $suffix"
            mode in setOf("bodyweight_plus_weight_reps", "weighted_bodyweight") || isBodyweight -> "ADDED $suffix"
            else -> suffix
        },
        if (mode.startsWith("duration") || mode == "weight_duration") "SECONDS" else "REPS",
    )
}

/** Suggestions fill drafts only; performed values are never changed by a previous-session load. */
internal fun previousSetInput(current: WorkoutInput, lastPerformed: LoggedSet?, previous: GhostSet, trackingType: String, unit: String): WorkoutInput {
    val mode = TrainingSetPolicy.tracking(HistoryExercise(name = "", trackingType = trackingType))
    fun load(value: Double) = com.ironlog.app.domain.training.PreviousPerformancePolicy.inputLoad(value, unit, mode)
    fun quantity(value: Double) = value.toString().removeSuffix(".0")
    val unchangedPerformedInput = lastPerformed != null &&
        current.weight.toDoubleOrNull()?.let { kotlin.math.abs(com.ironlog.app.ui.state.canonicalSetLoad(it, trackingType, unit) - lastPerformed.weight) < 0.000001 } == true &&
        current.reps.toDoubleOrNull() == lastPerformed.reps
    return WorkoutInput(
        if (current.weight.isBlank() || unchangedPerformedInput) load(previous.weight) else current.weight,
        if (current.reps.isBlank() || unchangedPerformedInput) quantity(previous.reps) else current.reps,
    )
}
