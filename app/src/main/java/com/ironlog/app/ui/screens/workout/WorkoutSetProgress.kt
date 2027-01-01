package com.ironlog.app.ui.screens.workout

/**
 * Planned-working-set progress for the active strength session, shared by the Home card perimeter and the
 * workout island. Published as one settings string ("done/planned") next to the existing set label, so
 * readers never recompute plan structure. Warm-up exercises and warm-up sets are excluded; extra sets beyond
 * an exercise's target do not push progress past that exercise's share.
 */
internal const val ACTIVE_WORKOUT_SET_PROGRESS_KEY = "active_workout_set_progress"

internal data class WorkoutSetProgress(val done: Int, val planned: Int) {
    val fraction: Float get() = if (planned <= 0) 0f else (done.toFloat() / planned).coerceIn(0f, 1f)
    fun encode(): String = "$done/$planned"

    companion object {
        val NONE = WorkoutSetProgress(0, 0)
        fun decode(raw: String?): WorkoutSetProgress {
            val parts = raw?.split('/') ?: return NONE
            if (parts.size != 2) return NONE
            val done = parts[0].trim().toIntOrNull() ?: return NONE
            val planned = parts[1].trim().toIntOrNull() ?: return NONE
            if (done < 0 || planned < 0) return NONE
            return WorkoutSetProgress(done, planned)
        }
    }
}

/**
 * @param plannedByIndex planned working sets per display index (0 or less = no target, e.g. warm-up rows)
 * @param loggedWorkingByIndex logged non-warm-up sets per display index
 */
internal fun workoutSetProgress(
    plannedByIndex: Map<Int, Int>,
    loggedWorkingByIndex: Map<Int, Int>,
): WorkoutSetProgress {
    var planned = 0
    var done = 0
    for ((index, target) in plannedByIndex) {
        if (target <= 0) continue
        planned += target
        done += (loggedWorkingByIndex[index] ?: 0).coerceIn(0, target)
    }
    return WorkoutSetProgress(done, planned)
}

/**
 * Fraction of the current rest still to go (1 = just started, 0 = done). [totalMs] is the rest length as first
 * observed for this rest revision; no total is persisted, so a process restart mid-rest restarts the drain from
 * full for the remaining time. That is honest about what is known and never shows more rest than remains.
 */
internal fun restDrainFraction(remainingMs: Long, totalMs: Long): Float =
    if (totalMs <= 0L || remainingMs <= 0L) 0f else (remainingMs.toFloat() / totalMs).coerceIn(0f, 1f)

/** The one-time "almost done" cue fires when a rest crosses into its final ten seconds. */
internal const val REST_FINAL_CUE_MS = 10_000L

internal fun restFinalCueDue(previousRemainingMs: Long, remainingMs: Long): Boolean =
    previousRemainingMs > REST_FINAL_CUE_MS && remainingMs in 1..REST_FINAL_CUE_MS
