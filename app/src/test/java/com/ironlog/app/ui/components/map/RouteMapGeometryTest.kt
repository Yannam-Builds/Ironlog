package com.ironlog.app.ui.components.map

import org.junit.Assert.*
import org.junit.Test

class RouteMapGeometryTest {
    @Test fun `pause gaps and invalid coordinates never connect separate route pieces`() {
        val first = listOf(MapCoordinate(52.0, 21.0), MapCoordinate(52.001, 21.001))
        val second = listOf(MapCoordinate(52.02, 21.02), MapCoordinate(52.021, 21.021))
        assertEquals(listOf(first, second), RouteMapGeometry.renderSegments(listOf(first, second)))
        val invalid = MapCoordinate(Double.NaN, 21.0)
        assertEquals(listOf(first, second), RouteMapGeometry.renderSegments(listOf(first + invalid + second)))
    }

    @Test fun `date line crossing is rendered at each edge without a world spanning line`() {
        val segments = RouteMapGeometry.renderSegments(listOf(listOf(MapCoordinate(10.0, 179.8), MapCoordinate(10.2, -179.8))))
        assertEquals(2, segments.size)
        assertEquals(MapCoordinate(10.1, 180.0).latitude, segments[0].last().latitude, 0.000001)
        assertEquals(180.0, segments[0].last().longitude, 0.0)
        assertEquals(-180.0, segments[1].first().longitude, 0.0)
        assertTrue(segments.all { line -> line.zipWithNext().all { (a, b) -> kotlin.math.abs(a.longitude - b.longitude) <= 180.0 } })
    }

    @Test fun `camera uses shortest longitude envelope across date line`() {
        val bounds = RouteMapGeometry.bounds(listOf(MapCoordinate(10.0, 179.8), MapCoordinate(10.2, -179.8)))!!
        assertEquals(0.4, bounds.east - bounds.west, 0.000001)
        assertEquals(10.2, bounds.north, 0.0)
        assertEquals(10.0, bounds.south, 0.0)
        assertEquals(180.0, (bounds.east + bounds.west) / 2, 0.000001)
    }

    @Test fun `equivalent date line coordinates do not create nonfinite boundary points`() {
        for (edge in listOf(180.0, -180.0)) {
            val rendered = RouteMapGeometry.renderSegments(listOf(listOf(MapCoordinate(10.0, edge), MapCoordinate(11.0, -edge))))
            assertEquals(1, rendered.size)
            assertTrue(rendered.flatten().all { it.valid })
            assertEquals(edge, rendered.single().last().longitude, 0.0)
            assertEquals(11.0, rendered.single().last().latitude, 0.0)
        }
    }

    @Test fun `empty and invalid route has no camera target while single point remains usable`() {
        assertNull(RouteMapGeometry.bounds(emptyList()))
        assertNull(RouteMapGeometry.bounds(listOf(MapCoordinate(91.0, 0.0))))
        val point = MapCoordinate(52.0, 21.0)
        val bounds = RouteMapGeometry.bounds(listOf(point))!!
        assertEquals(bounds.east, bounds.west, 0.0)
        assertEquals(52.0, bounds.north, 0.0)
    }

    @Test fun `accuracy halo is finite closed and absent without usable accuracy`() {
        val ring = RouteMapGeometry.accuracyRing(MapCoordinate(52.0, 21.0), 25.0)
        assertEquals(49, ring.size)
        assertEquals(ring.first(), ring.last())
        assertTrue(ring.all { it.valid })
        assertTrue(RouteMapGeometry.accuracyRing(MapCoordinate(52.0, 21.0), Double.NaN).isEmpty())
        assertTrue(RouteMapGeometry.accuracyRing(MapCoordinate(52.0, 21.0), -1.0).isEmpty())
    }
    @Test fun `fit bounds guarantee 250 meters at ordinary and high latitudes`() {
        for (latitude in listOf(0.0, 52.0, 84.9, 90.0, -90.0)) {
            val bounds = RouteMapGeometry.fitBounds(listOf(MapCoordinate(latitude, 179.9999)))!!
            assertTrue(bounds.north <= 85.05112878)
            assertTrue(bounds.south >= -85.05112878)
            assertTrue((bounds.north - bounds.south) * 111195 >= 249.99)
            val center = (bounds.north + bounds.south) / 2
            assertTrue((bounds.east - bounds.west) * 111195 * kotlin.math.cos(Math.toRadians(center)) >= 249.99)
            assertTrue(bounds.east - bounds.west < 1)
        }
    }

    @Test fun `tiny dateline route remains compact and centered when padded`() {
        val bounds = RouteMapGeometry.fitBounds(listOf(MapCoordinate(52.0, 179.9999), MapCoordinate(52.0, -179.9999)))!!
        assertEquals(180.0, (bounds.west + bounds.east) / 2, 0.000001)
        assertTrue(bounds.east - bounds.west < 0.01)
        assertNull(RouteMapGeometry.fitBounds(emptyList()))
    }
}
