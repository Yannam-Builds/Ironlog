package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.training.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RestPreferencesRepositoryTest {
    @Test fun `plan inheritance replaces legacy rule without dropping other explicit contexts`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                settings.setString("active_workout_id", "w")
                store.boxFor(WorkoutEntity::class.java).put(WorkoutEntity().apply { uid = "w"; planDayUid = "day" })
                store.boxFor(WorkoutExerciseEntity::class.java).put(WorkoutExerciseEntity().apply { uid = "row"; workoutUid = "w"; exerciseUid = "bench" })
                store.boxFor(PlanExerciseEntity::class.java).put(PlanExerciseEntity().apply { uid = "plan-row"; planDayUid = "day"; exerciseUid = "bench" })
                val repo = RestPreferencesRepository(settings)
                val target = RestEditorTarget("w", "row", "bench", "plan-row")
                repo.saveActiveSelection(target, RestContext.WARMUP, 30, RestEditScope.PLAN, 90)
                assertEquals(RestDurations(working = 90, warmup = 30), repo.readPlan("plan-row"))
                repo.saveActiveSelection(target, RestContext.WORKING, null, RestEditScope.PLAN, 90)
                val inherited = RestPreferencesRepository(settings).readPlan("plan-row")!!
                assertNull(inherited.working)
                assertEquals(30, inherited.warmup)
                repo.updateExercise("bench", RestContext.WORKING, 150)
                assertEquals(150, RestPolicyResolver.resolve(RestContext.WORKING, plan = inherited,
                    exercise = repo.readExercise("bench")).seconds)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `stale active editor cannot write to finished or replacement workout`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                settings.setString("active_workout_id", "new")
                val repo = RestPreferencesRepository(settings)
                assertTrue(runCatching { repo.saveActiveSelection(RestEditorTarget("old", "row", "bench", "plan-row"),
                    RestContext.WORKING, 150, RestEditScope.EXERCISE, 90) }.isFailure)
                assertTrue(repo.readSession("old").isEmpty())
                assertEquals(RestDurations(), repo.readExercise("bench"))
                assertTrue(repo.observationKeys(emptySet(), emptySet(), "new").contains("active_workout_rest_override_new"))
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `editor identity survives reorder but rejects swap remove and session changes`() {
        val target = RestEditorTarget("w", "row", "bench", "plan-row")
        assertTrue(target.matches("w", "row", "bench", "plan-row"))
        assertFalse(target.matches("w", "other-row", "bench", "plan-row"))
        assertFalse(target.matches("w", "row", "squat", "plan-row"))
        assertFalse(target.matches("new", "row", "bench", "plan-row"))
        assertFalse(target.matches("w", "row", "bench", "different-plan"))
    }

    @Test fun `active rest transaction rejects removed swapped foreign and finished row bindings without any writes`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                settings.setString("active_workout_id", "w")
                val workouts = store.boxFor(WorkoutEntity::class.java)
                val rows = store.boxFor(WorkoutExerciseEntity::class.java)
                val plans = store.boxFor(PlanExerciseEntity::class.java)
                val workout = WorkoutEntity().apply { uid = "w"; planDayUid = "day" }
                val row = WorkoutExerciseEntity().apply { uid = "row"; workoutUid = "w"; exerciseUid = "bench" }
                val plan = PlanExerciseEntity().apply { uid = "plan-row"; planDayUid = "day"; exerciseUid = "bench" }
                workouts.put(workout); plans.put(plan)
                val repo = RestPreferencesRepository(settings)
                val target = RestEditorTarget("w", "row", "bench", "plan-row")
                suspend fun rejected(scope: RestEditScope = RestEditScope.EXERCISE) {
                    assertTrue(runCatching { repo.saveActiveSelection(target, RestContext.WORKING, 150, scope, 90) }.isFailure)
                    assertTrue(repo.readSession("w").isEmpty())
                    assertEquals(RestDurations(), repo.readExercise("bench"))
                    assertNull(repo.readPlan("plan-row"))
                }
                rejected() // Row was removed before the transaction.
                row.exerciseUid = "squat"; rows.put(row); rejected()
                row.exerciseUid = "bench"; row.workoutUid = "other"; rows.put(row); rejected()
                row.workoutUid = "w"; rows.put(row)
                plan.planDayUid = "foreign-day"; plans.put(plan); rejected(RestEditScope.PLAN)
                plan.planDayUid = "day"; plans.put(plan)
                workout.status = "completed"; workouts.put(workout); rejected()
                workout.status = "active"; workouts.put(workout)
                row.orderIndex = 7; rows.put(row) // Reorder retains stable identity.
                repo.saveActiveSelection(target, RestContext.WORKING, 150, RestEditScope.EXERCISE, 90)
                assertEquals(150, repo.readSession("w").getValue("row").working)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `legacy index rules migrate once and remain tied to rows after reorder`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                settings.setString("active_workout_rest_override_w", "{\"0\":0,\"1\":150}", "json")
                val repository = RestPreferencesRepository(settings)
                val first = repository.migrateLegacySession("w", mapOf(0 to "A", 1 to "B"))
                assertEquals(15, first.getValue("A").working)
                assertEquals(150, first.getValue("B").working)
                val reordered = repository.migrateLegacySession("w", mapOf(0 to "B", 1 to "A"))
                assertEquals(first, reordered)
                repository.updateSession("w", "A", RestContext.WORKING, null)
                assertNull(repository.migrateLegacySession("w", mapOf(0 to "A")).getValue("A").working)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `remembered default and session override commit together and malformed preference rolls back`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                val repository = RestPreferencesRepository(settings)
                repository.saveForSession("w", "row", "bench", RestContext.WARMUP, 45, true)
                assertEquals(45, repository.readExercise("bench").warmup)
                assertEquals(45, repository.readSession("w").getValue("row").warmup)
                settings.setString("rest_policy_v1:exercise:bench", "{\"version\":2}", "json")
                assertTrue(runCatching { repository.saveForSession("w", "row", "bench", RestContext.WARMUP, 90, true) }.isFailure)
                assertEquals(45, repository.readSession("w").getValue("row").warmup)
            } finally { store.closeThreadResources() }
        }
    }

    @get:Rule val temporary = TemporaryFolder()

    @Test fun `zero inherited and separate set-type defaults survive repository recreation`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                val first = RestPreferencesRepository(settings)
                first.updateExercise("bench", RestContext.WARMUP, 45)
                first.updateExercise("bench", RestContext.WORKING, 150)
                first.updateExercise("bench", RestContext.DROP_TRANSITION, 0)
                first.updateSession("workout", "stable-row", RestContext.WORKING, 0)
                val restored = RestPreferencesRepository(settings)
                assertEquals(RestDurations(working = 150, warmup = 45, dropTransition = 0), restored.readExercise("bench"))
                assertEquals(0, restored.readSession("workout").getValue("stable-row").working)
                restored.updateSession("workout", "stable-row", RestContext.WORKING, null)
                assertNull(restored.readSession("workout").getValue("stable-row").working)
                assertEquals(150, restored.readExercise("bench").working)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `codec rejects unsupported versions fractional negative and oversized rest`() {
        for (raw in listOf("{\"version\":2}", "{\"version\":1,\"working\":-1}",
            "{\"version\":1,\"working\":1.5}", "{\"version\":1,\"warmup\":3601}"))
            assertThrows(IllegalArgumentException::class.java) { RestPreferencesCodec.decode(raw) }
        assertEquals(RestDurations(working = 0), RestPreferencesCodec.decode(RestPreferencesCodec.encode(RestDurations(working = 0))))
        assertEquals(RestDurations(), RestPreferencesCodec.decode(null))
    }
}
