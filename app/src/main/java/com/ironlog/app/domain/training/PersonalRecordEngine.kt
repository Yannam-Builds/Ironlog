package com.ironlog.app.domain.training

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class PersonalRecordKind {
    ESTIMATED_ONE_RM, HEAVIEST_LOAD, MOST_REPS, LEAST_ASSISTANCE, LONGEST_DURATION, FARTHEST_DISTANCE,
}

/** Canonical load is kg (rounded to a gram); timed-distance sets retain their km slot. */
data class PersonalRecordKey(
    val exerciseIdentity: String,
    val tracking: TrackingMode,
    val equipment: String,
    val kind: PersonalRecordKind,
    val comparisonLoadKg: Double? = null,
    val comparisonReps: Double? = null,
)

data class PersonalRecordEvent(
    val key: PersonalRecordKey,
    val value: Double,
    val previousValue: Double?,
    val workoutId: String,
    val exerciseRowUid: String,
    val setUid: String,
    val exerciseName: String,
    val occurredAt: Instant,
) {
    val isImprovement: Boolean get() = previousValue != null
    val identity: String get() = "$workoutId|$exerciseRowUid|$setUid|$key"
}

/** Pure projection of retained performed sets: deletion, edits and resets need no record cache. */
object PersonalRecordEngine {
    private data class Candidate(val event: PersonalRecordEvent, val order: Int)

    fun project(history: List<HistoryEntry>, resetAt: Instant? = null,
        now: Instant = Instant.now(), zoneId: ZoneId = ZoneId.systemDefault()): List<PersonalRecordEvent> {
        val candidates = mutableListOf<Candidate>()
        history.forEachIndexed { workoutIndex, workout ->
            val workoutAt = parseHistoryInstant(workout.date, zoneId) ?: return@forEachIndexed
            if (workoutAt.isAfter(now)) return@forEachIndexed
            val workoutUid = workout.id.ifBlank { "legacy-workout:$workoutIndex:${workout.date}" }
            workout.exercises.forEachIndexed exerciseLoop@ { rowIndex, exercise ->
                val mode = TrainingSetPolicy.tracking(exercise)
                val equipment = exercise.equipment.orEmpty().trim().lowercase(Locale.ROOT).ifBlank { "unspecified" }
                val stableIdentity = exercise.exerciseId.trim().takeIf(String::isNotBlank)
                // A stable exercise can retain its own unknown-setup records. Never
                // merge unknown setups by a display name, or compare them to known equipment.
                if (mode == TrackingMode.UNKNOWN || (equipment == "unspecified" && stableIdentity == null)) return@exerciseLoop
                val identity = stableIdentity
                    ?: exercise.name.trim().lowercase(Locale.ROOT).takeIf { it.isNotBlank() && it != "unknown" }
                    ?: return@exerciseLoop
                val rowUid = exercise.id.ifBlank { "legacy-row:$rowIndex" }
                exercise.sets.forEachIndexed setLoop@ { setIndex, set ->
                    if (!TrainingSetPolicy.isValidWorkingSet(exercise, set)) return@setLoop
                    val occurredAt = PersonalBestPolicy.occurredAt(set, workout.date, zoneId) ?: return@setLoop
                    if (occurredAt.isAfter(now) || !PersonalBestPolicy.isAfterReset(set, workout.date, resetAt, zoneId)) return@setLoop
                    val setUid = set.id.ifBlank { "legacy-set:$setIndex" }
                    values(exercise, set, mode).forEach { (kind, value, load, reps) ->
                        val key = PersonalRecordKey(identity, mode, equipment, kind, load, reps)
                        candidates += Candidate(PersonalRecordEvent(key, value, null, workoutUid, rowUid, setUid, exercise.name, occurredAt), setIndex)
                    }
                }
            }
        }
        val best = mutableMapOf<PersonalRecordKey, Double>()
        val seen = mutableSetOf<String>()
        return candidates.sortedWith(compareBy<Candidate> { it.event.occurredAt }
            .thenBy { it.event.workoutId }.thenBy { it.event.exerciseRowUid }.thenBy { it.order }.thenBy { it.event.setUid })
            .mapNotNull { candidate ->
                val event = candidate.event
                if (!seen.add(event.identity)) return@mapNotNull null
                val previous = best[event.key]
                val lowerBetter = event.key.kind == PersonalRecordKind.LEAST_ASSISTANCE
                val improved = previous != null && abs(event.value - previous) > 1e-6 &&
                    (if (lowerBetter) event.value < previous else event.value > previous)
                if (previous != null && !improved) return@mapNotNull null
                best[event.key] = event.value
                event.copy(previousValue = previous)
            }
    }

    fun winners(events: List<PersonalRecordEvent>): List<PersonalRecordEvent> =
        events.groupBy { it.key }.values.map { it.last() }

    private data class Value(val kind: PersonalRecordKind, val value: Double, val load: Double? = null, val reps: Double? = null)
    private fun values(exercise: HistoryExercise, set: HistoryExerciseSet, mode: TrackingMode): List<Value> = buildList {
        val load = round(set.weight * 1000.0) / 1000.0
        when (mode) {
            TrackingMode.LOAD_REPS, TrackingMode.ADDED_LOAD_REPS -> {
                if (load > 0.0) add(Value(PersonalRecordKind.HEAVIEST_LOAD, load))
                TrainingSetPolicy.estimatedOneRm(exercise, set)?.let { add(Value(PersonalRecordKind.ESTIMATED_ONE_RM, it)) }
                add(Value(PersonalRecordKind.MOST_REPS, set.reps, load))
            }
            TrackingMode.BODYWEIGHT_REPS -> add(Value(PersonalRecordKind.MOST_REPS, set.reps, 0.0))
            TrackingMode.ASSISTED_REPS -> {
                add(Value(PersonalRecordKind.LEAST_ASSISTANCE, load, reps = set.reps))
                add(Value(PersonalRecordKind.MOST_REPS, set.reps, load))
            }
            TrackingMode.DURATION -> add(Value(PersonalRecordKind.LONGEST_DURATION, set.reps))
            TrackingMode.WEIGHTED_DURATION -> add(Value(PersonalRecordKind.LONGEST_DURATION, set.reps, load))
            TrackingMode.DURATION_DISTANCE -> if (set.weight > 0.0) add(Value(PersonalRecordKind.FARTHEST_DISTANCE, set.weight))
            TrackingMode.UNKNOWN -> Unit
        }
    }
}
