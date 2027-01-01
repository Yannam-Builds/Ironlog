package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.ui.components.map.*
import com.ironlog.app.ui.screens.cardio.renderMapCard
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.CircleLayer
import com.ironlog.app.data.repository.SettingsRepository
import java.util.concurrent.atomic.AtomicReference

class CardioMapSnapshotInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun fineTerrainAndGlobalFallbackKeepRoadsRouteAndCamera() = runBlocking {
        val settings = SettingsRepository()
        val old = settings.getString("cardio_map_theme")
        try {
            settings.setCardioMapTheme("AUTO")
            val first = MapCoordinate(52.2297, 21.0122)
            compose.setContent { MaterialTheme {
                CardioRouteMap(listOf(listOf(first, MapCoordinate(52.2307, 21.0202))), dark = true)
            } }
            compose.waitUntil(40000) {
                compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Map ready"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            val holder = AtomicReference<MapLibreMap?>()
            compose.runOnUiThread { requireNotNull(findCardioMapView(compose.activity.window.decorView)).getMapAsync { holder.set(it) } }
            compose.waitUntil(10000) { holder.get() != null }
            compose.runOnUiThread {
                val map = requireNotNull(holder.get())
                val style = requireNotNull(map.style)
                val camera = map.cameraPosition
                // style.json describes the base style, not the sources added after loading.
                val fine = RouteMapLayers.installTerrain(style, true)
                val dem = requireNotNull(style.getSourceAs<org.maplibre.android.style.sources.RasterDemSource>("ironlog-dem"))
                assertEquals(17f, requireNotNull(fine.maxZoom), 0f)
                assertEquals("terrarium", fine.encoding)
                assertTrue(requireNotNull(style.getLayerAs<HillshadeLayer>("ironlog-hillshade")).hillshadeExaggeration.isExpression)
                val fallback = RouteMapLayers.fallbackTerrain(style, true)
                assertEquals(12f, requireNotNull(fallback.maxZoom), 0f)
                assertNotSame(dem, requireNotNull(style.getSourceAs<org.maplibre.android.style.sources.RasterDemSource>("ironlog-dem")))
                assertNotNull(style.getLayer("ironlog-hillshade"))
                assertNotNull(style.getLayer("ironlog-route-line"))
                assertNotNull(style.getSource("ironlog-route"))
                assertEquals(camera, map.cameraPosition)
            }
        } finally {
            if (old == null) settings.removeSetting("cardio_map_theme") else settings.setString("cardio_map_theme", old)
        }
    }

    @Test fun physicalSnapshotPixelsAlignWithKnownRoadGeometryAtDoublePixelRatio() = runBlocking {
        val road = listOf(MapCoordinate(53.775, 20.470), MapCoordinate(53.777, 20.473),
            MapCoordinate(53.776, 20.480), MapCoordinate(53.779, 20.482))
        val geometry = JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry",
            JSONObject().put("type", "LineString").put("coordinates", JSONArray(road.map {
                JSONArray().put(it.longitude).put(it.latitude)
            })))
        // A deterministic synthetic road in the REAL native renderer. No network, fake snapshot or owner GPS.
        val style = JSONObject().put("version", 8).put("sources", JSONObject().put("fixture-road",
            JSONObject().put("type", "geojson").put("data", geometry)))
            .put("layers", JSONArray()
                .put(JSONObject().put("id", "background").put("type", "background")
                    .put("paint", JSONObject().put("background-color", "#112233")))
                .put(JSONObject().put("id", "road").put("type", "line").put("source", "fixture-road")
                    .put("layout", JSONObject().put("line-cap", "round").put("line-join", "round"))
                    .put("paint", JSONObject().put("line-color", "#FFEE00").put("line-width", 14))))
        val card = withContext(Dispatchers.Main) { withTimeout(30000) {
            requireNotNull(renderMapCard(InstrumentationRegistry.getInstrumentation().targetContext,
                listOf(road), 1080, 1920, CardioMapLayer.AUTO, false, Style.Builder().fromJson(style.toString())))
        } }
        try {
            assertEquals(1080, card.bitmap.width)
            assertEquals(1920, card.bitmap.height)
            assertEquals(road.size, card.route.single().size)
            for (point in card.route.single()) {
                var onRoad = false
                for (dy in -4..4) for (dx in -4..4) {
                    val x = point.x.toInt() + dx; val y = point.y.toInt() + dy
                    if (x in 0 until card.bitmap.width && y in 0 until card.bitmap.height) {
                        val pixel = card.bitmap.getPixel(x, y)
                        if (android.graphics.Color.red(pixel) > 220 && android.graphics.Color.green(pixel) > 200 &&
                            android.graphics.Color.blue(pixel) < 40) onRoad = true
                    }
                }
                assertTrue("Projected route missed its native-rendered road at $point", onRoad)
            }
        } finally { card.bitmap.recycle() }
    }

    @Test fun dashboardCompassIsBelowChromeAndHeadingSymbolUsesNativeBearing() {
        val first = MapCoordinate(52.2297, 21.0122)
        compose.setContent { MaterialTheme {
            CardioRouteMap(listOf(listOf(first, MapCoordinate(52.2307, 21.0202))), dark = true,
                dashboard = true, cameraPadding = PaddingValues(top = 120.dp, bottom = 200.dp))
        } }
        compose.waitUntil(40000) {
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Map ready"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        val holder = AtomicReference<MapLibreMap?>()
        compose.runOnUiThread { requireNotNull(findCardioMapView(compose.activity.window.decorView)).getMapAsync { holder.set(it) } }
        compose.waitUntil(10000) { holder.get() != null }
        val map = requireNotNull(holder.get())
        compose.runOnUiThread {
            val pixelsPerDp = compose.activity.resources.displayMetrics.density
            assertTrue("Compass must clear the 120dp top chrome", map.uiSettings.compassMarginTop >= 128 * pixelsPerDp - 1)
            map.moveCamera(CameraUpdateFactory.bearingTo(45.0))
            RouteMapLayers.updateFacing(requireNotNull(map.style), first, 90.0)
            assertEquals(0f, requireNotNull(map.style?.getLayerAs<CircleLayer>("ironlog-position-dot")).circleOpacity.value!!, .001f)
        }
        compose.waitUntil(10000) {
            compose.runOnIdle {
                val feature = map.style?.getSourceAs<GeoJsonSource>("ironlog-facing")?.querySourceFeatures(null)?.firstOrNull()
                feature?.getNumberProperty("bearing")?.toDouble() == 90.0
            }
        }
        compose.runOnUiThread {
            RouteMapLayers.updateFacing(requireNotNull(map.style), first, null)
            assertEquals(1f, requireNotNull(map.style?.getLayerAs<CircleLayer>("ironlog-position-dot")).circleOpacity.value!!, .001f)
        }
        compose.waitUntil(10000) {
            compose.runOnIdle { map.style?.getSourceAs<GeoJsonSource>("ironlog-facing")?.querySourceFeatures(null)?.isEmpty() == true }
        }
    }
}
