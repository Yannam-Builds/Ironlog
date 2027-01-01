package com.ironlog.app.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.BitmapFactory
import android.location.Location
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.cardio.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Real Compose UI, repository and PNG export. No photo picker, external share or map network required. */
class CardioShareStudioInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun savedActivityOpensStudioFromMapAndDetailsWithoutChangingEvidence() = runBlocking {
        val repository = CardioRepository()
        assumeTrue("Preserve any pre-existing QA recording", repository.active() == null)
        val uid = "studio-${UUID.randomUUID()}"
        val samples = route(uid).map { it.sample }
        try {
            repository.prepare(CardioSport.RUN, samples.first().clock, uid)
            repository.command(CardioCommand(uid, "start", CardioCommandType.START, samples.first().clock))
            samples.forEach { repository.appendSamples(uid, listOf(it), it.clock) }
            repository.finalize(CardioCommand(uid, "finish", CardioCommandType.FINISH, samples.last().clock))
            repository.updateMetadata(uid, "QA share studio", "Synthetic emulator route")
            val beforeActivity = repository.activity(uid)
            val beforePoints = repository.points(uid)
            assertNotNull(beforeActivity)
            assertTrue(beforePoints.count { it.quality == CardioPointQuality.ACCEPTED } > 20)
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                CardioActivityDetailScreen(uid, onBack = {})
            } } }
            compose.waitUntil(30000) { compose.onAllNodesWithTag("cardio-dashboard").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Share card", substring = false).performClick()
            compose.onNodeWithTag("share-studio").assertIsDisplayed()
            compose.onNodeWithTag("share-layer-route").assertExists()
            compose.onNodeWithContentDescription("Close share card").performClick()
            compose.onNodeWithText("Details", substring = false).performClick()
            compose.onNodeWithTag("create-share-card").performScrollTo().performClick()
            compose.onNodeWithTag("share-studio").assertIsDisplayed()
            compose.onNodeWithContentDescription("Close share card").performClick()
            assertEquals(beforeActivity, repository.activity(uid))
            assertEquals(beforePoints, repository.points(uid))
        } finally {
            // This is the only session this test owns. Never clear the QA database.
            repository.delete(uid)
        }
    }

    @Test fun templatesAndVisibilityButtonsChangeActualCanvasLayers() {
        openStudio()
        listOf("route", "stats", "title", "logo").forEach {
            compose.onNodeWithTag("share-layer-$it").assertExists()
        }
        compose.onNodeWithText("Route only", substring = false).performScrollTo().performClick()
        compose.onNodeWithTag("share-layer-route").assertExists()
        listOf("stats", "title", "logo").forEach {
            compose.onNodeWithTag("share-layer-$it").assertDoesNotExist()
        }
        compose.onNodeWithContentDescription("Show Stats").performScrollTo().performClick()
        compose.onNodeWithTag("share-layer-stats").assertExists()
        compose.onNodeWithContentDescription("Hide Stats").performScrollTo().performClick()
        compose.onNodeWithTag("share-layer-stats").assertDoesNotExist()
        compose.onNodeWithText("Top stats", substring = false).performScrollTo().performClick()
        compose.onNodeWithTag("share-layer-stats").assertExists()
        compose.onNodeWithTag("share-layer-title").assertDoesNotExist()
        compose.onNodeWithText("Classic", substring = false).performScrollTo().performClick()
        listOf("route", "stats", "title", "logo").forEach {
            compose.onNodeWithTag("share-layer-$it").assertExists()
        }
    }

    @Test fun endpointsAreHiddenInitiallyAndProjectedGeometryExcludesBoth200MeterZones() {
        val points = route("privacy-fixture")
        openStudio(points)
        compose.onNode(hasText("Route", substring = false) and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        val label = compose.onNodeWithText("Hide start and finish (200 m)", useUnmergedTree = true).performScrollTo()
        label.onParent().onChildren().filter(isToggleable())[0].assertIsOn()
        val full = shareSegments(points, hideEndpoints = false)
        val redacted = shareSegments(points, hideEndpoints = true)
        assertTrue(redacted.isNotEmpty())
        assertTrue(redacted.sumOf { it.size } < full.sumOf { it.size })
        assertFalse(redacted.flatten().contains(full.first().first()))
        assertFalse(redacted.flatten().contains(full.last().last()))
        val endpoints = listOf(points.first().sample, points.last().sample)
        redacted.flatten().forEach { coordinate ->
            endpoints.forEach { endpoint ->
                val meters = FloatArray(1)
                Location.distanceBetween(endpoint.latitude, endpoint.longitude,
                    coordinate.latitude, coordinate.longitude, meters)
                assertTrue("Private-zone point reached the share projection", meters[0] > 200f)
            }
        }
        val projected = projectRoute(redacted, Size(1000f, 1000f), 30f)
        assertEquals(redacted.map { it.size }, projected.map { it.size })
        projected.flatten().forEach {
            assertTrue(it.x.isFinite() && it.y.isFinite())
            assertTrue(it.x in 29.9f..970.1f && it.y in 29.9f..970.1f)
        }
        label.onParent().onChildren().filter(isToggleable())[0].performClick()
        compose.onNodeWithText("The full route can reveal where you live or start.").performScrollTo().assertIsDisplayed()
    }

    @Test fun clearShareProducesTransparentPngAtLeast1080WideInScopedExportCache() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val captured = AtomicReference<Intent?>()
        // Block the system chooser so no destination app opens and no content can be sent.
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                @Suppress("DEPRECATION")
                val send = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (send?.action != Intent.ACTION_SEND || send.type != "image/png") return null
                captured.set(send)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        var ownedFile: File? = null
        instrumentation.addMonitor(monitor)
        try {
            openStudio()
            compose.onNode(hasText("Background", substring = false) and hasClickAction()).performClick()
            compose.onNodeWithText("Clear", substring = false).performScrollTo().performClick()
            compose.onNodeWithText("Clear", substring = false).assertIsSelected()
            compose.onNodeWithTag("share-card-send").performClick()
            compose.waitUntil(15000) { captured.get() != null }
            val send = requireNotNull(captured.get())
            @Suppress("DEPRECATION")
            val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.fileprovider", uri.authority)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
                assertTrue(it.moveToFirst()); it.getString(0)
            }
            assertTrue(name.startsWith("ironlog-card-") && name.endsWith(".png"))
            val exports = File(context.cacheDir, "exports").canonicalFile
            val file = File(exports, name).canonicalFile
            assertEquals(exports, file.parentFile)
            assertTrue("Share must stage a real file under cache/exports", file.isFile)
            ownedFile = file
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertArrayEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10), bytes.copyOfRange(0, 8))
            // PNG IHDR colour type 6 is RGBA, 4 is grayscale+alpha. hasAlpha alone is not enough.
            assertTrue("Exported PNG has no alpha channel", bytes[25].toInt() in setOf(4, 6))
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            try {
                assertTrue("Export is below the promised minimum width", bitmap.width >= 1080)
                assertEquals(16f / 9f, bitmap.height.toFloat() / bitmap.width, .01f)
                assertTrue(bitmap.hasAlpha())
                var transparent = 0
                var visible = 0
                val row = IntArray(bitmap.width)
                for (y in 0 until bitmap.height step 8) {
                    bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                    row.forEach { if (it ushr 24 == 0) transparent++ else visible++ }
                }
                assertTrue("Checkerboard/background was baked into Clear export", transparent > visible / 4)
                assertTrue("Export must contain the actual card, not a blank transparent bitmap", visible > 100)
            } finally { bitmap.recycle() }
        } finally {
            instrumentation.removeMonitor(monitor)
            ownedFile?.delete()
        }
    }

    private fun openStudio(points: List<CardioTrackPoint> = route("studio-source")) {
        val source = ShareCardSource("QA synthetic run", CardioSport.RUN,
            CardioMetrics(1100.0, 400000, 400000), CardioDistanceUnit.KILOMETERS, points, 1700000000000L)
        compose.setContent { ThemeProvider("dark") { MaterialTheme { CardioShareStudio(source, {}) } } }
        compose.onNodeWithTag("share-studio").assertIsDisplayed()
    }

    private fun route(uid: String) = (0..80).map { index ->
        CardioTrackPoint(uid, index.toLong(), 0,
            CardioRouteSample(52.0, 20.0 + index * .0002, 5.0,
                1700000000000L + index * 5000L, 100000L + index * 5000L, 1), CardioPointQuality.ACCEPTED)
    }
}
