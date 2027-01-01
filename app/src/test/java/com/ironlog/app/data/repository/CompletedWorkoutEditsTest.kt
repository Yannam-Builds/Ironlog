package com.ironlog.app.data.repository

import com.ironlog.app.data.model.*
import com.ironlog.app.data.objectbox.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompletedWorkoutEditsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun lateForeignRowConflictRollsBackEarlierSetWritesAndRawNotesRemainExact(): Unit = runBlocking {
        MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
            val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
            for (uid in listOf("first", "foreign")) repo.createCompletedWorkout(CreateCompletedWorkoutInput(uid = uid, startedAt = 1000L, durationSeconds = 1,
                exerciseData = listOf(CompletedExerciseInput(name = "Test press", sets = listOf(SetInput(uid = "$uid-set", weight = 10.0, reps = 8.0))))))
            val workoutBox = store.boxFor(WorkoutEntity::class.java)
            val linkBox = store.boxFor(WorkoutExerciseEntity::class.java)
            val setBox = store.boxFor(WorkoutSetEntity::class.java)
            val workout = workoutBox.all.first { it.uid == "first" }.apply { notes = "  " }; workoutBox.put(workout)
            val link = linkBox.all.first { it.workoutUid == "first" }.apply { notes = " \t "; supersetGroup = "  " }; linkBox.put(link)
            val set = setBox.all.first { it.uid == "first-set" }.apply { notes = "  " }; setBox.put(set)
            val history = HistoryRepository(store)
            val original = history.completedSnapshot().first { it.id == "first" }
            val foreign = history.completedSnapshot().first { it.id == "foreign" }.exercises.single()
            val changed = original.copy(exercises = original.exercises.map { it.copy(sets = it.sets.map { row -> row.copy(reps = 9.0) }) })
            assertTrue(runCatching { history.updateCompletedWorkout(original, changed.copy(exercises = changed.exercises + foreign)) }.isFailure)
            assertEquals(original, history.completedSnapshot().first { it.id == "first" })
            history.updateCompletedWorkout(original, changed)
            assertEquals("  ", workoutBox.get(workout.objectBoxId).notes)
            assertEquals(" \t ", linkBox.get(link.objectBoxId).notes)
            assertEquals("  ", setBox.get(set.objectBoxId).notes)
            assertEquals("  ", linkBox.get(link.objectBoxId).supersetGroup)
        }
    }

    @Test fun editRetainsDatabaseIdentitiesSnapshotProvenanceAndExactUnchangedFields(): Unit = runBlocking {
        MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
            val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
            repo.createCompletedWorkout(CreateCompletedWorkoutInput(uid = "w", startedAt = 1000L, durationSeconds = 61, imported = true,
                exerciseData = listOf(CompletedExerciseInput(name = "Frozen press", trackingType = "weight_reps", sets = listOf(
                    SetInput(uid = "s", weight = 20.123456, reps = 8.0, rir = 1.5, rpe = 8.5, restSeconds = 77, completedAt = 1234L))))))
            val history = HistoryRepository(store)
            val original = history.completedSnapshot().single()
            val row = store.boxFor(WorkoutExerciseEntity::class.java).all.single()
            val set = store.boxFor(WorkoutSetEntity::class.java).all.single()
            val workout = store.boxFor(WorkoutEntity::class.java).all.single()
            history.updateCompletedWorkout(original, original.copy(summaryText = "Edited notes", exercises = original.exercises.map { ex -> ex.copy(sets = ex.sets.map { it.copy(reps = 9.0) }) }))
            val updated = history.completedSnapshot().single()
            assertEquals(9.0, updated.exercises.single().sets.single().reps, 0.0)
            assertEquals(1.5, updated.exercises.single().sets.single().rir!!, 0.0)
            assertEquals(77, updated.exercises.single().sets.single().restSeconds)
            assertEquals(1234L, updated.exercises.single().sets.single().completedAt)
            assertEquals(row.objectBoxId, store.boxFor(WorkoutExerciseEntity::class.java).all.single().objectBoxId)
            assertEquals(row.exerciseSnapshotJson, store.boxFor(WorkoutExerciseEntity::class.java).all.single().exerciseSnapshotJson)
            assertEquals(set.objectBoxId, store.boxFor(WorkoutSetEntity::class.java).all.single().objectBoxId)
            assertEquals(workout.objectBoxId, store.boxFor(WorkoutEntity::class.java).all.single().objectBoxId)
            assertTrue(updated.imported); assertEquals(61, updated.duration)
            assertTrue(runCatching { history.updateCompletedWorkout(original, original.copy(name = "Stale")) }.isFailure)
            assertEquals(updated, history.completedSnapshot().single())
        }
    }
}
