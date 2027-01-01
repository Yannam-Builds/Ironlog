package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.ui.components.map.MapCoordinate
import com.ironlog.app.ui.components.map.rememberSmoothMapPosition
import com.ironlog.app.ui.context.LocalIronLogTheme
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.cardio.CardioMapDashboard
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

class CardioMapPresentationInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun markerMovesThroughIntermediatePositionsAndStaleFixSnapsWithoutExtrapolation() {
        val first = MapCoordinate(52.0, 20.0)
        val second = MapCoordinate(52.0001, 20.0001)
        val target = mutableStateOf(first)
        val fresh = mutableStateOf(true)
        var displayed: MapCoordinate? = null
        compose.setContent { MaterialTheme {
            val position = rememberSmoothMapPosition(target.value, fresh.value)
            SideEffect { displayed = position }
            Text("Map animation fixture")
        } }
        compose.runOnIdle { assertEquals(first, displayed) }
        Thread.sleep(400) // Establish a real fix interval; the animation itself uses the controlled frame clock.
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { target.value = second }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle {
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue(requireNotNull(displayed).latitude > first.latitude)
                assertTrue(requireNotNull(displayed).latitude < second.latitude)
            } else {
                assertEquals("Disabled animations must snap to the fresh fix", second, displayed)
            }
        }
        compose.mainClock.advanceTimeBy(2200)
        compose.runOnIdle { assertEquals(second, displayed) }
        val stale = MapCoordinate(52.01, 20.01)
        compose.runOnIdle { fresh.value = false; target.value = stale }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(stale, displayed) }
        compose.mainClock.autoAdvance = true
    }

    @Test fun statusIconsFollowLightAndTerrainTilesAndRestoreOnDashboardExit() = runBlocking {
        val settings = SettingsRepository()
        val old = settings.getString("cardio_map_theme")
        val visible = mutableStateOf(true)
        val lightApp = mutableStateOf(false)
        val controller = WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView)
        var previous = false
        compose.runOnUiThread { previous = controller.isAppearanceLightStatusBars }
        try {
            settings.setCardioMapTheme("LIGHT")
            compose.setContent { ThemeProvider("dark") {
                val theme = useTheme().copy(bg = if (lightApp.value) Color.White else Color.Black)
                CompositionLocalProvider(LocalIronLogTheme provides theme) { MaterialTheme {
                    if (visible.value) CardioMapDashboard("Run", "0.00 km", "GPS ready", "Preparing", {},
                        map = { _, _ -> }, actions = {}, options = {}) else Text("Outside dashboard")
                } }
            } }
            compose.waitUntil(10000) { compose.runOnIdle { controller.isAppearanceLightStatusBars } }
            settings.setCardioMapTheme("DARK")
            compose.waitUntil(10000) { compose.runOnIdle { !controller.isAppearanceLightStatusBars } }
            settings.setCardioMapTheme("TERRAIN")
            compose.runOnIdle { lightApp.value = true }
            compose.waitUntil(10000) { compose.runOnIdle { controller.isAppearanceLightStatusBars } }
            compose.runOnIdle { visible.value = false }
            compose.runOnIdle { assertEquals(previous, controller.isAppearanceLightStatusBars) }
        } finally {
            if (old == null) settings.removeSetting("cardio_map_theme") else settings.setString("cardio_map_theme", old)
        }
    }
}
