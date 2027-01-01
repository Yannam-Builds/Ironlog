package com.ironlog.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.model.*
import com.ironlog.app.ui.screens.workout.RecentPerformanceSheet
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class RecentPerformanceInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scopeSwitchDoesNotChangeHistoryAndLargeTextCanDismiss() {
        val current = HistoryExercise(exerciseId = "bench", name = "Long named seated chest press with neutral grip",
            equipment = "Barbell", trackingType = "weight_reps", sets = listOf(HistoryExerciseSet(weight = 60.0, reps = 8.0)))
        val history = listOf(HistoryEntry("a", "2026-09-03T10:00:00Z", name = "Push day", planDayUid = "push", exercises = listOf(current)),
            HistoryEntry("b", "2026-09-04T10:00:00Z", name = "Full body day", planDayUid = "full", exercises = listOf(current)))
        var dismissed = false
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ThemeProvider("dark") { MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        RecentPerformanceSheet(history, current, "push", "kg", Instant.parse("2026-09-05T10:00:00Z"), onDismiss = { dismissed = true })
                    }
                } }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Full body day").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("This plan day").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Full body day").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Push day").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Back to workout").performScrollTo().performClick()
        compose.runOnIdle { org.junit.Assert.assertTrue(dismissed); org.junit.Assert.assertEquals(2, history.size) }
    }
}
