package com.ironlog.app.ui.screens.cardio

import com.ironlog.app.domain.cardio.CardioDistanceUnit
import org.junit.Assert.*
import org.junit.Test

class IndoorCardioInputTest {
    @Test fun `machine input preserves optional evidence and selected units`() {
        val manual = parseIndoorCardioInput("30.5", "", CardioDistanceUnit.MILES)
        assertEquals(1830000L, manual.durationMs)
        assertNull(manual.distanceMeters)
        assertEquals(3218.688, parseIndoorCardioInput("10", "2", CardioDistanceUnit.MILES).distanceMeters!!, 0.00001)
        assertEquals(2000.0, parseIndoorCardioInput("10", "2", CardioDistanceUnit.KILOMETERS).distanceMeters!!, 0.0)
    }
    @Test fun `invalid machine input cannot create a zero or fabricated activity`() {
        for (duration in listOf("", "0", "-5", "NaN", "Infinity", "1441", "0.00000001"))
            assertTrue(runCatching { parseIndoorCardioInput(duration, "", CardioDistanceUnit.KILOMETERS) }.isFailure)
        for (distance in listOf("0", "-1", "NaN", "Infinity", "bad"))
            assertTrue(runCatching { parseIndoorCardioInput("20", distance, CardioDistanceUnit.KILOMETERS) }.isFailure)
    }
    @Test fun `failed save retry keeps clock unless corrected duration needs new completed interval`() {
        val now = 10_000_000L
        val firstDuration = 600_000L
        val firstStart = indoorSubmissionStart(null, null, firstDuration, now)
        assertEquals(now - firstDuration, firstStart)
        // Same request can retry after a delay with the same UID and immutable start.
        assertEquals(firstStart, indoorSubmissionStart(firstStart, firstDuration, firstDuration, now + 5000))
        // Increasing duration after a failed save must not turn its finish into a future timestamp.
        val longerDuration = 1_200_000L
        val longerStart = indoorSubmissionStart(firstStart, firstDuration, longerDuration, now + 5000)
        assertEquals(now + 5000, longerStart + longerDuration)
        assertEquals(longerStart, indoorSubmissionStart(longerStart, longerDuration, longerDuration, now + 10000))
        val shorterDuration = 300_000L
        assertEquals(now + 10000 - shorterDuration,
            indoorSubmissionStart(longerStart, longerDuration, shorterDuration, now + 10000))
    }
}
