package com.ironlog.app.ui

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.cardio.CardioMapDashboard
import com.ironlog.app.ui.screens.cardio.CardioRecordingActions
import com.ironlog.app.ui.theme.Text
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

class CardioRecordingPolishInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun runAndBikeOverviewAndSettingsAreSeparateBoundedAndKeepOneMap() {
        val sport = mutableStateOf(CardioSport.RUN)
        var mounts = 0
        var heightDp = 0
        compose.setContent { ThemeProvider("dark") { MaterialTheme {
            heightDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }.value.toInt()
            CardioMapDashboard(sport.value.displayName, "5.24 km", "Time 32:10 · Pace 6:08 /km", "GPS ready", {},
                map = { _, _ -> DisposableEffect(Unit) { mounts++; onDispose { mounts-- } }; Box(Modifier.fillMaxSize()) },
                actions = {}, options = { Text("Offline voice coach") })
        } } }
        for (activity in listOf(CardioSport.RUN, CardioSport.BIKE)) {
            compose.runOnIdle { sport.value = activity }
            compose.onNodeWithText("Details", substring = false).performClick()
            compose.onNodeWithText("Overview", substring = false).assertIsSelected()
            compose.onNodeWithText("Offline voice coach").assertDoesNotExist()
            val sheet = compose.onNodeWithTag("cardio-details-sheet").assertIsDisplayed()
            val bounds = sheet.getUnclippedBoundsInRoot()
            assertTrue("Details should leave map visible instead of filling the screen", (bounds.bottom - bounds.top).value <= heightDp * .78f)
            // A modal dialog and activity have different roots. Measure in screen coordinates.
            val node = sheet.fetchSemanticsNode()
            val bottom = node.layoutInfo.coordinates.localToScreen(
                androidx.compose.ui.geometry.Offset(0f, node.size.height.toFloat())).y
            val density = compose.activity.resources.displayMetrics.density
            assertTrue("Sheet bottom $bottom px must be near ${heightDp * density} px", bottom >= (heightDp - 80f) * density)
            compose.onNodeWithText("Settings", substring = false).performClick()
            compose.onNodeWithText("Offline voice coach").assertIsDisplayed()
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("cardio-details-sheet").assertDoesNotExist()
            compose.runOnIdle { assertEquals(1, mounts) }
        }
    }

    @Test fun startIsAnIconOnlyControlCenteredInsideTheDisc() {
        compose.setContent { ThemeProvider("dark") { MaterialTheme {
            Box(Modifier.fillMaxSize()) {
                CardioRecordingActions(CardioSport.RUN, CardioStatus.PREPARING, true, true, false, false,
                    floating = true, onAction = {})
            }
        } } }
        val circle = compose.onNodeWithContentDescription("Start run").getUnclippedBoundsInRoot()
        val play = compose.onNodeWithTag("cardio-start-play-mark", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        compose.onNodeWithText("START", useUnmergedTree = true).assertDoesNotExist()
        assertEquals((circle.left + circle.right).value / 2, (play.left + play.right).value / 2, 1f)
        assertEquals((circle.top + circle.bottom).value / 2, (play.top + play.bottom).value / 2, 1f)
        assertTrue((circle.right - circle.left).value >= 48f)
        assertTrue(play.bottom < circle.bottom)
    }
}
