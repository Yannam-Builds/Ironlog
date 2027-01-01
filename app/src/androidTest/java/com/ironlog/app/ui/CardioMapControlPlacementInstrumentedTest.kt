package com.ironlog.app.ui

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.components.map.CardioRouteMap
import com.ironlog.app.ui.components.map.MapCoordinate
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.cardio.CardioMapDashboard
import com.ironlog.app.ui.screens.cardio.CardioRecordingActions
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Real map chrome, no recording service or saved fixtures. Never runs on a physical phone. */
class CardioMapControlPlacementInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun landscapeLargeTextMapControlsStayBelowMenuAndAboveRecordingActions() {
        val previousOrientation = compose.activity.requestedOrientation
        try {
            compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            compose.waitUntil(15000) {
                val config = compose.activity.resources.configuration
                config.screenWidthDp > config.screenHeightDp
            }
            val position = MapCoordinate(52.2297, 21.0122)
            compose.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                    ThemeProvider("dark") { MaterialTheme {
                        CardioMapDashboard("Run", "5.24 km", "Time 32:10 · Pace 6:08 /km", "Recording", {},
                            map = { padding, retry -> CardioRouteMap(
                                listOf(listOf(position, MapCoordinate(52.2298, 21.0123))),
                                currentPosition = position, currentPositionFresh = true, dark = true, dashboard = true,
                                cameraPadding = padding, reloadRequest = retry, modifier = Modifier.fillMaxSize()) },
                            actions = { CardioRecordingActions(CardioSport.RUN, CardioStatus.RECORDING,
                                attached = true, fixReady = true, busy = false, hasStarted = true,
                                floating = true, onAction = {}) }, options = {})
                    } }
                }
            }
            compose.waitForIdle()
            val top = compose.onNodeWithTag("dashboard-top-chrome").getUnclippedBoundsInRoot()
            val bottom = compose.onNodeWithTag("dashboard-bottom-chrome").getUnclippedBoundsInRoot()
            val controls = compose.onNodeWithTag("route-map-controls").getUnclippedBoundsInRoot()
            for (description in listOf("Map layers", "Fit route", "Follow location")) {
                val button = compose.onNodeWithContentDescription(description).assertIsDisplayed().getUnclippedBoundsInRoot()
                assertTrue("$description must not overlap top chrome", button.top >= top.bottom)
                assertTrue("$description must not overlap bottom chrome", button.bottom <= bottom.top)
            }
            compose.onNodeWithText("3D", substring = false).assertIsDisplayed()
            assertTrue("Short windows must use a horizontal control row", controls.right - controls.left > controls.bottom - controls.top)
        } finally { compose.activity.requestedOrientation = previousOrientation }
    }
}
