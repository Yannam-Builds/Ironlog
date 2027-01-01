package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.model.SetInput
import kotlinx.coroutines.runBlocking
import io.objectbox.BoxStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutExerciseMutationTest {
    @get:Rule val temporary = TemporaryFolder()

    private suspend fun withStore(block: suspend (BoxStore) -> Unit) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store -> block(store) }
    }

    @Test fun `swap then log freezes the replacement and a second swap cannot rewrite the plan or history`() = runBlocking {
        withStore { store ->
            val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
            val bench = ExerciseEntity().apply { uid = "bench"; name = "Bench Press"; trackingType = "weight_reps" }
            val plank = ExerciseEntity().apply { uid = "plank"; name = "Plank"; trackingType = "duration" }
            store.boxFor(ExerciseEntity::class.java).put(bench, plank)
            val workout = WorkoutEntity().apply { uid = "session"; status = "active"; planDayUid = "day" }
            store.boxFor(WorkoutEntity::class.java).put(workout)
            val plan = store.boxFor(PlanExerciseEntity::class.java)
            plan.put(*listOf("first", "second").map { key ->
                PlanExerciseEntity().apply {
                    uid = key; planDayUid = "day"; exerciseUid = bench.uid; exercise.target = bench
                }
            }.toTypedArray())
            val row = repo.addExerciseToWorkout(workout.uid, bench.uid)
            val other = repo.addExerciseToWorkout(workout.uid, plank.uid)
            val target = PlanSwapTarget("second", bench.uid)
            suspend fun rejected(day: PlanSwapTarget, expected: String = bench.uid) {
                assertTrue(runCatching { repo.swapWorkoutExercise(row.uid, plank.uid, workout.uid, expected, day) }.isFailure)
            }
            rejected(target.copy(rowUid = "removed"))
            rejected(target.copy(exerciseUid = "changed"))
            rejected(target, "stale")
            assertTrue(plan.all.all { it.exerciseUid == bench.uid })
            assertEquals("bench", repo.getWorkoutDetailSnapshot(workout.uid)!!.exercises.first { it.uid == row.uid }.exerciseUid)
            repo.swapWorkoutExercise(row.uid, plank.uid, workout.uid, bench.uid, target)
            repo.addSet(row.uid, SetInput(uid = "timed", reps = 42.0, restSeconds = 90))
            assertTrue(runCatching {
                repo.swapWorkoutExercise(row.uid, bench.uid, workout.uid, plank.uid, PlanSwapTarget("second", plank.uid))
            }.isFailure)
            assertEquals(mapOf("first" to "bench", "second" to "plank"), plan.all.associate { it.uid to it.exerciseUid })
            repo.completeWorkout(workout.uid, durationSecondsOverride = 60)
            val saved = repo.getWorkoutDetailSnapshot(workout.uid)!!
            assertEquals(row.uid, saved.sets.single().workoutExerciseUid)
            assertEquals(42.0, saved.sets.single().reps, 0.0)
            assertEquals(90, saved.sets.single().restSeconds)
            assertTrue(saved.exercises.first { it.uid == row.uid }.exerciseSnapshotJson.orEmpty().contains("Plank"))
            assertTrue(runCatching { repo.swapWorkoutExercise(other.uid, bench.uid, workout.uid, plank.uid) }.isFailure)
        }
    }

    @Test fun `abandon uses injected transaction and cannot clear another active session`() = runBlocking {
        withStore { store ->
            val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            val repo = WorkoutRepository(settings, store)
            val first = WorkoutEntity().apply { uid = "old-active"; status = "active" }
            val current = WorkoutEntity().apply { uid = "current-active"; status = "active" }
            store.boxFor(WorkoutEntity::class.java).put(first, current)
            settings.setActiveWorkoutId(current.uid)
            settings.setString("active_workout_start_ms", "123")
            assertEquals("abandoned", repo.abandonWorkout(first.uid).status)
            assertEquals(current.uid, settings.getActiveWorkoutId())
            assertEquals("123", settings.getString("active_workout_start_ms"))
            assertEquals("abandoned", repo.abandonWorkout(first.uid).status)
            assertEquals("abandoned", repo.abandonWorkout(current.uid).status)
            assertNull(settings.getActiveWorkoutId())
            assertNull(settings.getString("active_workout_start_ms"))
        }
    }

    @Test fun `completed session cannot be abandoned by stale action`() = runBlocking {
        withStore { store ->
            val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            val repo = WorkoutRepository(settings, store)
            val completed = WorkoutEntity().apply { uid = "completed"; status = "completed" }
            store.boxFor(WorkoutEntity::class.java).put(completed)
            settings.setActiveWorkoutId("other-session")
            val error = runCatching { repo.abandonWorkout(completed.uid) }.exceptionOrNull()
            assertTrue("reject completed state explicitly", error is IllegalStateException)
            assertEquals("completed", store.boxFor(WorkoutEntity::class.java).get(completed.objectBoxId).status)
            assertEquals("other-session", settings.getActiveWorkoutId())
        }
    }

    @Test fun `removing middle repeated exercise removes only its sets and compacts durable order`() = runBlocking {
        withStore { store ->
            val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
            val exercise = ExerciseEntity().apply { uid = "repeated"; name = "Bench" }
            store.boxFor(ExerciseEntity::class.java).put(exercise)
            val workout = WorkoutEntity().apply { uid = "active"; status = "active" }
            store.boxFor(WorkoutEntity::class.java).put(workout)
            val first = repo.addExerciseToWorkout(workout.uid, exercise.uid)
            val middle = repo.addExerciseToWorkout(workout.uid, exercise.uid)
            val last = repo.addExerciseToWorkout(workout.uid, exercise.uid)
            repo.addSet(first.uid, SetInput(uid = "kept", weight = 40.0, reps = 8.0))
            repo.addSet(middle.uid, SetInput(uid = "removed", weight = 50.0, reps = 8.0))
            repo.deleteWorkoutExercise(middle.uid)
            val added = repo.addExerciseToWorkout(workout.uid, exercise.uid)
            val rows = store.boxFor(WorkoutExerciseEntity::class.java).all.sortedBy { it.orderIndex }
            assertEquals(listOf(first.uid, last.uid, added.uid), rows.map { it.uid })
            assertEquals(listOf(0, 1, 2), rows.map { it.orderIndex })
            assertEquals(listOf("kept"), store.boxFor(WorkoutSetEntity::class.java).all.map { it.uid })
        }
    }

    @Test fun `failed outer transaction rolls back exercise removal and its set cascade`() = runBlocking {
        withStore { store ->
            val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
            val exercise = ExerciseEntity().apply { uid = "exercise"; name = "Bench" }
            store.boxFor(ExerciseEntity::class.java).put(exercise)
            val workout = WorkoutEntity().apply { uid = "active"; status = "active" }
            store.boxFor(WorkoutEntity::class.java).put(workout)
            val row = repo.addExerciseToWorkout(workout.uid, exercise.uid)
            repo.addSet(row.uid, SetInput(uid = "saved", weight = 40.0, reps = 8.0))
            // A repository-provided blocking transaction boundary makes cascade rollback deterministic.
            assertTrue(runCatching { store.runInTx {
                repo.deleteWorkoutExerciseBlocking(row.uid)
                error("rollback test")
            } }.isFailure)
            assertEquals(row.uid, store.boxFor(WorkoutExerciseEntity::class.java).all.single().uid)
            assertEquals("saved", store.boxFor(WorkoutSetEntity::class.java).all.single().uid)
        }
    }
}
