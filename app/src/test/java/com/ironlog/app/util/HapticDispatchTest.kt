package com.ironlog.app.util

import org.junit.Assert.*
import org.junit.Test

class HapticDispatchTest {
    @Test fun successfulPrimaryNeverAlsoRequestsFallback() {
        var primaryCalls = 0
        var fallbackCalls = 0
        dispatchHapticPulse(true, { primaryCalls++; true }, { fallbackCalls++ })
        assertEquals(1, primaryCalls)
        assertEquals(0, fallbackCalls)
    }

    @Test fun unavailablePrimaryUsesFallbackExactlyOnce() {
        var fallbackCalls = 0
        dispatchHapticPulse(true, { false }, { fallbackCalls++ })
        assertEquals(1, fallbackCalls)
    }

    @Test fun disabledSystemHapticsNeverRequestsEitherPath() {
        var calls = 0
        dispatchHapticPulse(false, { calls++; true }, { calls++ })
        assertEquals(0, calls)
    }

    @Test fun failingPrimaryUsesFallbackExactlyOnce() {
        var fallbackCalls = 0
        dispatchHapticPulse(true, { throw IllegalStateException("unavailable") }, { fallbackCalls++ })
        assertEquals(1, fallbackCalls)
    }
}
