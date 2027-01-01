package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ironlog.app.domain.intelligence.RecoveryScore
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.recovery.RecoveryReadinessSummary
import com.ironlog.app.ui.screens.workout.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RecoveryAndKeyboardPolishInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun unknownReadinessStaysUnknownAndPainExplanationNeverNeedsDisclosure() {
        val pain = mutableStateOf(false)
        var checkIns = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                ThemeProvider("light") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        RecoveryReadinessSummary(
                            RecoveryScore(0, "unknown", if (pain.value) "Pain flagged. Avoid painful movements." else "Recorded workload is needed.", hasEvidence = false),
                            "No mapped workout evidence", pain.value, { checkIns++ })
                    }
                }
            }
        }
        compose.onNodeWithText("—").assertIsDisplayed()
        compose.onNodeWithText("Establish a baseline").assertIsDisplayed()
        compose.onNodeWithText("Recorded workload is needed.").assertDoesNotExist()
        compose.onNodeWithText("How readiness is estimated").performClick()
        compose.onNodeWithText("Recorded workload is needed.").assertIsDisplayed()
        compose.onNodeWithText("Hide readiness explanation").performClick()
        compose.onNodeWithText("Update manual check-in").performClick()
        compose.runOnIdle { assertEquals(1, checkIns); pain.value = true }
        compose.onNodeWithText("Review pain").assertIsDisplayed()
        compose.onNodeWithText("Pain flagged. Avoid painful movements.").assertIsDisplayed()
    }

    @Test fun boundedKeyboardCanScrollToZeroNextAndDoneAtLargeTextWithEffortControls() {
        val field = mutableStateOf(GymInputField.LOAD)
        val value = mutableStateOf("")
        var next = 0
        var closed = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                ThemeProvider("dark") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        Box(Modifier.width(384.dp).height(280.dp)) {
                            IronLogGymKeyboard("Synthetic squat", field.value, "KG", "REPS", value.value, "rpe", GymEffort(),
                                { value.value = it }, {}, { next++ }, { closed++ }, {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("0", substring = false).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("0", value.value) }
        compose.onNodeWithText("NEXT").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, next); field.value = GymInputField.QUANTITY }
        compose.onNodeWithText("DONE").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(2, next) }
        compose.onNodeWithText("Close").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, closed) }
    }
}
