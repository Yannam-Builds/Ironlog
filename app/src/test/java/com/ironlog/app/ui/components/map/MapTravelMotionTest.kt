package com.ironlog.app.ui.components.map

import com.ironlog.app.domain.cardio.CardioRouteSample
import org.junit.Assert.*
import org.junit.Test

class MapTravelMotionTest {
    private fun fix(index: Int, longitude: Double = 20.0 + index * .000045, speed: Double? = 2.0,
        accuracy: Double = 5.0, boot: Int = 1) = CardioRouteSample(52.0, longitude, accuracy,
        1700000000000L + index * 1000, 100000L + index * 1000, boot, speedMetersPerSecond = speed, bearingDegrees = 90.0)

    @Test fun stationaryDriftNeverEnablesArrow() {
        val motion = MapTravelMotion()
        for (i in 0..15) {
            val state = motion.observe(fix(i, 20.0 + (i % 3) * .0001, speed = .1))
            assertFalse(state.moving)
            assertNull(state.bearing)
        }
    }
    @Test fun repeatedSensorFramesCannotTurnOneGpsFixIntoMovement() {
        val motion = MapTravelMotion()
        val sample = fix(0)
        repeat(100) { assertFalse(motion.observe(sample).moving) }
    }
    @Test fun movementShowsArrowAndStopReturnsToDotWithHysteresis() {
        val motion = MapTravelMotion()
        motion.observe(fix(0)); motion.observe(fix(1))
        val moving = motion.observe(fix(2))
        assertTrue(moving.moving)
        assertEquals(90.0, moving.bearing!!, 1e-6)
        assertTrue(motion.observe(fix(3, longitude = fix(2).longitude, speed = .0)).moving)
        val stopped = motion.observe(fix(4, longitude = fix(2).longitude, speed = .0))
        assertFalse(stopped.moving)
        assertNull(stopped.bearing)
    }
    @Test fun inaccurateStaleAndForeignBootEvidenceCannotKeepArrow() {
        val motion = MapTravelMotion()
        for(i in 0..3) motion.observe(fix(i))
        assertFalse(motion.observe(fix(4, accuracy = 100.0)).moving)
        assertFalse(motion.observe(fix(20)).moving)
        assertFalse(motion.observe(fix(21, boot = 2)).moving)
        assertFalse(motion.observe(fix(22, boot = 2), fresh = false).moving)
    }
    @Test fun coherentDisplacementCanProvideCourseWithoutReportedSpeed() {
        val motion = MapTravelMotion()
        var state = MapTravelState()
        for(i in 0..5) state = motion.observe(fix(i, speed = null, accuracy = 3.0).copy(bearingDegrees = null))
        assertTrue(state.moving)
        assertEquals(90.0, state.bearing!!, .1)
    }
    @Test fun gyroCorrectionIsBoundedAroundAuthoritativeGpsCourse() {
        assertEquals(91.0, MapTravelMotion.fusedBearing(90.0, 359.0, 4.0), 1e-6)
        assertEquals(98.0, MapTravelMotion.fusedBearing(90.0, 0.0, 90.0), 1e-6)
        assertEquals(90.0, MapTravelMotion.fusedBearing(90.0, null, null), 1e-6)
    }
    @Test fun oldDisplacementCannotKeepArrowAfterStoppingWithoutSpeed() {
        val motion = MapTravelMotion()
        for(i in 0..5) motion.observe(fix(i, speed = null, accuracy = 3.0))
        assertTrue(motion.observe(fix(6, speed = null, accuracy = 3.0)).moving)
        val position = fix(6).longitude
        motion.observe(fix(7, longitude = position, speed = null, accuracy = 3.0))
        assertFalse(motion.observe(fix(8, longitude = position, speed = null, accuracy = 3.0)).moving)
    }
    @Test fun staleReportedSpeedWithoutNewDisplacementCannotKeepArrow() {
        val motion = MapTravelMotion()
        for(i in 0..3) motion.observe(fix(i))
        val position = fix(3).longitude
        motion.observe(fix(4, longitude = position))
        assertFalse(motion.observe(fix(5, longitude = position)).moving)
    }
}
