package com.ironlog.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.ui.components.map.CardioRouteMap
import com.ironlog.app.ui.components.map.MapCoordinate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

/** Renderer-only synthetic coordinates. Never attaches a recorder or writes user activity data. */
class CardioRouteMapInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun freshnessFollowCameraAndDarkLabelsUseRealMap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.targetContext.packageName.endsWith(".debug"))
        val first = MapCoordinate(52.2297, 21.0122)
        val position = mutableStateOf(first)
        val fresh = mutableStateOf(true)
        val accuracy = mutableStateOf(6.0)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize().padding(12.dp)) {
                    CardioRouteMap(segments = listOf(listOf(first, MapCoordinate(52.2307, 21.0202))),
                        currentPosition = position.value, currentPositionFresh = fresh.value,
                        accuracyMeters = accuracy.value, initiallyFollowPosition = true, dark = true,
                        modifier = Modifier.fillMaxWidth().height(480.dp).testTag("fixture-map"))
                }
            }
        }
        try {
            compose.waitUntil(30_000) {
                compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Map ready"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            val mapView = compose.runOnIdle { requireNotNull(findCardioMapView(compose.activity.window.decorView)) }
            val holder = AtomicReference<MapLibreMap?>()
            compose.runOnUiThread { mapView.getMapAsync { holder.set(it) } }
            compose.waitUntil(10_000) { holder.get() != null }
            val map = requireNotNull(holder.get())
            fun at(point: MapCoordinate): Boolean = compose.runOnIdle {
                map.cameraPosition.target?.let {
                    kotlin.math.abs(it.latitude - point.latitude) < .00001 &&
                        kotlin.math.abs(it.longitude - point.longitude) < .00001
                } == true
            }
            fun featureCount(id: String): Int = compose.runOnIdle {
                map.style?.getSourceAs<GeoJsonSource>(id)?.querySourceFeatures(null)?.size ?: -1
            }
            fun opacity(): Float? = compose.runOnIdle {
                map.style?.getLayerAs<CircleLayer>("ironlog-position-dot")?.circleOpacity?.value
            }
            compose.waitUntil(10_000) { at(first) && featureCount("ironlog-halo") > 0 }
            compose.onNodeWithText("Current location").assertIsDisplayed()
            assertEquals(1f, opacity()!!, .001f)

            // SDK camera movement does not switch Follow off. Unrelated render inputs must not undo it.
            val offset = MapCoordinate(52.2330, 21.0160)
            compose.runOnUiThread {
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(offset.latitude, offset.longitude), 16.0))
                accuracy.value = 12.0
            }
            compose.waitForIdle()
            assertTrue("Accuracy recomposition must not recenter an unchanged fix", at(offset))
            compose.runOnUiThread { accuracy.value = 8.0 }
            compose.waitForIdle()
            assertTrue("Repeated render updates must preserve camera", at(offset))

            val second = MapCoordinate(52.2320, 21.0180)
            compose.runOnUiThread { fresh.value = false; position.value = second }
            compose.onNodeWithText("Last known location · waiting for a fresh GPS fix").assertIsDisplayed()
            compose.waitUntil(10_000) { opacity() == .6f && featureCount("ironlog-halo") == 0 }
            assertTrue("Stale location must not move the camera", at(offset))
            compose.runOnUiThread { fresh.value = true }
            compose.waitUntil(10_000) { at(second) && featureCount("ironlog-halo") > 0 }
            compose.onNodeWithText("Explore").performClick()
            val third = MapCoordinate(52.2310, 21.0150)
            compose.runOnUiThread { position.value = third }
            compose.waitForIdle()
            assertTrue("Explore preserves viewport when a new fix arrives", at(second))
            compose.onNodeWithText("Follow").performClick()
            compose.waitUntil(10_000) { at(third) }

            // Real touch input must also enter Explore, and explicit Follow restores tracking.
            // A fling may start after the drag's first idle callback. Measure the
            // Explore viewport only after native map motion has actually settled.
            val idleSince = AtomicLong(0)
            compose.runOnUiThread {
                map.addOnCameraMoveStartedListener { idleSince.set(0) }
                map.addOnCameraIdleListener { idleSince.set(android.os.SystemClock.elapsedRealtime()) }
            }
            compose.onNodeWithTag("fixture-map").performTouchInput { swipeLeft() }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Follow").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) {
                val since = idleSince.get()
                since > 0 && android.os.SystemClock.elapsedRealtime() - since >= 250
            }
            val gestureTarget = compose.runOnIdle { requireNotNull(map.cameraPosition.target) }
            compose.runOnUiThread { position.value = first }
            compose.waitForIdle()
            assertTrue(at(MapCoordinate(gestureTarget.latitude, gestureTarget.longitude)))
            compose.onNodeWithText("Follow").performClick()
            compose.waitUntil(10_000) { at(first) }

            // Our heading layer has an icon and no text. Retain checks for EVERY provider symbol layer.
            val labels = compose.runOnIdle { requireNotNull(map.style).layers.filterIsInstance<SymbolLayer>()
                .filterNot { it.id == "ironlog-facing-symbol" } }
            assertTrue("Provider must contain symbol layers", labels.isNotEmpty())
            compose.runOnIdle {
                val facing = requireNotNull(map.style?.getLayerAs<SymbolLayer>("ironlog-facing-symbol"))
                assertEquals("map", facing.iconRotationAlignment.value)
                assertTrue("Facing arrow must rotate from its true-north bearing property", facing.iconRotate.isExpression)
                labels.forEach {
                    assertEquals(Color.rgb(232, 240, 246), it.textColorAsInt)
                    assertEquals(Color.rgb(12, 24, 34), it.textHaloColorAsInt)
                    assertEquals(1.5f, requireNotNull(it.textHaloWidth.value), .001f)
                }
            }
            compose.waitUntil(30_000) {
                compose.runOnIdle {
                    map.queryRenderedFeatures(RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat()),
                        *labels.map { it.id }.toTypedArray()).isNotEmpty()
                }
            }
            screenshot("cardio-map-dark-labels-follow.png")
        } catch (failure: Throwable) {
            runCatching { screenshot("cardio-map-follow-failure.png") }
            throw failure
        }
        // The Compose rule destroys the activity and renderer; screenshots remain as owned QA evidence.
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val output = File(instrumentation.targetContext.getExternalFilesDir(null), name)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        try { output.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { bitmap.recycle() }
    }
}

internal fun findCardioMapView(view: View): MapView? {
    if (view is MapView) return view
    if (view is ViewGroup) for (index in 0 until view.childCount) {
        findCardioMapView(view.getChildAt(index))?.let { return it }
    }
    return null
}
