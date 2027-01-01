package com.ironlog.app.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.domain.cardio.CardioClock
import com.ironlog.app.domain.cardio.CardioCommand
import com.ironlog.app.domain.cardio.CardioCommandType
import com.ironlog.app.domain.cardio.CardioRouteSample
import com.ironlog.app.domain.cardio.CardioSport
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.cardio.CardioActivityDetailScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Captures the real route screen and exported card from a synthetic activity on a QA device. */
class CardioShowcaseInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun captureSyntheticCityRun() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".debug"))
        val output = File(requireNotNull(context.getExternalFilesDir(null)), "readme-showcase")
        check(output.isDirectory || output.mkdirs())
        val repository = CardioRepository()
        check(repository.active() == null)
        val uid = "readme-showcase-${UUID.randomUUID()}"
        val boot = 0 // Synthetic previous boot, even on a freshly started emulator.
        val route = syntheticRoute()
        val stepMillis = 8_000L
        val age = route.size * stepMillis
        val wall = System.currentTimeMillis() - age
        val elapsed = 60_000L
        fun clock(index: Int) = CardioClock(wall + index * stepMillis, elapsed + index * stepMillis, boot)
        val capture = AtomicReference<Uri?>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                @Suppress("DEPRECATION")
                val send = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (send?.action != Intent.ACTION_SEND || send.type != "image/png") return null
                @Suppress("DEPRECATION")
                capture.set(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        val keepActivity = InstrumentationRegistry.getArguments().getString("keepShowcaseActivity") == "true"
        var saved = false
        instrumentation.addMonitor(monitor)
        try {
            repository.prepare(CardioSport.RUN, clock(0), uid)
            repository.command(CardioCommand(uid, "start", CardioCommandType.START, clock(0)))
            route.forEachIndexed { index, coordinate ->
                val time = clock(index)
                val sample = CardioRouteSample(coordinate.first, coordinate.second, 5.0,
                    time.timestampEpochMs, time.elapsedRealtimeMs, boot)
                repository.appendSamples(uid, listOf(sample), time)
            }
            repository.finalize(CardioCommand(uid, "finish", CardioCommandType.FINISH, clock(route.lastIndex)))
            repository.updateMetadata(uid, "Athlete · Central Park demo", "Synthetic GPS samples for the IronLog README.")
            assertTrue(requireNotNull(repository.activity(uid)).metrics.distanceMeters > 2_000)
            if (keepActivity) {
                saved = true
                return@runBlocking
            }
            compose.setContent {
                ThemeProvider("midnight_blue") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        CardioActivityDetailScreen(uid, onBack = {})
                    }
                }
            }
            compose.waitUntil(35_000) {
                compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Map ready"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            // The style readiness signal precedes some individual vector tile fetches.
            Thread.sleep(2200)
            screenshot(instrumentation, File(output, "cardio-map.png"))
            compose.onNodeWithText("Share card", substring = false).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("share-layer-route").fetchSemanticsNodes().isNotEmpty() }
            screenshot(instrumentation, File(output, "cardio-studio.png"))
            compose.onNodeWithTag("share-card-send").performClick()
            compose.waitUntil(15_000) { capture.get() != null }
            val uri = requireNotNull(capture.get())
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                File(output, "cardio-card.png").outputStream().use { input.copyTo(it) }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            if (!saved) repository.delete(uid)
        }
        Unit
    }

    private fun screenshot(instrumentation: Instrumentation, file: File) {
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun syntheticRoute(): List<Pair<Double, Double>> {
        val turns = listOf(
            40.7695 to -73.9775, 40.7706 to -73.9777, 40.7741 to -73.9748,
            40.7773 to -73.9734, 40.7810 to -73.9707, 40.7830 to -73.9675,
            40.7825 to -73.9649, 40.7788 to -73.9659, 40.7759 to -73.9683,
            40.7724 to -73.9698, 40.7687 to -73.9727, 40.7682 to -73.9752,
            40.7697 to -73.9767,
        )
        return turns.zipWithNext().flatMap { (start, finish) ->
            (0 until 14).map { index ->
                val fraction = index / 14.0
                (start.first + (finish.first - start.first) * fraction) to
                    (start.second + (finish.second - start.second) * fraction)
            }
        } + turns.last()
    }
}
