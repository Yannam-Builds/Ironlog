package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.workout.ActiveWorkoutScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class SavedWorkoutRecoveryInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun missingPlanShowsStoredRowsAndNotesWithoutEmptyEditableWorkout() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".debug"))
        val store = ObjectBox.store
        val settings = SettingsRepository()
        assumeTrue("Existing QA strength session must be preserved", settings.getActiveWorkoutId().isNullOrBlank())
        val uid = "recovery-audit-${UUID.randomUUID()}"
        val workout = WorkoutEntity().apply { this.uid = uid; name = "Recovered legacy workout"; planDayUid = "$uid-missing-day"; status = "active" }
        val exercise = ExerciseEntity().apply { this.uid = "$uid-exercise"; name = "Recovered stored exercise"; trackingType = "weight_reps" }
        val row = WorkoutExerciseEntity().apply { this.uid = "$uid-row"; workoutUid = uid; exerciseUid = exercise.uid; notes = "Preserved legacy note" }
        val set = WorkoutSetEntity().apply { this.uid = "$uid-set"; workoutExerciseUid = row.uid; weight = 30.0; reps = 8.0 }
        store.runInTx {
            store.boxFor(WorkoutEntity::class.java).put(workout)
            store.boxFor(ExerciseEntity::class.java).put(exercise)
            store.boxFor(WorkoutExerciseEntity::class.java).put(row)
            store.boxFor(WorkoutSetEntity::class.java).put(set)
        }
        settings.setActiveWorkoutId(uid)
        try {
            compose.setContent { ThemeProvider("dark") { MaterialTheme { ActiveWorkoutScreen() } } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("1 stored exercises \u00b7 1 saved sets").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Preserved legacy note").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("0 exercises").assertDoesNotExist()
            compose.onNodeWithText("Finish workout").assertDoesNotExist()
            assertEquals(1, WorkoutRepository().getWorkoutDetailSnapshot(uid).exercises.size)
            assertEquals(1, WorkoutRepository().getWorkoutDetailSnapshot(uid).sets.size)
        } finally {
            compose.activityRule.scenario.close()
            WorkoutRepository().abandonWorkout(uid)
            store.runInTx {
                store.boxFor(WorkoutSetEntity::class.java).remove(set.objectBoxId)
                store.boxFor(WorkoutExerciseEntity::class.java).remove(row.objectBoxId)
                store.boxFor(WorkoutEntity::class.java).remove(workout.objectBoxId)
                store.boxFor(ExerciseEntity::class.java).remove(exercise.objectBoxId)
            }
        }
        Unit
    }
}
