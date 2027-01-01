package com.ironlog.app.ui

import com.ironlog.app.ui.components.map.MapCoordinate
import com.ironlog.app.ui.components.map.RouteMapLayers
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RouteMapPrivacyInstrumentedTest {
    @Test fun privatePreviewNeverSerializesFullRouteMarkers() {
        val route = listOf(listOf(MapCoordinate(52.0, 21.0), MapCoordinate(52.1, 21.1)))
        val marker = MapCoordinate(53.0, 22.0)
        val full = RouteMapLayers.prepare(route, true, listOf(marker))
        assertEquals(1, JSONObject(full.start).getJSONArray("features").length())
        assertEquals(1, JSONObject(full.finish).getJSONArray("features").length())
        assertEquals(1, JSONObject(full.splits).getJSONArray("features").length())
        val private = RouteMapLayers.prepare(route, false, listOf(marker))
        assertEquals(0, JSONObject(private.start).getJSONArray("features").length())
        assertEquals(0, JSONObject(private.finish).getJSONArray("features").length())
        assertEquals(0, JSONObject(private.splits).getJSONArray("features").length())
        assertFalse(private.route.contains("53.0"))
        assertTrue(JSONObject(private.route).getJSONArray("features").length() > 0)
    }
}
