package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnfinishedStrengthRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `unpointed unfinished rows remain inspectable and resume preserves sets and other rows`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                val repo = WorkoutRepository(settings, store)
                val workouts = store.boxFor(WorkoutEntity::class.java)
                workouts.put(listOf(
                    WorkoutEntity().apply { uid = "old"; name = "Old push"; status = "active"; startedAt = 100L },
                    WorkoutEntity().apply { uid = "done"; status = "completed" },
                ))
                store.boxFor(WorkoutExerciseEntity::class.java).put(WorkoutExerciseEntity().apply { uid = "row"; workoutUid = "old" })
                store.boxFor(WorkoutSetEntity::class.java).put(WorkoutSetEntity().apply { uid = "set"; workoutExerciseUid = "row"; weight = 50.0; reps = 8.0 })
                assertNull(settings.getActiveWorkoutId())
                val summary = repo.unfinishedStrengthSessions().single()
                assertEquals("old", summary.uid)
                assertEquals(1L, summary.setCount)
                assertEquals(1, summary.exerciseCount)
                assertNull(settings.getActiveWorkoutId()) // inspection never mutates
                repo.resumeUnfinishedStrength("old")
                assertEquals("old", settings.getActiveWorkoutId())
                assertEquals(2L, workouts.count())
                assertEquals(50.0, store.boxFor(WorkoutSetEntity::class.java).all.single().weight, 0.0)
                settings.setStringBlocking("active_workout_start_ms", "123")
                repo.resumeUnfinishedStrength("old")
                assertEquals("123", settings.getStringBlocking("active_workout_start_ms"))
                assertThrows(IllegalStateException::class.java) { runBlocking { repo.resumeUnfinishedStrength("done") } }
                Unit
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `recovery cannot replace another active owner or cardio`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                val repo = WorkoutRepository(settings, store)
                store.boxFor(WorkoutEntity::class.java).put(listOf(
                    WorkoutEntity().apply { uid = "one"; status = "active" },
                    WorkoutEntity().apply { uid = "two"; status = "active" },
                ))
                settings.setActiveWorkoutId("one")
                assertThrows(IllegalStateException::class.java) { runBlocking { repo.resumeUnfinishedStrength("two") } }
                assertEquals("one", settings.getActiveWorkoutId())
                settings.clearActiveWorkoutId()
                store.boxFor(CardioSessionEntity::class.java).put(CardioSessionEntity().apply { uid = "run"; status = "PREPARING" })
                assertThrows(IllegalStateException::class.java) { runBlocking { repo.resumeUnfinishedStrength("two") } }
                assertNull(settings.getActiveWorkoutId())
                Unit
            } finally { store.closeThreadResources() }
        }
    }
}
