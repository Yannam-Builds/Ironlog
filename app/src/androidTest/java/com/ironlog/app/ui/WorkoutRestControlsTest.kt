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
import com.ironlog.app.ui.screens.workout.WorkoutRestControls
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WorkoutRestControlsTest {
    @get:Rule val compose = createComposeRule()
    @Test fun largeTextActionsWrapAndKeepAccessibleTargets() {
        var adds = 0; var pauses = 0; var skips = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ThemeProvider("dark") { MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        WorkoutRestControls("01:30", false, true,
                            "Seated chest press · last set 60 kg × 8",
                            { adds++ }, { pauses++ }, { skips++ })
                    }
                } }
            }
        }
        listOf("Add 30 seconds", "Pause rest", "Skip rest").forEach { label ->
            val node = compose.onNodeWithContentDescription(label)
            node.assertIsDisplayed().assertHasClickAction()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp)
            node.performClick()
        }
        compose.runOnIdle { assertEquals(listOf(1, 1, 1), listOf(adds, pauses, skips)) }
    }
}
