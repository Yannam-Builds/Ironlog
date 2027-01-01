package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.body.BodyMeasurementsScreen
import com.ironlog.app.ui.viewmodel.BodyMeasurementUiRow
import com.ironlog.app.ui.viewmodel.BodyWeightUiRow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BodyTrackingInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun sharedWeightControlsAndMixedMeasurementHistoryKeepDeletionExplicit() {
        var deletes = 0
        compose.setContent {
            ThemeProvider("dark") {
                MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                    BodyMeasurementsScreen(
                        measurements = listOf(BodyMeasurementUiRow("fixture", 1L, "2026-10-27T10:00:00Z", 80.0, 101.6, null, null, null, "")),
                        bodyWeight = listOf(BodyWeightUiRow("fixture", 80.0, "2026-10-27T10:00:00Z")),
                        weightUnit = "lbs", onLogBodyWeight = {}, onAddMeasurement = {}, onDeleteMeasurement = { deletes++ })
                }
            }
        }
        compose.onNodeWithText("Goal weight").assertExists()
        compose.onNodeWithText("MEASUREMENTS").performClick()
        compose.onNodeWithText("WAIST").assertExists()
        compose.onAllNodesWithText("History & details")[1].performClick()
        compose.onNodeWithText("40.0 in").assertExists()
        compose.onNodeWithText("Delete entry").performScrollTo().performClick()
        compose.onNodeWithText("Delete measurement entry?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, deletes) }
    }
}
