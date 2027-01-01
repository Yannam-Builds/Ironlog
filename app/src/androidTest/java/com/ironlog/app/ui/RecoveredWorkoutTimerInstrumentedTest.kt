package com.ironlog.app.ui

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.model.SetInput
import com.ironlog.app.data.objectbox.ExerciseEntity
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.data.objectbox.PlanDayEntity
import com.ironlog.app.data.objectbox.PlanEntity
import com.ironlog.app.data.objectbox.PlanExerciseEntity
import com.ironlog.app.data.objectbox.WorkoutEntity
import com.ironlog.app.data.objectbox.WorkoutExerciseEntity
import com.ironlog.app.data.objectbox.WorkoutSetEntity
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.services.WorkoutForegroundService
import com.ironlog.app.services.WorkoutTimerSettingKeys
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.workout.ActiveWorkoutScreen
import com.ironlog.app.ui.screens.workout.ActiveWorkoutViewModel
import com.ironlog.app.ui.state.PendingWarmup
import com.ironlog.app.ui.state.WorkoutAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

class RecoveredWorkoutTimerInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun regularSetStartsTimerAndCancelDiscardPreservesSavedSets() = recoveredWorkout(warmup = false)

    @Test fun queuedWarmupStartsTimerOnRecoveredWorkout() = recoveredWorkout(warmup = true)

    private fun recoveredWorkout(warmup: Boolean): Unit = runBlocking {
        val settings = SettingsRepository()
        assumeTrue("Preserve existing sessions", settings.getActiveWorkoutId().isNullOrBlank())
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.executeShellCommand(
                "pm grant ${context.packageName} ${Manifest.permission.POST_NOTIFICATIONS}",
            ).close()
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        fun hasWorkoutNotification() = manager.activeNotifications.any { it.id == WorkoutForegroundService.NOTIFICATION_ID }
        val store = ObjectBox.store
        val workouts = WorkoutRepository()
        val plan = PlanEntity().apply { name = "Timer regression" }
        val day = PlanDayEntity().apply { planUid = plan.uid; name = "Timer regression" }
        val exercise = ExerciseEntity().apply { name = "Timer regression press"; trackingType = "weight_reps"; isCustom = true }
        val planRow = PlanExerciseEntity().apply { planDayUid = day.uid; exerciseUid = exercise.uid; sets = 3; reps = "8" }
        store.runInTx {
            store.boxFor(PlanEntity::class.java).put(plan)
            store.boxFor(PlanDayEntity::class.java).put(day)
            store.boxFor(ExerciseEntity::class.java).put(exercise)
            store.boxFor(PlanExerciseEntity::class.java).put(planRow)
        }
        val session = workouts.startWorkoutFromPlanDay(day.uid)
        try {
            val row = workouts.getWorkoutDetailSnapshot(session.uid).exercises.single()
            val seedSet = workouts.addSet(row.uid, SetInput(weight = 30.0, reps = 8.0))
            settings.removeSetting("active_workout_id")
            workouts.resumeUnfinishedStrength(session.uid)
            val vm = compose.runOnUiThread { ViewModelProvider(compose.activity)[ActiveWorkoutViewModel::class.java] }
            compose.setContent { ThemeProvider("dark") { MaterialTheme { ActiveWorkoutScreen(dayId = day.uid, vm = vm) } } }
            compose.waitUntil(15_000) { vm.workoutState.value.setLog[0]?.singleOrNull()?.id == seedSet.uid }
            assertFalse(vm.timerStarted.value)
            assertNull(settings.getString(WorkoutTimerSettingKeys.START_WALL_MS))
            compose.runOnIdle {
                if (warmup) {
                    val pending = PendingWarmup(weightKg = 15.0, reps = 5)
                    vm.dispatch(WorkoutAction.QueueWarmups(0, listOf(pending)))
                    vm.logPendingWarmup(0, exercise.uid, pending, restSeconds = 0)
                } else {
                    vm.logSet(0, exercise.uid, "20", "8", "weight_reps", 0, "kg")
                }
            }
            compose.waitUntil(15_000) { vm.elapsedSeconds.value > 0 && hasWorkoutNotification() }
            assertTrue((settings.getString(WorkoutTimerSettingKeys.START_WALL_MS)?.toLongOrNull() ?: 0L) > 0L)

            if (!warmup) {
                compose.onAllNodesWithContentDescription("Menu").onFirst().performClick()
                compose.onNodeWithText("Discard Workout").performClick()
                compose.onNodeWithText("Discard this workout?").assertIsDisplayed()
                compose.onNodeWithText("Keep workout").performClick()
                assertEquals(session.uid, settings.getActiveWorkoutId())
                val retained = workouts.getWorkoutDetailSnapshot(session.uid)
                assertEquals("active", retained.workout.status)
                assertEquals(2, retained.sets.size)
            }

            val finished = CompletableDeferred<String?>()
            compose.runOnIdle {
                vm.completeWorkout(rating = 0, totalVolumeKg = 0.0,
                    onError = { finished.complete(it) }, onDone = { finished.complete(null) })
            }
            compose.waitUntil(15_000) { finished.isCompleted && !hasWorkoutNotification() }
            assertNull(finished.await())
            val saved = workouts.getWorkoutDetailSnapshot(session.uid)
            assertEquals("completed", saved.workout.status)
            assertTrue(saved.workout.durationSeconds > 0)
            assertEquals(2, saved.sets.size)
            assertEquals(if (warmup) 1 else 0, saved.sets.count { it.isWarmup })
            assertTrue(saved.sets.any { it.uid == seedSet.uid })
        } finally {
            compose.activityRule.scenario.close()
            if (settings.getActiveWorkoutId() == session.uid) workouts.abandonWorkout(session.uid)
            WorkoutForegroundService.stop(context, session.uid)
            settings.removeSetting("workout_post_processed_${session.uid}")
            val detail = workouts.getWorkoutDetailSnapshot(session.uid)
            store.runInTx {
                store.boxFor(WorkoutSetEntity::class.java).remove(detail.sets)
                store.boxFor(WorkoutExerciseEntity::class.java).remove(detail.exercises)
                store.boxFor(WorkoutEntity::class.java).remove(session.objectBoxId)
                store.boxFor(PlanExerciseEntity::class.java).remove(planRow.objectBoxId)
                store.boxFor(PlanDayEntity::class.java).remove(day.objectBoxId)
                store.boxFor(PlanEntity::class.java).remove(plan.objectBoxId)
                store.boxFor(ExerciseEntity::class.java).remove(exercise.objectBoxId)
            }
        }
    }
}
