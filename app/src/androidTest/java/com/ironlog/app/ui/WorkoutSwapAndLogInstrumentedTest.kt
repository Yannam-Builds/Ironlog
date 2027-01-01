package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.workout.ActiveWorkoutScreen
import com.ironlog.app.ui.screens.workout.ActiveWorkoutViewModel
import com.ironlog.app.ui.state.AddedExerciseEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

class WorkoutSwapAndLogInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun addedRowSwitchesTrackingAndLogsToTheSamePersistentRow() = swapAndLog(machine = false)

    @Test fun swappedMachineCrunchUsesExternalWeight() = swapAndLog(machine = true)

    private fun swapAndLog(machine: Boolean): Unit = runBlocking {
        val settings = SettingsRepository()
        assumeTrue("Preserve existing sessions", settings.getActiveWorkoutId().isNullOrBlank())
        val store = ObjectBox.store
        val repo = WorkoutRepository()
        val bench = ExerciseEntity().apply {
            name = "Fixture press"; trackingType = "weight_reps"; equipment = "Barbell"; isCustom = true
        }
        val replacement = ExerciseEntity().apply {
            name = if (machine) "Fixture Ab Crunch Machine" else "Fixture hold"
            trackingType = if (machine) "weight_reps" else "duration"
            equipment = if (machine) "Machine" else "Bodyweight"
            isCustom = true
        }
        val session = repo.startEmptyWorkout("Swap regression")
        try {
            store.boxFor(ExerciseEntity::class.java).put(bench, replacement)
            val vm = compose.runOnUiThread { ViewModelProvider(compose.activity)[ActiveWorkoutViewModel::class.java] }
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                ActiveWorkoutScreen(startEmpty = true, vm = vm, weightUnitOverride = "kg")
            } } }
            compose.waitUntil(15000) { vm.activeWorkoutIdSignal.value == session.uid }
            compose.runOnIdle { vm.addExerciseToWorkout(AddedExerciseEntry(bench.uid, bench.name)) }
            compose.waitUntil(10000) { compose.onAllNodesWithText(bench.name).fetchSemanticsNodes().isNotEmpty() }
            val original = repo.getWorkoutDetailSnapshot(session.uid).exercises.single().uid
            compose.onNodeWithText("KG").performScrollTo().performTextReplacement("60")
            compose.onAllNodesWithContentDescription("Menu").onLast().performClick()
            compose.onNodeWithText("Swap Exercise").performClick()
            compose.onNodeWithText("Search exercise").performTextReplacement(replacement.name)
            compose.waitUntil(10000) {
                compose.onAllNodes(hasText(replacement.name) and hasClickAction() and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasText(replacement.name) and hasClickAction() and !hasSetTextAction()).performClick()
            compose.onNodeWithText("Session + plan").assertDoesNotExist()
            compose.onNodeWithText("This session").performClick()
            compose.waitUntil(10000) {
                compose.onAllNodesWithText(replacement.name).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("This session").fetchSemanticsNodes().isEmpty() &&
                    compose.onAllNodesWithText(bench.name).fetchSemanticsNodes().isEmpty()
            }
            if (machine) {
                compose.onNodeWithText("ADDED KG").assertDoesNotExist()
                compose.onNodeWithText("KG").performScrollTo().performTextReplacement("25")
                compose.onNodeWithText("REPS").performScrollTo().performTextReplacement("12")
            } else {
                compose.onNodeWithText("KG").assertDoesNotExist()
                compose.onNodeWithText("SECONDS").performScrollTo().performTextReplacement("42")
            }
            compose.waitUntil(10000) { compose.onAllNodes(hasText("LOG") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("LOG").performScrollTo().performClick()
            compose.waitUntil(10000) { vm.workoutState.value.setLog[0]?.size == 1 }
            val saved = repo.getWorkoutDetailSnapshot(session.uid)
            assertEquals(replacement.uid, saved.exercises.single().exerciseUid)
            assertEquals(original, saved.sets.single().workoutExerciseUid)
            assertEquals(if (machine) 25.0 else 0.0, saved.sets.single().weight, 0.0)
            assertEquals(if (machine) 12.0 else 42.0, saved.sets.single().reps, 0.0)
            compose.runOnIdle { vm.discardWorkout() }
            compose.waitUntil(10000) { vm.activeWorkoutIdSignal.value == null }
        } finally {
            compose.activityRule.scenario.close()
            if (settings.getActiveWorkoutId() == session.uid) repo.abandonWorkout(session.uid)
            val detail = repo.getWorkoutDetailSnapshot(session.uid)
            store.runInTx {
                store.boxFor(WorkoutSetEntity::class.java).remove(detail.sets)
                store.boxFor(WorkoutExerciseEntity::class.java).remove(detail.exercises)
                store.boxFor(WorkoutEntity::class.java).remove(session.objectBoxId)
                store.boxFor(ExerciseEntity::class.java).remove(bench, replacement)
            }
        }
    }
}
