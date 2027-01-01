package com.ironlog.app.ui.screens.body

import com.ironlog.app.util.*
import org.junit.Assert.*
import org.junit.Test

class BodyTrackingCompletionTest {
    @Test fun irregularDatesAreSpacedByTimeAndSameDayChartKeepsTheLatest() {
        val rows = normalizeBodyWeightEntries(listOf(
            RawBodyWeightEntry("first", 80.0, "2026-01-01T10:00:00Z"),
            RawBodyWeightEntry("later", 81.0, "2026-01-01T12:00:00Z"),
            RawBodyWeightEntry("last", 82.0, "2026-01-10T12:00:00Z")))
        assertEquals(listOf("later", "last"), dedupeLatestEntryByDay(rows).map { it.id })
        assertEquals(0.1f, bodyChartTimeFraction(10, 0, 100), 0.0001f)
        assertEquals(0.5f, bodyChartTimeFraction(10, 10, 10), 0.0f)
    }
    @Test fun displayUnitsRoundTripWithoutConvertingBodyFatAndCurrentWeightIsNeutral() {
        assertEquals(40.0, measurementDisplayValue(101.6, "lbs"), 0.00001)
        assertEquals(101.6, measurementCanonicalValue(40.0, "lbs"), 0.00001)
        assertEquals(18.0, measurementDisplayValue(18.0, "lbs", percent = true), 0.0)
        val summary = calculateBodyWeightSummary(emptyList(), emptyList())
        assertNull(summaryCards(summary, "kg").first { it.id == "current" }.raw)
    }
    @org.junit.Test fun `measurement goals reject non finite and invalid percentages`() {
        org.junit.Assert.assertFalse(validMeasurementValue(Double.NaN))
        org.junit.Assert.assertFalse(validMeasurementValue(Double.MAX_VALUE * 2.54))
        org.junit.Assert.assertFalse(validMeasurementValue(-1.0))
        org.junit.Assert.assertFalse(validMeasurementValue(101.0, true))
        org.junit.Assert.assertTrue(validMeasurementValue(100.0, true))
    }
}
