package com.ironlog.app.ui.components.map

import org.junit.Assert.*
import org.junit.Test

class MapDisplayMotionTest {
    @Test fun positionUsesMeasuredProgressAndNeverExtrapolates() {
        val start = MapCoordinate(52.0, 20.0)
        val end = MapCoordinate(52.002, 20.004)
        assertEquals(start, MapDisplayMotion.position(start, end, -1.0))
        assertEquals(end, MapDisplayMotion.position(start, end, 2.0))
        val middle = MapDisplayMotion.position(start, end, .5)
        assertEquals(52.001, middle.latitude, 1e-9)
        assertEquals(20.002, middle.longitude, 1e-9)
    }
    @Test fun datelineInterpolationDoesNotFlyAcrossTheWorld() {
        val middle = MapDisplayMotion.position(MapCoordinate(0.0, 179.9), MapCoordinate(0.0, -179.9), .5)
        assertEquals(180.0, kotlin.math.abs(middle.longitude), .000001)
    }
    @Test fun compassWrapTakesShortestPathInBothDirections() {
        assertEquals(0.0, MapDisplayMotion.bearing(359.0, 1.0, .5), .000001)
        assertEquals(0.0, MapDisplayMotion.bearing(1.0, 359.0, .5), .000001)
    }
    @Test fun magneticHeadingNeedsFiniteEvidenceAndDeclination() {
        assertEquals(3.0, MapDisplayMotion.trueHeading(358.0, 5.0)!!, .000001)
        assertEquals(355.0, MapDisplayMotion.trueHeading(2.0, -7.0)!!, .000001)
        assertNull(MapDisplayMotion.trueHeading(Double.NaN, 0.0))
        assertNull(MapDisplayMotion.trueHeading(30.0, Double.NaN))
    }
    @Test fun longGapsAndLargeJumpsSnapInsteadOfInventingTravel() {
        assertEquals(0, MapDisplayMotion.durationMs(20000, 10.0))
        assertEquals(0, MapDisplayMotion.durationMs(1000, 500.0))
        assertEquals(0, MapDisplayMotion.durationMs(-1, 10.0))
        assertTrue(MapDisplayMotion.durationMs(1000, 5.0) in 300..1800)
        assertTrue(MapDisplayMotion.durationMs(4000, 5.0) in 300..1800)
    }
}
