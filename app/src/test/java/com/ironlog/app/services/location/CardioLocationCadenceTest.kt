package com.ironlog.app.services.location

import org.junit.Assert.*
import org.junit.Test

class CardioLocationCadenceTest {
    @Test fun liveTrackingRequestsOneSecondFixesWithoutBatching() {
        val config = CardioLocationConfig()
        assertEquals(1000L, config.intervalMs)
        assertEquals(1000L, config.minimumIntervalMs)
        assertEquals("Live tracking must not intentionally hold fixes in batches", 0L, config.maxBatchDelayMs)
    }
}
