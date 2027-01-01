package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.*
import com.ironlog.app.ui.screens.history.CompletedWorkoutEditor
import com.ironlog.app.ui.screens.history.HistoryEditSelectionSaver
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CompletedWorkoutEditingInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun sparseSetEditSurvivesParentRestorationWithExactBaseline() {
        val original = HistoryEntry("fixture", "2026-01-01T12:34:56.789Z", 61, 3.5, imported = true,
            exercises = listOf(HistoryExercise("row", "exercise", "Synthetic press", trackingType = "weight_reps",
                sets = listOf(HistoryExerciseSet("set", weight = 20.123456789, reps = 8.0, rir = 1.5, restSeconds = 77, completedAt = 1234L)))))
        var saved: HistoryEntry? = null
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var selected by rememberSaveable(stateSaver = HistoryEditSelectionSaver) { mutableStateOf<HistoryEntry?>(null) }
            ThemeProvider("dark") {
                MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                    Button(onClick = { selected = original }) { Text("Open fixture") }
                    selected?.let { entry -> CompletedWorkoutEditor(entry, emptyList(), "kg", { selected = null },
                        { saved = it; selected = null }, { fail("Delete must not run") }) }
                }
            }
        }
        compose.onNodeWithText("Open fixture").performClick()
        compose.onNodeWithText("Reps").performScrollTo().performTextReplacement("11")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Edit completed workout").assertExists()
        compose.onNodeWithText("Reps").performScrollTo().assertTextContains("11")
        compose.onNodeWithText("Save changes").performScrollTo().performClick()
        compose.runOnIdle {
            val result = requireNotNull(saved)
            assertEquals(original.copy(exercises = original.exercises.map { it.copy(sets = it.sets.map { row -> row.copy(reps = 11.0) }) }), result)
        }
    }
}
