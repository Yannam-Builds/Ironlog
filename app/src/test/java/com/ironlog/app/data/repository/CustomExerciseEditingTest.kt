package com.ironlog.app.data.repository

import com.ironlog.app.data.model.CreateExerciseInput
import com.ironlog.app.data.objectbox.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CustomExerciseEditingTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `custom edit updates catalog and preserves completed workout metadata`() = runBlocking(Dispatchers.IO) {
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        try {
            val exercises = ExerciseRepository(boxStore = store)
            val original = exercises.createCustomExercise(CreateExerciseInput(
                name = "Original press", primaryMuscle = "Chest", equipment = "Dumbbell",
                category = "strength", trackingType = "weight_reps", secondaryMuscles = listOf("Triceps")))
            val workouts = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
            val workout = WorkoutEntity().apply { uid = "finished"; status = "active"; startedAt = 1000L }
            store.boxFor(WorkoutEntity::class.java).put(workout)
            val performed = workouts.addExerciseToWorkout(workout.uid, original.uid)
            workout.status = "completed"
            store.boxFor(WorkoutEntity::class.java).put(workout)
            val before = HistoryRepository(store).completedSnapshot()
            val snapshot = store.boxFor(WorkoutExerciseEntity::class.java).get(performed.objectBoxId).exerciseSnapshotJson
            val edited = exercises.updateCustomExercise(original.uid, CreateExerciseInput(
                name = "New row", primaryMuscle = "Back", equipment = "Cable", category = "strength",
                trackingType = "duration", secondaryMuscles = listOf("Biceps"), movementPattern = "Pull", difficulty = "advanced"))
            assertEquals(original.uid, edited.uid)
            assertEquals("New row", edited.name)
            assertEquals("Back", edited.primaryMuscle)
            assertEquals("[\"Biceps\"]", edited.secondaryMusclesJson)
            assertEquals("duration", edited.trackingType)
            assertEquals("Pull", edited.movementPattern)
            assertEquals(before, HistoryRepository(store).completedSnapshot())
            assertTrue(snapshot.isNullOrBlank())
            assertFalse(store.boxFor(WorkoutExerciseEntity::class.java).get(performed.objectBoxId).exerciseSnapshotJson.isNullOrBlank())
        } finally { store.closeThreadResources(); store.close() }
    }

    @Test fun `custom explicit tracking overrides exercise name inference and bodyweight remains supported`() = runBlocking(Dispatchers.IO) {
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        try {
            val repo = ExerciseRepository(boxStore = store)
            val hold = repo.createCustomExercise(CreateExerciseInput(name = "Timed press", primaryMuscle = "Chest", equipment = "Cable", category = "strength", trackingType = "duration"))
            assertEquals("duration", hold.trackingType)
            val body = repo.createCustomExercise(CreateExerciseInput(name = "Custom squat", primaryMuscle = "Quads", equipment = "Bodyweight", category = "strength", trackingType = "bodyweight"))
            assertEquals("weight_reps", body.trackingType)
            assertTrue(body.isBodyweight)
        } finally { store.closeThreadResources(); store.close() }
    }

    @Test fun `catalog edits reject builtins and duplicate names atomically`() = runBlocking(Dispatchers.IO) {
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        try {
            val box = store.boxFor(ExerciseEntity::class.java)
            val builtin = ExerciseEntity().apply { uid = "builtin"; name = "Builtin"; normalizedName = "builtin"; isCustom = false }
            val custom = ExerciseEntity().apply { uid = "custom"; name = "Custom"; normalizedName = "custom"; isCustom = true }
            box.put(builtin, custom)
            val repo = ExerciseRepository(boxStore = store)
            val input = CreateExerciseInput(name = "Builtin", primaryMuscle = "Back", equipment = "Cable", category = "strength")
            assertTrue(runCatching { repo.updateCustomExercise("builtin", input) }.isFailure)
            assertTrue(runCatching { repo.updateCustomExercise("custom", input) }.isFailure)
            assertEquals("Custom", box.get(custom.objectBoxId).name)
            assertEquals(2L, box.count())
        } finally { store.closeThreadResources(); store.close() }
    }
}
