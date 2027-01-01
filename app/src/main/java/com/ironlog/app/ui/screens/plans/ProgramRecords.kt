package com.ironlog.app.ui.screens.plans

import com.ironlog.app.domain.training.PersonalRecordEngine
import com.ironlog.app.domain.training.PersonalRecordEvent
import com.ironlog.app.domain.training.PersonalRecordKind
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.UiPlanDay
import java.time.Instant

/** Compare each lift to its own preceding record, never a different lift's raw load. */
internal fun programRecordGainPercent(record: PersonalRecordEvent): Double =
    record.previousValue?.takeIf { it > 0.0 }?.let { (record.value / it - 1.0) * 100.0 } ?: 0.0

internal fun programLiftRecords(
    history: List<HistoryEntry>,
    days: List<UiPlanDay>,
    now: Instant = Instant.now(),
    resetAt: Instant? = null,
): List<PersonalRecordEvent> {
    val exerciseIds = days.flatMap { it.exercises }.map { it.exerciseId.trim() }.filter { it.isNotEmpty() }.toSet()
    val workoutIds = programWorkouts(history, days).map { it.id }.filter { it.isNotBlank() }.toSet()
    if (exerciseIds.isEmpty() || workoutIds.isEmpty()) return emptyList()
    // Project ALL retained history first: an unrelated session can set the previous record,
    // but cannot be presented as an achievement earned in this plan. No mutable record cache.
    val earned = PersonalRecordEngine.project(history, now = now, resetAt = resetAt).filter {
        it.key.kind == PersonalRecordKind.ESTIMATED_ONE_RM && it.isImprovement &&
            it.key.exerciseIdentity in exerciseIds && it.workoutId in workoutIds
    }
    return PersonalRecordEngine.winners(earned)
        .sortedWith(compareByDescending<PersonalRecordEvent> { programRecordGainPercent(it) }
            .thenByDescending { it.occurredAt }.thenBy { it.key.exerciseIdentity })
        .take(5)
}
