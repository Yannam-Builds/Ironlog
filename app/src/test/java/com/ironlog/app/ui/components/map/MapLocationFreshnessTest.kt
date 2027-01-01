package com.ironlog.app.ui.components.map

import com.ironlog.app.domain.cardio.CardioClock
import org.junit.Assert.*
import org.junit.Test

class MapLocationFreshnessTest {
    private val fix = CardioClock(1_000_000, 100_000, 5)

    @Test fun `current through thirty seconds then last known`() {
        assertTrue(MapLocationFreshness.isCurrent(fix, fix))
        assertTrue(MapLocationFreshness.isCurrent(fix, fix.copy(elapsedRealtimeMs = 130_000)))
        assertFalse(MapLocationFreshness.isCurrent(fix, fix.copy(elapsedRealtimeMs = 130_001)))
    }

    @Test fun `future missing negative or different boot evidence cannot be current`() {
        assertFalse(MapLocationFreshness.isCurrent(null, fix))
        assertFalse(MapLocationFreshness.isCurrent(fix, fix.copy(elapsedRealtimeMs = 99_999)))
        assertFalse(MapLocationFreshness.isCurrent(fix, fix.copy(bootCount = 6)))
        assertFalse(MapLocationFreshness.isCurrent(fix.copy(bootCount = -1), fix.copy(bootCount = -1)))
        assertFalse(MapLocationFreshness.isCurrent(fix.copy(elapsedRealtimeMs = -1), fix))
        assertFalse(MapLocationFreshness.isCurrent(fix, fix.copy(elapsedRealtimeMs = Long.MAX_VALUE)))
    }

    @Test fun `wall clock changes do not renew or expire monotonic evidence`() {
        assertTrue(MapLocationFreshness.isCurrent(fix, fix.copy(timestampEpochMs = Long.MIN_VALUE)))
        assertFalse(MapLocationFreshness.isCurrent(fix, fix.copy(timestampEpochMs = fix.timestampEpochMs,
            elapsedRealtimeMs = fix.elapsedRealtimeMs + 30_001)))
    }
}
