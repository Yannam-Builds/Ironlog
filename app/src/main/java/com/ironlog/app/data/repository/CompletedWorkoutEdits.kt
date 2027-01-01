package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.history.captureHistoricalExerciseSnapshot
import com.ironlog.app.data.history.HistoricalExerciseSnapshotCodec
import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.ui.model.HistoryEntry
import io.objectbox.BoxStore

/** A date edit moves the whole interval. An unrelated notes edit must preserve the original clock. */
internal fun WorkoutEntity.editTiming(start: Long?, seconds: Int?) {
    val newStart = start ?: startedAt
    val newDuration = seconds?.coerceAtLeast(0) ?: durationSeconds
    if (newStart == startedAt && newDuration == durationSeconds) return
    require(newStart >= 0L && newDuration >= 0) { "Invalid workout time." }
    if (status == "completed" || completedAt != null) {
        completedAt = Math.addExact(newStart, newDuration * 1000L)
    }
    startedAt = newStart
    durationSeconds = newDuration
}

internal fun applyCompletedWorkoutEdit(store: BoxStore, expected: HistoryEntry, replacement: HistoryEntry) {
    require(expected.id == replacement.id && expected.imported == replacement.imported && expected.planDayUid == replacement.planDayUid) { "Workout identity and provenance cannot change." }
    val started = requireNotNull(parseHistoryInstant(replacement.date)) { "Invalid date." }.toEpochMilli()
    require(replacement.duration >= 0 && started <= System.currentTimeMillis()) { "Invalid duration or future date." }
    val completed = Math.addExact(started, replacement.duration.toLong() * 1000L)
    require(completed <= System.currentTimeMillis()) { "Workout must finish before now." }
    require(replacement.rating == null || replacement.rating.isFinite() && replacement.rating in 1.0..5.0) { "Invalid rating." }
    val rows = replacement.exercises
    require(rows.map { it.id }.distinct().size == rows.size && rows.all { it.id.isNotBlank() }) { "Duplicate exercise identity." }
    val incomingSets = rows.flatMap { it.sets }
    require(incomingSets.map { it.id }.distinct().size == incomingSets.size && incomingSets.all { it.id.isNotBlank() }) { "Duplicate set identity." }
    incomingSets.forEach { set ->
        val old = expected.exercises.flatMap { it.sets }.firstOrNull { it.id == set.id }
        if (old == null || old.weight != set.weight) require(set.weight.isFinite() && set.weight >= 0) { "Invalid load." }
        if (old == null || old.reps != set.reps) require(set.reps.isFinite() && set.reps > 0) { "Invalid reps or seconds." }
        if (old == null || old.restSeconds != set.restSeconds) require(set.restSeconds >= 0) { "Invalid rest." }
        listOf(set.rpe to old?.rpe, set.rir to old?.rir).forEach { (value, prior) ->
            if (old == null || value != prior) require(value == null || value.isFinite() && value in 0.0..10.0) { "Invalid effort." }
        }
    }
    store.runInTx {
        val workouts = store.boxFor(WorkoutEntity::class.java)
        val linksBox = store.boxFor(WorkoutExerciseEntity::class.java)
        val setsBox = store.boxFor(WorkoutSetEntity::class.java)
        val current = HistoryRepository(store).completedSnapshotBlocking().firstOrNull { it.id == expected.id }
        require(current == expected) { "This workout changed or was deleted. Close and reopen it before editing." }
        val workout = requireNotNull(workouts.query(WorkoutEntity_.uid.equal(expected.id)).build().use { it.findFirst() })
        val oldLinks = linksBox.query(WorkoutExerciseEntity_.workoutUid.equal(expected.id)).order(WorkoutExerciseEntity_.orderIndex).build().use { it.find() }
        val oldById = oldLinks.associateBy { it.uid }
        val oldSets = if (oldLinks.isEmpty()) emptyList() else setsBox.query(WorkoutSetEntity_.workoutExerciseUid.oneOf(oldLinks.map { it.uid }.toTypedArray())).order(WorkoutSetEntity_.setIndex).build().use { it.find() }
        val setsById = oldSets.associateBy { it.uid }
        val orderChanged = oldLinks.map { it.uid } != rows.map { it.id }
        val now = System.currentTimeMillis()
        rows.forEachIndexed { index, row ->
            val old = oldById[row.id]
            if (old != null) require(old.exerciseUid == row.exerciseId) { "A performed exercise cannot silently change identity." }
            else require(linksBox.query(WorkoutExerciseEntity_.uid.equal(row.id)).build().use { it.findFirst() } == null) { "Exercise row belongs to another workout." }
            val link = old ?: WorkoutExerciseEntity().apply {
                uid = row.id; workoutUid = workout.uid; this.workout.target = workout; createdAt = now
                val library = requireNotNull(store.boxFor(ExerciseEntity::class.java).query(ExerciseEntity_.uid.equal(row.exerciseId)).build().use { it.findFirst() }) { "Selected exercise no longer exists." }
                exerciseUid = library.uid; exercise.target = library
                val muscles = store.boxFor(ExerciseMuscleEntity::class.java).query(ExerciseMuscleEntity_.exerciseUid.equal(library.uid)).build().use { it.find() }
                exerciseSnapshotJson = HistoricalExerciseSnapshotCodec.encode(captureHistoricalExerciseSnapshot(library, muscles))
            }
            if (orderChanged || old == null) link.orderIndex = index
            val expectedRow = expected.exercises.firstOrNull { it.id == row.id }
            if (old == null || row.note != expectedRow?.note) link.notes = row.note.orEmpty()
            if (old == null || row.supersetGroup != expectedRow?.supersetGroup) link.supersetGroup = row.supersetGroup.orEmpty()
            link.updatedAt = now
            linksBox.put(link)
            val previousOrder = oldSets.filter { it.workoutExerciseUid == link.uid }.map { it.uid }
            val setOrderChanged = previousOrder != row.sets.map { it.id }
            row.sets.forEachIndexed { setIndex, input ->
                val previous = setsById[input.id]
                if (previous != null) require(previous.workoutExerciseUid == link.uid) { "Set belongs to another exercise row." }
                else require(setsBox.query(WorkoutSetEntity_.uid.equal(input.id)).build().use { it.findFirst() } == null) { "Set belongs to another workout." }
                val set = previous ?: WorkoutSetEntity().apply { uid = input.id; workoutExerciseUid = link.uid; workoutExercise.target = link; createdAt = now }
                if (setOrderChanged || previous == null) set.setIndex = setIndex + 1
                set.weight = input.weight; set.reps = input.reps; set.rpe = input.rpe; set.rir = input.rir
                set.restSeconds = input.restSeconds; set.completedAt = input.completedAt
                val expectedSet = expectedRow?.sets?.firstOrNull { it.id == input.id }
                if (previous == null || input.note != expectedSet?.note) set.notes = input.note
                set.isWarmup = input.isWarmup; set.isDropset = input.isDropset; set.isAmrap = input.isAmrap; set.toFailure = input.toFailure
                set.updatedAt = now; setsBox.put(set)
            }
        }
        val keepSets = incomingSets.map { it.id }.toSet()
        setsBox.remove(oldSets.filter { it.uid !in keepSets })
        val keepLinks = rows.map { it.id }.toSet()
        linksBox.remove(oldLinks.filter { it.uid !in keepLinks })
        val timingChanged = workout.startedAt != started || workout.durationSeconds != replacement.duration
        workout.name = replacement.name; workout.startedAt = started; workout.durationSeconds = replacement.duration
        if (timingChanged) workout.completedAt = completed
        workout.rating = replacement.rating
        if (replacement.summaryText != expected.summaryText) workout.notes = replacement.summaryText
        workout.updatedAt = now
        workouts.put(workout)
    }
}
