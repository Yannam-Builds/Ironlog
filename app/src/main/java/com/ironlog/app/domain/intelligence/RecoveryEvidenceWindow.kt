package com.ironlog.app.domain.intelligence

import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.model.HistoryEntry
import java.time.ZoneId

/** Explanatory history is independent of the current snapshot's 14-day fatigue window. */
internal fun bodyRecoveryEvidenceWindow(
    history: List<HistoryEntry>, cardioSessions: List<CardioSessionEntity>, region: String,
    rangeDays: Int, nowEpochMs: Long, zoneId: ZoneId = ZoneId.systemDefault(),
): List<RegionWorkloadEvidence> = buildList {
    val cutoff = nowEpochMs - rangeDays.coerceIn(1, 90) * 86_400_000L
    history.forEachIndexed { index, workout ->
        val time = parseHistoryInstant(workout.date, zoneId)?.toEpochMilli() ?: return@forEachIndexed
        if (time !in cutoff..nowEpochMs) return@forEachIndexed
        workout.exercises.forEachIndexed exerciseLoop@ { rowIndex, exercise ->
            val count = exercise.sets.count { TrainingSetPolicy.isValidWorkingSet(exercise, it) }
            val contribution = bodyRecoveryContributions(resolveContribution(exercise))[region] ?: return@exerciseLoop
            if (count > 0 && contribution.isFinite() && contribution > 0.0) add(RegionWorkloadEvidence(
                workout.id.ifBlank { "legacy-workout:$index:${workout.date}" }, workout.date, exercise.name,
                count, contribution, exercise.id.ifBlank { "legacy-row:$rowIndex" }))
        }
    }
    cardioSessions.forEach { session ->
        val ended = session.endedAtEpochMs ?: return@forEach
        if (ended !in cutoff..nowEpochMs) return@forEach
        // Reuse the same validated cardio policy at the original event time. This
        // only extracts source evidence; it never substitutes a historical score.
        addAll(RecoveryReadinessEngine.snapshot(emptyList(), nowEpochMs = ended, zoneId = zoneId,
            cardioSessions = listOf(session)).bodyWorkloadEvidence[region].orEmpty())
    }
}
