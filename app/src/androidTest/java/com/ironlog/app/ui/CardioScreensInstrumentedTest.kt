package com.ironlog.app.ui

import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.toMaterialColorScheme
import com.ironlog.app.ui.screens.cardio.CardioActivityDetailScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.style.sources.GeoJsonSource
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Synthetic route fixture in the isolated QA package; this is not an outdoor GPS test. */
class CardioScreensInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun savedRouteMapSplitsAndLargeTextRemainUsable() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".debug"))
        val repository = CardioRepository()
        val uid = "cardio-visual-${UUID.randomUUID()}"
        // Simulate a completed activity on a previous boot, independent of emulator uptime.
        val boot = 0
        val monotonic = 60_000L
        val wall = System.currentTimeMillis() - 420_000L
        fun clock(index: Int) = CardioClock(wall + index * 5000, monotonic + index * 5000, boot)
        repository.prepare(CardioSport.RUN, clock(0), uid)
        repository.command(CardioCommand(uid, "start", CardioCommandType.START, clock(0)))
        try {
            for (index in 0..72) {
                val time = clock(index)
                repository.appendSamples(uid, listOf(CardioRouteSample(52.2297, 21.0122 + index * .0004, 5.0,
                    time.timestampEpochMs, time.elapsedRealtimeMs, boot)), time)
            }
            repository.finalize(CardioCommand(uid, "finish", CardioCommandType.FINISH, clock(72)))
            val completed = requireNotNull(repository.activity(uid))
            assertTrue(completed.splits.any { it.complete })
            assertTrue(completed.mileSplits.any { it.complete })
            repository.updateMetadata(uid, "Athlete · simulated run", "Synthetic route used for visual verification.")
            val large = mutableStateOf(false)
            compose.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, if (large.value) 2f else 1f)) {
                    ThemeProvider("dark") {
                        MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) { CardioActivityDetailScreen(uid, {}) }
                    }
                }
            }
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("Activity route map").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(30000) { compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Map ready")).fetchSemanticsNodes().isNotEmpty() }
            val actualMap = AtomicReference<MapLibreMap?>()
            compose.runOnUiThread {
                requireNotNull(findCardioMapView(compose.activity.window.decorView)).getMapAsync { actualMap.set(it) }
            }
            compose.waitUntil(10_000) { actualMap.get() != null }
            compose.waitUntil(10_000) {
                compose.runOnIdle {
                    actualMap.get()?.style?.getSourceAs<GeoJsonSource>("ironlog-splits")
                        ?.querySourceFeatures(null)?.isNotEmpty() == true
                }
            }
            screenshot("cardio-dashboard-map.png")
            // Saved outdoor activities now open the full map; all existing details remain reachable.
            compose.onNodeWithText("Details").performClick()
            compose.onNodeWithText("Splits").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Share activity").performScrollTo().performClick()
            compose.onNodeWithText("Summary only · no route").assertIsDisplayed()
            compose.waitUntil(30000) { compose.onAllNodesWithText("Hidden-endpoint preview · only this route is included").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Route with hidden endpoints").performScrollTo().assertIsEnabled()
            screenshot("cardio-private-route-preview.png")
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Athlete · simulated run").performScrollTo().assertIsDisplayed()
            Thread.sleep(2000)
            screenshot("cardio-detail-map.png")
            compose.runOnUiThread { large.value = true }
            compose.onNodeWithText("Share activity").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Athlete · simulated run").performScrollTo().assertIsDisplayed()
            screenshot("cardio-detail-large-font.png")
            assertTrue(repository.activity(uid)!!.metrics.distanceMeters > 1_000)
        } catch (failure: Throwable) {
            runCatching { screenshot("cardio-failure-$uid.png") }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            runCatching {
                val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
                val trees = roots.indices.joinToString("\n\n") { index ->
                    runCatching { compose.onAllNodes(isRoot(), useUnmergedTree = true)[index].printToString() }
                        .getOrElse { "Root $index diagnostics failed: $it" }
                }
                File(context.getExternalFilesDir(null), "cardio-failure-$uid.txt")
                    .writeText(failure.stackTraceToString() + "\n\n" + trees)
            }
            throw failure
        } finally { repository.delete(uid) }
    }

    @Test fun shortActivityCannotShareEmptyHiddenRoute() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".debug"))
        val repository = CardioRepository()
        val uid = "cardio-private-${UUID.randomUUID()}"
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val wall = System.currentTimeMillis() - 30000
        val elapsed = SystemClock.elapsedRealtime() - 30000
        fun clock(index: Int) = CardioClock(wall + index * 5000, elapsed + index * 5000, boot)
        repository.prepare(CardioSport.RUN, clock(0), uid)
        repository.command(CardioCommand(uid, "start", CardioCommandType.START, clock(0)))
        try {
            for (index in 0..3) repository.appendSamples(uid, listOf(CardioRouteSample(52.2297, 21.0122 + index * .0001,
                5.0, clock(index).timestampEpochMs, clock(index).elapsedRealtimeMs, boot)), clock(index))
            repository.finalize(CardioCommand(uid, "finish", CardioCommandType.FINISH, clock(3)))
            compose.setContent { ThemeProvider("dark") {
                MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) { CardioActivityDetailScreen(uid, {}) }
            } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("Details").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Details").performClick()
            compose.waitUntil(30000) { compose.onAllNodesWithText("Share activity").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Share activity").performScrollTo().performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("No shareable route remains after hiding the endpoints. Share a summary without a route instead.").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Route with hidden endpoints").assertIsNotEnabled()
            compose.onNodeWithText("Summary only · no route").assertIsEnabled()
            Unit
        } catch (failure: Throwable) {
            runCatching { screenshot("cardio-failure-$uid.png") }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            runCatching {
                val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
                val trees = roots.indices.joinToString("\n\n") { index ->
                    runCatching { compose.onAllNodes(isRoot(), useUnmergedTree = true)[index].printToString() }
                        .getOrElse { "Root $index diagnostics failed: $it" }
                }
                File(context.getExternalFilesDir(null), "cardio-failure-$uid.txt")
                    .writeText(failure.stackTraceToString() + "\n\n" + trees)
            }
            throw failure
        } finally { repository.delete(uid) }
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), name)
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        }
    }
}
