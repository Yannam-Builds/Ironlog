package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.recovery.ReadinessTrendChart
import com.ironlog.app.ui.screens.recovery.readinessTrendDescription
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

class ReadinessTrendAccessibilityInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)
    @Test fun actualChartExposesDatedScoresAndMissingEstimates() {
        val values = listOf("2026-11-10" to null, "2026-11-11" to 0, "2026-11-12" to 85)
        compose.setContent { ThemeProvider("dark") { MaterialTheme {
            ReadinessTrendChart(values, Modifier.width(360.dp).height(120.dp))
        } } }
        compose.onNodeWithContentDescription(readinessTrendDescription(values)).assertIsDisplayed()
    }
}
