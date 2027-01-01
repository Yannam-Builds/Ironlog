package com.ironlog.app.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.ui.screens.cardio.CardioActivityDetailScreen
import kotlinx.coroutines.runBlocking
import java.util.UUID
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.cardio.CardioMapDashboard
import com.ironlog.app.ui.screens.cardio.CardioRecordingActions
import com.ironlog.app.ui.theme.Text
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** No GPS, database, map network access or recorder is needed to verify floating chrome. */
class CardioMapDashboardInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun phoneMapFillsDashboardAndCreditsRetainMapAndActionState() = dashboard(360, 720)
    @Test fun landscapeLargeTextKeepsExitMenuAndRecordingActionsReachable() {
        val original = compose.activity.requestedOrientation
        try {
            compose.activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            compose.waitUntil(15_000) { compose.activity.resources.configuration.screenWidthDp >= 640 }
            dashboard(640, 320)
        } finally {
            compose.activity.requestedOrientation = original
        }
    }

    @Test fun discardUnsavedDetailsFromBackReturnsToSavedMapAndKeepsStoredMetadata() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".debug"))
        val repository = CardioRepository()
        val uid = "dashboard-draft-${UUID.randomUUID()}"
        val elapsed = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val start = CardioClock(wall, elapsed, boot)
        var backs = 0
        repository.prepare(CardioSport.RUN, start, uid)
        try {
            repository.command(CardioCommand(uid, "start", CardioCommandType.START, start))
            repository.appendSamples(uid, listOf(CardioRouteSample(52.2297, 21.0122, 5.0,
                wall, elapsed, boot)), start)
            repository.finalize(CardioCommand(uid, "finish", CardioCommandType.FINISH, start))
            repository.updateMetadata(uid, "Saved run", "Stored note")
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                CardioActivityDetailScreen(uid, onBack = { backs++ })
            } } }
            compose.waitUntil(30000) { compose.onAllNodesWithTag("cardio-dashboard").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Details").performClick()
            compose.onNodeWithText("Edit details").performScrollTo().performClick()
            compose.onNodeWithText("Title").performTextReplacement("Unsaved draft")
            // A dialog owns its own window dispatcher. Exercise the real focused-window Back.
            compose.waitForIdle()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.waitUntil(10000) {
                compose.runOnIdle {
                    if (android.os.Build.VERSION.SDK_INT < 29) return@runOnIdle true
                    android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .filter { it.hasWindowFocus() }.none {
                            androidx.core.view.ViewCompat.getRootWindowInsets(it)
                                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
                        }
                }
            }
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithText("Discard unsaved details?").assertIsDisplayed()
            compose.onNodeWithText("Discard edits").performClick()
            compose.waitUntil(10000) {
                runCatching { compose.onNodeWithTag("cardio-dashboard").assertIsDisplayed(); true }.getOrDefault(false)
            }
            compose.runOnIdle { assertEquals(0, backs) }
            assertEquals("Saved run", repository.activity(uid)!!.title)
            assertEquals("Stored note", repository.activity(uid)!!.notes)
        } catch (failure: Throwable) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                java.io.File(context.filesDir,"dashboard-draft-failure.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                }; bitmap.recycle()
            }
            throw failure
        } finally { repository.delete(uid) }
    }

    @Test fun idleRunShowsRoundStartLikeShiftCampWithoutStatsCard() {
        var command: CardioCommandType? = null
        compose.setContent {
            ThemeProvider("dark") { MaterialTheme {
                Box(Modifier.width(360.dp).height(720.dp)) {
                    CardioMapDashboard("Run", "0.00 km", "Active 0:00 · Pace —", "GPS ready · start when you are ready",
                        onBack = {}, headlineLabel = "RUN · GPS READY", idle = true,
                        map = { _, _ -> Box(Modifier.fillMaxSize()) },
                        actions = { CardioRecordingActions(CardioSport.RUN, CardioStatus.PREPARING, attached = true, fixReady = true,
                            busy = false, hasStarted = false, floating = true, onAction = { command = it }) },
                        options = {}, safeDrawingInsets = WindowInsets(0, 0, 0, 0))
                }
            } }
        }
        compose.onNodeWithText("RUN · GPS READY").assertIsDisplayed()
        val start = compose.onNodeWithContentDescription("Start run").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals("Start control is a circle", (start.right - start.left).value, (start.bottom - start.top).value, 1f)
        assertTrue((start.right - start.left).value >= 72f)
        compose.onNodeWithContentDescription("Start run").performClick()
        compose.runOnIdle { assertEquals(CardioCommandType.START, command) }
    }

    private fun dashboard(width: Int, height: Int) {
        var mounts = 0
        var command: CardioCommandType? = null
        var backs = 0
        val status = mutableStateOf(CardioStatus.RECORDING)
        var observedPadding: PaddingValues? = null
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                ThemeProvider("dark") { MaterialTheme {
                    Box(Modifier.width(width.dp).height(height.dp)) {
                        CardioMapDashboard("Run", "5.24 km", "Active 32:10 · Pace 6:08 /km", "Recording",
                            onBack = { backs++ }, map = { padding, _ ->
                                observedPadding = padding
                                DisposableEffect(Unit) { mounts++; onDispose { mounts-- } }
                                Box(Modifier.fillMaxSize().testTag("dashboard-map"))
                            }, actions = {
                                CardioRecordingActions(CardioSport.RUN, status.value, true, true, false, true,
                                    onAction = { command = it }, floating = true)
                            }, options = { Text("Offline voice coach") },
                            safeDrawingInsets = WindowInsets(left = 16.dp, top = 24.dp, right = 20.dp, bottom = 28.dp))
                    }
                } }
            }
        }
        val dashboardBounds = compose.onNodeWithTag("cardio-dashboard").getUnclippedBoundsInRoot()
        assertEquals("Run this scenario in the matching device orientation", width.toFloat(), (dashboardBounds.right - dashboardBounds.left).value, 1f)
        assertEquals(height.toFloat(), (dashboardBounds.bottom - dashboardBounds.top).value, 1f)
        assertEquals(dashboardBounds, compose.onNodeWithTag("dashboard-map").getUnclippedBoundsInRoot())
        val topChrome = compose.onNodeWithTag("dashboard-top-chrome").getUnclippedBoundsInRoot()
        val bottomChrome = compose.onNodeWithTag("dashboard-bottom-chrome").getUnclippedBoundsInRoot()
        compose.runOnIdle {
            val padding = requireNotNull(observedPadding)
            assertEquals("Camera top includes status inset and chrome exactly once", (topChrome.bottom - topChrome.top).value + 16f, padding.calculateTopPadding().value, 1f)
            assertEquals("Camera bottom includes navigation inset and chrome exactly once", (bottomChrome.bottom - bottomChrome.top).value + 16f, padding.calculateBottomPadding().value, 1f)
            assertEquals(36f, padding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr).value, 1f)
            assertEquals(40f, padding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr).value, 1f)
        }
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        // Owner decision: no credit text over the map; full credits remain one tap away in Map options.
        compose.onAllNodesWithText(com.ironlog.app.ui.components.map.MapProviderConfig.compactAttribution).assertCountEquals(0)
        val stats = compose.onNodeWithTag("dashboard-summary").getUnclippedBoundsInRoot()
        val pause = compose.onNodeWithContentDescription("Pause").assertIsDisplayed().getUnclippedBoundsInRoot()
        if (width > height) {
            assertTrue("Landscape stats must not cover primary actions", stats.right <= pause.left)
        } else {
            // Owner layout: plain-text stats float bottom-left above the primary actions.
            assertTrue("Floating stats must leave most of the map visible, even at 150% text", (stats.bottom - stats.top).value <= height * .4f)
            assertTrue("Phone stats must sit above primary actions", stats.bottom <= pause.top)
        }
        val headline = compose.onNodeWithTag("dashboard-headline").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Headline pill stays compact like ShiftCamp", (headline.right - headline.left).value <= 221f)
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.runOnIdle { assertEquals(CardioCommandType.PAUSE, command); status.value = CardioStatus.PAUSED }
        compose.onNodeWithContentDescription("Resume").assertIsDisplayed()
        compose.onNodeWithText("Finish & save").assertIsDisplayed()
        compose.onNodeWithContentDescription("Map options").performClick()
        compose.onNodeWithText("Map credits").performClick()
        compose.onNodeWithText("OpenStreetMap contributors & license").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, mounts) }
        compose.onNodeWithContentDescription("Resume").assertIsDisplayed()
        compose.onNodeWithContentDescription("Map options").performClick()
        compose.onNodeWithText("Activity details & settings").performClick()
        compose.onNodeWithText("Settings", substring = false).performClick()
        compose.onNodeWithText("Offline voice coach").performScrollTo().assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Resume").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertEquals(1, backs); assertEquals(1, mounts) }
    }
}
