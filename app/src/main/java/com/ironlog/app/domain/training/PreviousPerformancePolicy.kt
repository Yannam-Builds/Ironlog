package com.ironlog.app.domain.training

import java.util.Locale

enum class PreviousPerformanceScope {
    ANY_WORKOUT, SAME_PLAN_DAY;

    companion object {
        /** Missing/unknown legacy settings retain the original any-workout behavior. */
        fun fromStored(value: String?): PreviousPerformanceScope =
            entries.firstOrNull { it.name == value } ?: ANY_WORKOUT
    }
}

data class PreviousPerformanceContext(
    val exerciseId: String,
    val planDayUid: String?,
    val tracking: TrackingMode,
    val equipment: String,
)

/** One immutable exercise occurrence; duplicate exercise IDs are distinct rows. */
data class PreviousPerformanceCandidate<T>(
    val workoutId: String,
    val workoutExerciseId: String,
    val planDayUid: String?,
    val occurredAtEpochMs: Long,
    val orderIndex: Int,
    val context: PreviousPerformanceContext,
    val workingSets: List<T>,
    val imported: Boolean = false,
)

object PreviousPerformancePolicy {
    fun inputLoad(value: Double, unit: String, tracking: TrackingMode = TrackingMode.LOAD_REPS): String {
        if (!value.isFinite() || value <= 0.0) return ""
        val display = if (tracking == TrackingMode.DURATION_DISTANCE) value
            else com.ironlog.app.util.convertKgToUnit(value, unit, 6)
        return String.format(Locale.US, "%.6f", display).trimEnd('0').trimEnd('.')
    }

    fun compatible(current: PreviousPerformanceContext, prior: PreviousPerformanceContext): Boolean =
        current.exerciseId.isNotBlank() && current.exerciseId == prior.exerciseId &&
            current.tracking != TrackingMode.UNKNOWN && current.tracking == prior.tracking &&
            current.equipment.isNotBlank() && current.equipment.key() == prior.equipment.key()

    /** Callers provide retained eligible working sets, never pending targets or warm-ups. */
    fun <T> select(
        candidates: List<PreviousPerformanceCandidate<T>>,
        current: PreviousPerformanceContext,
        scope: PreviousPerformanceScope,
        nowEpochMs: Long,
    ): PreviousPerformanceCandidate<T>? {
        if (scope == PreviousPerformanceScope.SAME_PLAN_DAY && current.planDayUid.isNullOrBlank()) return null
        return candidates.asSequence()
            .filter { it.workingSets.isNotEmpty() && it.occurredAtEpochMs in 1..nowEpochMs }
            .filter { scope == PreviousPerformanceScope.ANY_WORKOUT || it.planDayUid == current.planDayUid }
            .filter { compatible(current, it.context) }
            .sortedWith(compareByDescending<PreviousPerformanceCandidate<T>> { it.occurredAtEpochMs }
                .thenBy { it.workoutId }.thenBy { it.orderIndex }.thenBy { it.workoutExerciseId })
            .firstOrNull()
    }

    private fun String.key(): String = trim().lowercase(Locale.ROOT)
}
