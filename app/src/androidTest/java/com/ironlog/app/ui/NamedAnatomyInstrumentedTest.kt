package com.ironlog.app.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.body.*
import com.ironlog.app.ui.screens.recovery.RecoveryBodyMap
import com.ironlog.app.ui.screens.recovery.RecoveryHeatmapCard
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class NamedAnatomyInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun atlasOverviewHasIndependentMuscleHeadsAndTapsSelectPaintedSurface() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val data = requireNotNull(loadBodyMapDataset(context))
        assertEquals(50, data.muscles.size)
        val sides = (data.front.pieces + data.back.pieces).filter { it.muscle != null }
            .groupBy { it.muscle!!.id }.mapValues { (_, parts) -> parts.map { it.side }.toSet() }
        assertEquals(data.muscles.keys, sides.keys)
        assertTrue(sides.values.all { it == setOf("left", "right") })
        fun front(x: Float, y: Float) = hitTestBodyPiece(data.front.pieces, x, y)?.muscle?.id
        assertEquals("upperChest", front(331f, 184f))
        assertEquals("midChest", front(292f, 215f))
        assertEquals("lowerChest", front(302f, 251f))
        assertEquals("bicepsLong", front(410f, 271f))
        assertEquals("bicepsShort", front(383f, 257f))
        assertEquals("serratus", front(334f, 277f))
        assertNull(front(264f, 60f))
        assertEquals("lats", hitTestBodyPiece(data.back.pieces, 312f, 320f)?.muscle?.id)
        fun rect(region: String, bounds: Rect) = BodyPathPiece(region, Path().apply { addRect(bounds) })
        val smallerUnder = rect("biceps", Rect(0f, 0f, 20f, 20f))
        val largerOver = rect("triceps", Rect(5f, 5f, 100f, 100f))
        assertEquals("triceps", hitTestBodyPiece(listOf(smallerUnder, largerOver), 10f, 10f)?.region)
        assertEquals("biceps", hitTestBodyPiece(listOf(largerOver, smallerUnder), 10f, 10f)?.region)
        assertNull(hitTestBodyPiece(listOf(smallerUnder), 50f, 50f))
        compose.setContent { ThemeProvider("dark") { MaterialTheme {
            Row(Modifier.fillMaxWidth().height(500.dp).background(useTheme().bg)) {
                BodyHalfCanvas(data.front.pieces, data.front.viewBox, emptyMap(), Modifier.weight(1f).fillMaxHeight())
                BodyHalfCanvas(data.back.pieces, data.back.viewBox, emptyMap(), Modifier.weight(1f).fillMaxHeight())
            }
        } } }
        compose.waitForIdle()
        screenshot("anatomy-overview-no-insets.png")
    }

    @Test fun isolatedHeadViewsSwitchAndUnsupportedLegScoresStayUnknown() {
        compose.setContent { ThemeProvider("dark") { MaterialTheme {
            Column(Modifier.fillMaxSize().background(useTheme().bg).verticalScroll(rememberScrollState()).padding(16.dp)) {
                NamedMuscleAnatomy("quads", mapOf("quads" to 0.3))
            }
        } } }
        compose.waitUntil(15000) { compose.onAllNodesWithText("Anatomy detail").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Vastus intermedius").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Vastus intermedius, bilateral anterior projection with neutral source-aligned skin and region context. Deep structures shown through surrounding anatomy.").performScrollTo().assertIsDisplayed()
        screenshot("anatomy-deep-quad-front.png")
        compose.onNodeWithText("Back view").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Vastus intermedius, bilateral posterior projection with neutral source-aligned skin and region context. Deep structures shown through surrounding anatomy.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("No independent workload estimate for this structure. The group estimate above is not assigned to its individual heads.")
            .performScrollTo().assertIsDisplayed()
        screenshot("anatomy-deep-quad-back.png")
    }

    private val readiness = BODY_REGIONS.associate { it.key to when (it.key) {
        "upperChest", "midChest", "lowerChest" -> .72
        "frontDelts", "tricepsLong", "tricepsMedial", "tricepsLateral" -> .48
        else -> .95
    } }

    @Test fun compactHomeRendersBothAtlasProjectionsAndExpands() {
        val data = loadBodyMapDataset(InstrumentationRegistry.getInstrumentation().targetContext)
        assertNotNull(data)
        var expanded = false
        compose.setContent { ThemeProvider("periwinkle:grey") { MaterialTheme {
            Column(Modifier.fillMaxSize().background(useTheme().bg).safeDrawingPadding().padding(14.dp)) {
                RecoveryHeatmapCard(mapOf("Push" to .72, "Legs" to .95), readiness,
                    onTapExpand = { expanded = true }, onOpenVolumeAnalytics = {})
            }
        } } }
        compose.waitForIdle()
        compose.onNodeWithText("Front", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Back", useUnmergedTree = true).assertIsDisplayed()
        captureScreen("atlas-home")
        val crop = compose.onNodeWithText("Muscle recovery").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "atlas-pair.png")
            .outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        crop.recycle()
        compose.onNodeWithText("Recovery").performClick()
        compose.onNodeWithText("No data", useUnmergedTree = true).assertIsDisplayed()
        captureScreen("atlas-heat")
        compose.onNodeWithText("Muscle recovery").performClick()
        compose.runOnIdle { assertTrue(expanded) }
    }

    @Test fun recoveryPagerUsesSameFitForDrawingAndTapping() {
        val data = requireNotNull(loadBodyMapDataset(InstrumentationRegistry.getInstrumentation().targetContext))
        var selected: String? = null
        var openedBack = false
        compose.setContent { ThemeProvider("periwinkle:grey") { MaterialTheme {
            Column(Modifier.fillMaxSize().background(useTheme().card).safeDrawingPadding().padding(12.dp)) {
                RecoveryBodyMap(readiness, data, { selected = it.id }, { openedBack = it }, false, {}, setOf("sideDelts"))
            }
        } } }
        fun tap(name: String, x: Float, y: Float) {
            compose.onNodeWithContentDescription(name).performTouchInput {
                val t = computeBodyTransform(width.toFloat(), height.toFloat(), ATLAS_VIEWBOX,
                    verticalAnchor = VerticalAnchor.CENTER)
                click(Offset(t.offsetX + x * t.scale, t.offsetY + y * t.scale))
            }
        }
        tap("Front muscle map", 331f, 184f)
        compose.runOnIdle { assertEquals("upperChest", selected) }
        compose.onNodeWithText("Back").performClick()
        compose.waitForIdle()
        captureScreen("atlas-back")
        tap("Back muscle map", 312f, 320f)
        compose.runOnIdle { assertEquals("lats", selected) }
        compose.onNodeWithText("3D").performClick()
        compose.runOnIdle { assertTrue(openedBack) }
    }

    @Test fun native3DSelectionZoomAndReturnTo2D() {
        val data = requireNotNull(loadBodyMapDataset(InstrumentationRegistry.getInstrumentation().targetContext))
        var closed = false
        var details = ""
        compose.setContent { ThemeProvider("periwinkle:grey") { MaterialTheme {
            AtlasViewer(data, readiness, setOf("sideDelts"), false, null, false, { details = it.id }, { closed = true })
        } } }
        fun waitForGl() {
            compose.waitUntil(15000) { compose.onAllNodesWithTag("atlas-3d").fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
        }
        waitForGl()
        captureScreen("atlas-orbit")
        // Material's 40 dp icon button has a 48 dp touch surface. Test that surface.
        val targets = listOf("Rotate left", "Rotate right", "Zoom out", "Fit whole body", "Zoom in").map { label ->
            compose.onNodeWithContentDescription(label).assertIsDisplayed()
                .assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
                .getUnclippedBoundsInRoot().let { (it.left + it.right) / 2f }
        }
        targets.sorted().zipWithNext { a, b ->
            assertTrue("Overlapping map controls: $a and $b", b - a >= 47.5.dp)
        }
        val model = compose.onNodeWithTag("atlas-3d")
        model.performTouchInput {
            val scale = minOf(width / 528f, height / 1040f)
            click(center + Offset(28f, -297f) * scale)
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Mid chest").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Recovery details").performClick()
        compose.runOnIdle { assertEquals("midChest", details) }
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.onNodeWithContentDescription("Rotate right").performClick()
        captureScreen("atlas-rotated")
        compose.onNodeWithContentDescription("Fit whole body").performClick()
        compose.onNodeWithText("Front").performClick()
        compose.onNodeWithTag("atlas-3d").assertDoesNotExist()
        compose.onNodeWithText("Mid chest").assertIsDisplayed()
        captureScreen("atlas-front-after-orbit")
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Explore muscles").assertIsDisplayed()
        compose.onNodeWithText("3D").performClick()
        waitForGl()
        captureScreen("atlas-3d-back")
        model.performTouchInput {
            val scale = minOf(width / 528f, height / 1040f)
            click(center + Offset(48f, -192f) * scale)
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Lats").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithTag("atlas-3d").assertDoesNotExist()
        compose.onNodeWithText("Lats").assertIsDisplayed()
        compose.onNodeWithText("3D").performClick()
        waitForGl()
        compose.onNodeWithText("Lats").assertIsDisplayed()
        captureScreen("atlas-lats-return")
        compose.onNodeWithContentDescription("Close muscle map").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun fullRecoveryScreenOpensSelectedRegionAndReturnsFrom3D() {
        compose.setContent { ThemeProvider("periwinkle:grey") { MaterialTheme {
            com.ironlog.app.ui.screens.recovery.RecoveryMapScreen()
        } } }
        compose.waitUntil(15000) { compose.onAllNodesWithContentDescription("Front muscle map").fetchSemanticsNodes().isNotEmpty() }
        val front = compose.onNodeWithContentDescription("Front muscle map")
        // The map also has a horizontal pager. Scroll the outer list, not the nearest pager.
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(2)
        captureScreen("atlas-screen")
        compose.onNodeWithText("Anatomy").assertIsSelected()
        front.performTouchInput {
            val t = computeBodyTransform(width.toFloat(), height.toFloat(), ATLAS_VIEWBOX,
                verticalAnchor = VerticalAnchor.CENTER)
            click(Offset(t.offsetX + 318f * t.scale, t.offsetY + 543f * t.scale))
        }
        captureScreen("atlas-sheet")
        compose.onNodeWithText("Showing the group estimate for Quads.").assertExists()
        compose.onNodeWithText("View in 3D").performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithTag("atlas-3d").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Rectus femoris").assertIsDisplayed()
        val model = compose.onNodeWithTag("atlas-3d")
        captureScreen("atlas-from-sheet")
        model.performTouchInput {
            down(0, center - Offset(50f, 0f))
            down(1, center + Offset(50f, 0f))
            for (step in 1..8) {
                val delta = Offset(50f + step * 6f, 0f)
                updatePointerTo(0, center - delta)
                updatePointerTo(1, center + delta)
                move()
            }
            up(1)
            up(0)
        }
        compose.onNodeWithContentDescription("Zoom out").assertIsEnabled()
        compose.onNodeWithContentDescription("Fit whole body").performClick()
        compose.onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        model.performTouchInput { swipeLeft() }
        captureScreen("atlas-swiped")
        compose.onNodeWithContentDescription("Recovery details").performClick()
        compose.onNodeWithText("Showing the group estimate for Quads.").assertExists()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close muscle map").performClick()
        compose.onAllNodesWithTag("atlas-3d").assertCountEquals(0)
        front.assertIsDisplayed()
        compose.onNodeWithText("3D").performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithTag("atlas-3d").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Explore muscles").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onAllNodesWithTag("atlas-3d").assertCountEquals(0)
        front.assertIsDisplayed()
    }

    private fun captureScreen(name: String) {
        // SurfaceView content is absent from Compose's own layer. Capture the window composite.
        compose.waitForIdle()
        android.os.SystemClock.sleep(450)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), name)
        compose.onRoot().captureToImage().asAndroidBitmap().let { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        }
    }
}
