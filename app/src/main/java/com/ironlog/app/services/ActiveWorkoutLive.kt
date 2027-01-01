package com.ironlog.app.services

import com.ironlog.app.ui.screens.workout.ACTIVE_WORKOUT_SET_PROGRESS_KEY
import com.ironlog.app.ui.screens.workout.WorkoutSetProgress

/**
 * Read-only view of the active strength session built from the same settings keys the workout notification
 * uses. Shared by the Home card animations and the system-wide workout island so both show identical state.
 */
internal data class ActiveWorkoutLive(
    val workoutId: String? = null,
    val dayName: String? = null,
    val startWallMs: Long = 0L,
    val setLabel: String = "",
    val progress: WorkoutSetProgress = WorkoutSetProgress.NONE,
    val restDeadline: WorkoutTimerDeadline? = null,
    val restPausedRemainingMs: Long = 0L,
    val restRevision: String = "",
) {
    val active: Boolean get() = !workoutId.isNullOrBlank()

    fun restRemainingMs(now: WorkoutClockSnapshot): Long =
        restDeadline?.takeIf { it.wallEndMs > 0L }?.remainingMs(now)?.coerceAtLeast(0L) ?: 0L

    fun resting(now: WorkoutClockSnapshot): Boolean = restRemainingMs(now) > 0L
    val restPaused: Boolean get() = restPausedRemainingMs > 0L && (restDeadline?.wallEndMs ?: 0L) <= 0L
}

internal val ACTIVE_WORKOUT_LIVE_KEYS: Set<String> = setOf(
    "active_workout_id",
    "active_workout_day_name",
    WorkoutTimerSettingKeys.START_WALL_MS,
    "active_workout_set_label",
    ACTIVE_WORKOUT_SET_PROGRESS_KEY,
    WorkoutTimerSettingKeys.REST_END_WALL_MS,
    WorkoutTimerSettingKeys.REST_END_ELAPSED_MS,
    WorkoutTimerSettingKeys.REST_BOOT_COUNT,
    WorkoutTimerSettingKeys.REST_PAUSED_REMAINING_MS,
    WorkoutTimerSettingKeys.REST_REVISION,
)

internal fun activeWorkoutLive(values: Map<String, String?>): ActiveWorkoutLive {
    fun long(key: String) = values[key]?.trim()?.toLongOrNull() ?: 0L
    val endWall = long(WorkoutTimerSettingKeys.REST_END_WALL_MS)
    return ActiveWorkoutLive(
        workoutId = values["active_workout_id"]?.takeIf(String::isNotBlank),
        dayName = values["active_workout_day_name"]?.takeIf(String::isNotBlank),
        startWallMs = long(WorkoutTimerSettingKeys.START_WALL_MS),
        setLabel = values["active_workout_set_label"].orEmpty(),
        progress = WorkoutSetProgress.decode(values[ACTIVE_WORKOUT_SET_PROGRESS_KEY]),
        restDeadline = if (endWall > 0L) WorkoutTimerDeadline(
            wallEndMs = endWall,
            elapsedEndMs = long(WorkoutTimerSettingKeys.REST_END_ELAPSED_MS),
            bootCount = values[WorkoutTimerSettingKeys.REST_BOOT_COUNT]?.trim()?.toIntOrNull() ?: -1,
        ) else null,
        restPausedRemainingMs = long(WorkoutTimerSettingKeys.REST_PAUSED_REMAINING_MS),
        restRevision = values[WorkoutTimerSettingKeys.REST_REVISION].orEmpty(),
    )
}

/**
 * Remembers each rest's full length the first time its revision is seen, since no total is persisted.
 * A new revision (new rest, +30 s, resume) starts a new drain from full.
 */
internal class RestLengthTracker {
    private var revision: String? = null
    private var endWallMs: Long = 0L
    private var totalMs: Long = 0L

    fun totalFor(revision: String, endWallMs: Long, remainingMs: Long): Long {
        if (remainingMs <= 0L) return totalMs.coerceAtLeast(1L)
        if (revision != this.revision || endWallMs != this.endWallMs || remainingMs > totalMs) {
            this.revision = revision
            this.endWallMs = endWallMs
            totalMs = remainingMs
        }
        return totalMs
    }
}

/** "1:05" / "0:09" for rest and island text. */
internal fun compactClock(totalMs: Long): String {
    val seconds = ((totalMs.coerceAtLeast(0L) + 999L) / 1_000L)
    val h = seconds / 3600
    val m = (seconds / 60) % 60
    val s = seconds % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "$m:${s.toString().padStart(2, '0')}"
}

/** Elapsed workout clock text; rounds down like the existing Home timer. */
internal fun elapsedClock(elapsedMs: Long): String {
    val seconds = elapsedMs.coerceAtLeast(0L) / 1_000L
    val h = seconds / 3600
    val m = (seconds / 60) % 60
    val s = seconds % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
}
