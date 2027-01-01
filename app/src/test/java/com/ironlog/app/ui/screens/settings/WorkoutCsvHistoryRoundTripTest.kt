package com.ironlog.app.ui.screens.settings

import com.ironlog.app.data.export.WorkoutCsvCodec
import com.ironlog.app.data.model.CompletedExerciseInput
import com.ironlog.app.data.model.CreateCompletedWorkoutInput
import com.ironlog.app.data.model.SetInput
import com.ironlog.app.data.objectbox.AppSettingEntity
import com.ironlog.app.data.objectbox.ExerciseEntity
import com.ironlog.app.data.objectbox.MyObjectBox
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.WorkoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutCsvHistoryRoundTripTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun matchedLibraryIdentityRetainsPerformedNameAfterPersistedCsvRoundTrip(): Unit = runBlocking {
        withContext(Dispatchers.IO) {
            MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
                val exercise = ExerciseEntity().apply {
                    uid = "bench"
                    name = "Bench Press"
                    normalizedName = "bench press"
                    trackingType = "weight_reps"
                }
                store.boxFor(ExerciseEntity::class.java).put(exercise)
                val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
                repo.createCompletedWorkout(CreateCompletedWorkoutInput(
                    startedAt = 1000L, durationSeconds = 0, name = "Push",
                    exerciseData = listOf(CompletedExerciseInput(exerciseId = exercise.uid,
                        name = "Paused Bench", trackingType = "weight_reps", note = "Exercise note",
                        sets = listOf(SetInput(weight = 1.23456, reps = 8.0, notes = "Set note")))),
                ))
                val before = repo.completedHistorySnapshot().single()
                val rows = WorkoutCsvCodec.parse(WorkoutCsvCodec.encode(listOf(before)), "lbs").rows
                val inputs = buildWorkoutCsvInputs(rows, listOf(exercise))
                val imported = repo.createCompletedWorkouts(inputs).single()
                val after = repo.completedHistorySnapshot().single { it.id == imported.uid }
                assertEquals(before.exercises.single().exerciseId, after.exercises.single().exerciseId)
                assertEquals("Paused Bench", after.exercises.single().name)
                assertEquals("Exercise note", after.exercises.single().note)
                assertEquals("Set note", after.exercises.single().sets.single().note)
                assertEquals(1.23456, after.exercises.single().sets.single().weight, 0.0)
            }
        }
    }
}
