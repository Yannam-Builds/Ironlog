package com.ironlog.app.data.repository

import com.ironlog.app.data.model.*
import com.ironlog.app.data.objectbox.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutBatchImportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aLaterWriteConflictRollsBackEarlierImportedSessionsAndExercises(): Unit = runBlocking {
        withContext(Dispatchers.IO) {
            MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
                val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
                val input = CreateCompletedWorkoutInput(uid = "duplicate", startedAt = 1000L, durationSeconds = 0,
                    exerciseData = listOf(CompletedExerciseInput(name = "Synthetic press", sets = listOf(SetInput(weight = 10.0, reps = 8.0)))), imported = true)
                assertTrue(runCatching { repo.createCompletedWorkouts(listOf(input, input.copy(startedAt = 2000L))) }.isFailure)
                store.callInReadTx {
                    assertEquals(0L, store.boxFor(WorkoutEntity::class.java).count())
                    assertEquals(0L, store.boxFor(WorkoutSetEntity::class.java).count())
                    assertEquals(0L, store.boxFor(ExerciseEntity::class.java).count())
                }
            }
        }
    }
}
