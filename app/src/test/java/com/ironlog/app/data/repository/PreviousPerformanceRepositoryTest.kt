package com.ironlog.app.data.repository

import com.ironlog.app.data.history.HistoricalExerciseSnapshot
import com.ironlog.app.data.history.HistoricalExerciseSnapshotCodec
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.training.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class PreviousPerformanceRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `retained compatible Monday evidence differs from latest Thursday and ignores warmups`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                fun session(id: String, day: String, at: Long, load: Double, equipment: String = "barbell") {
                    store.boxFor(WorkoutEntity::class.java).put(WorkoutEntity().apply {
                        uid = id; planDayUid = day; startedAt = at; completedAt = at + 100; status = "completed"; imported = true
                    })
                    store.boxFor(WorkoutExerciseEntity::class.java).put(WorkoutExerciseEntity().apply {
                        uid = "$id-row"; workoutUid = id; exerciseUid = "bench"
                        exerciseSnapshotJson = HistoricalExerciseSnapshotCodec.encode(HistoricalExerciseSnapshot(
                            name = "Bench press", equipment = equipment, trackingType = "weight_reps"))
                    })
                    store.boxFor(WorkoutSetEntity::class.java).put(listOf(
                        WorkoutSetEntity().apply { uid = "$id-warmup"; workoutExerciseUid = "$id-row"; weight = 20.0; reps = 10.0; isWarmup = true; setIndex = 0 },
                        WorkoutSetEntity().apply { uid = "$id-set"; workoutExerciseUid = "$id-row"; weight = load; reps = 5.0; setIndex = 1 },
                    ))
                }
                session("monday", "heavy", 1000, 80.125)
                session("thursday", "light", 2000, 60.0)
                session("incompatible", "heavy", 2500, 100.0, "machine")
                session("future", "heavy", 5000, 150.0)
                val repo = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
                val request = PreviousPerformanceContext("bench", "heavy", TrackingMode.LOAD_REPS, "barbell")
                val same = repo.getLastExerciseSession("bench", Instant.ofEpochMilli(3000), request, PreviousPerformanceScope.SAME_PLAN_DAY)
                val any = repo.getLastExerciseSession("bench", Instant.ofEpochMilli(3000), request, PreviousPerformanceScope.ANY_WORKOUT)
                assertEquals("monday", same?.workoutId)
                assertEquals("monday-row", same?.workoutExerciseId)
                assertTrue(same!!.imported)
                assertEquals(80.125, same.sets.single().weight, 0.000001)
                assertEquals("thursday", any?.workoutId)
                assertNull(repo.getLastExerciseSession("bench", Instant.ofEpochMilli(3000), request.copy(planDayUid = null), PreviousPerformanceScope.SAME_PLAN_DAY))
            } finally { store.closeThreadResources() }
        }
    }
}
