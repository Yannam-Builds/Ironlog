package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ironlog.app.domain.intelligence.WorkoutSuggestionEngine
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.UiPlanDay
import com.ironlog.app.ui.model.UiPlanExercise
import com.ironlog.app.ui.screens.home.DailyProofCard
import com.ironlog.app.ui.screens.home.StartWorkoutCard
import com.ironlog.app.ui.screens.home.homePlanDaysByRecovery
import com.ironlog.app.ui.screens.plans.PlanTargetFields
import com.ironlog.app.ui.screens.home.HomeRecoveryNotice
import com.ironlog.app.ui.screens.workout.WarmupSection
import com.ironlog.app.domain.training.WarmupPreset
import com.ironlog.app.ui.state.PendingWarmup
import com.ironlog.app.ui.viewmodel.GamificationUiState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Pure presentation fixture: callbacks are counters; no real workout is created or discarded. */
class HomeWorkoutPolishInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun recoveryExplanationKeepsLimitedEvidenceVisibleAndDoesNotStartAWorkout() {
        val explanation = "Upper has insufficient recovery evidence based on estimated training load. Limited exercise mapping or readiness data lowers confidence."
        compose.setContent {
            ThemeProvider("dark") {
                MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                    HomeRecoveryNotice("Limited recovery evidence", explanation)
                }
            }
        }
        compose.onNodeWithText("Limited recovery evidence").assertIsDisplayed()
        compose.onNodeWithText(explanation).assertDoesNotExist()
        compose.onNodeWithText("Why this suggestion?").performClick()
        compose.onNodeWithText(explanation).assertIsDisplayed()
        compose.onNodeWithText("Hide recovery explanation").performClick()
        compose.onNodeWithText(explanation).assertDoesNotExist()
        compose.onNodeWithText("Limited recovery evidence").assertIsDisplayed()
    }

    @Test fun warmupStatusWrapsAndQueueActionsRemainDistinctAtLargeText() {
        val generated = mutableStateOf(emptyList<PendingWarmup>())
        val pending = mutableStateOf(emptyList<PendingWarmup>())
        var queues = 0
        var skips = 0
        var logs = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                ThemeProvider("dark") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        Column(Modifier.width(323.dp).verticalScroll(rememberScrollState())) {
                            WarmupSection("fixture", WarmupPreset(), "kg", generated.value, pending.value,
                                false, if (generated.value.isEmpty()) 0.0 else 100.0,
                                onQueue = { queues++; pending.value = generated.value },
                                onLog = { logs++ }, onSkip = { skips++ }, onDismiss = {})
                        }
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Warm-up · enter working load", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty() && layouts.none { it.hasVisualOverflow })
        compose.onNodeWithText("Insert 0").assertDoesNotExist()
        compose.runOnIdle { generated.value = listOf(PendingWarmup("first", 40.0, 8), PendingWarmup("second", 60.0, 5)) }
        compose.onNodeWithText("Insert 2 warm-up sets").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, queues) }
        compose.onNodeWithText("Warm-up · 2 queued").assertIsDisplayed()
        compose.onNodeWithText("Skip").performScrollTo().performClick()
        compose.onNodeWithText("Log warm-up").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, skips); assertEquals(1, logs) }
    }

    @Test fun targetFieldsShareARowAtNormalScaleAndStackAtLargeText() {
        val large = mutableStateOf(false)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (large.value) 1.5f else 1f)) {
                ThemeProvider("dark") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        Column(Modifier.width(323.dp)) {
                            PlanTargetFields(
                                sets = { OutlinedTextField("3", {}, modifier = it.testTag("sets"), label = { Text("Sets") }) },
                                reps = { OutlinedTextField("8–12", {}, modifier = it.testTag("reps"), label = { Text("Reps") }) },
                                rest = { OutlinedTextField("90", {}, modifier = it.testTag("rest"), label = { Text("Rest") }) },
                            )
                        }
                    }
                }
            }
        }
        val sets = compose.onNodeWithTag("sets").fetchSemanticsNode().boundsInRoot
        val reps = compose.onNodeWithTag("reps").fetchSemanticsNode().boundsInRoot
        val rest = compose.onNodeWithTag("rest").fetchSemanticsNode().boundsInRoot
        assertEquals(sets.top, reps.top, 0.1f)
        assertEquals(sets.top, rest.top, 0.1f)
        assertTrue(sets.right <= reps.left && reps.right <= rest.left)
        compose.runOnIdle { large.value = true }
        val stackedSets = compose.onNodeWithTag("sets").fetchSemanticsNode().boundsInRoot
        val stackedReps = compose.onNodeWithTag("reps").fetchSemanticsNode().boundsInRoot
        val stackedRest = compose.onNodeWithTag("rest").fetchSemanticsNode().boundsInRoot
        assertTrue(stackedReps.top >= stackedSets.bottom && stackedRest.top >= stackedReps.bottom)
        assertEquals(stackedSets.width, stackedRest.width, 0.1f)
    }

    @Test fun nextDayAlternateDaysAndActiveIdentityKeepTheirOwnActionsAtLargeText() {
        var starts = 0
        var resumes = 0
        var discards = 0
        var alternate: String? = null
        val activeId = mutableStateOf<String?>(null)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                ThemeProvider("dark") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            StartWorkoutCard("Strength", "A long program name that stays secondary to the actual training day", 45,
                                planDays = listOf(UiPlanDay("push", "Push Day"), UiPlanDay("pull", "Pull Day")),
                                recommendedDayId = "push", activeWorkoutId = activeId.value,
                                activeWorkoutDayName = "", onClick = { starts++ },
                                onStartDay = { alternate = it }, onResumeWorkout = { resumes++ },
                                onDiscardWorkout = { discards++ })
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Push Day").assertIsDisplayed()
        compose.onNodeWithText("Start workout").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, starts) }
        compose.onNodeWithText("Start another day · 2 days").performScrollTo().performClick()
        compose.onNodeWithText("PULL DAY").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("pull", alternate)
            activeId.value = "synthetic-active"
        }
        compose.onNodeWithText("Workout in progress").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Resume workout").performScrollTo().performClick()
        compose.onNodeWithText("Discard workout").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, resumes)
            assertEquals(1, discards)
        }
    }

    @Test fun recommendedWorkoutActionsWaitForRecoveryBeforeEnabling() {
        val squat = UiPlanDay("legs", "Squat", exercises = listOf(UiPlanExercise("squat", "squat", "Squat", 3, "8", 90)))
        val bench = UiPlanDay("push", "Bench", exercises = listOf(UiPlanExercise("bench", "bench", "Bench Press", 3, "8", 90)))
        val plan = listOf(squat, bench)
        val engine = WorkoutSuggestionEngine()
        val readiness = mutableStateOf<Map<String, Double>?>(null)
        val started = mutableListOf<String>()
        compose.setContent {
            ThemeProvider("dark") {
                MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                    val rankedDays = homePlanDaysByRecovery(plan, readiness.value, engine)
                    val day = rankedDays?.first()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        StartWorkoutCard("Strength", "Two-day plan", 0,
                            planDays = rankedDays ?: plan, recommendedDayId = day?.id,
                            recommendationPending = day == null, onClick = { day?.let { started.add(it.id) } })
                        DailyProofCard(
                            gamState = GamificationUiState(dailyProofPrimaryRoute = "Home", dailyProofPrimaryActionLabel = "Start daily proof"),
                            onPrimaryAction = if (day == null) null else ({ started.add(day.id) }),
                            onOpenLedger = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Checking recovery…").assertIsDisplayed()
        compose.onNodeWithText("Squat").assertDoesNotExist()
        compose.onNodeWithText("Start workout").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Start workout").assertIsNotEnabled()
        compose.onNodeWithText("Start daily proof").assertIsNotEnabled()

        compose.runOnIdle { readiness.value = mapOf("Legs" to 0.2) }
        compose.onNodeWithText("Bench").assertIsDisplayed()
        compose.onNodeWithText("Start workout").performScrollTo().performClick()
        compose.onNodeWithText("Start daily proof").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("push", "push"), started) }
    }
}
