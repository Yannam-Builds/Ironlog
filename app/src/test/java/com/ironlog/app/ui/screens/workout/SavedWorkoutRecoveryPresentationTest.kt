package com.ironlog.app.ui.screens.workout

import org.junit.Assert.*
import org.junit.Test

class SavedWorkoutRecoveryPresentationTest {
    @Test fun `resume route resolves stored day rather than empty route argument`() {
        assertEquals("stored-day", restoredWorkoutDayId("", "stored-day"))
        assertEquals("stored-day", restoredWorkoutDayId("different-route", "stored-day"))
        assertEquals("new-day", restoredWorkoutDayId("new-day", null))
        assertEquals("", restoredWorkoutDayId("other-plan", null, true))
    }
    @Test fun `missing plan or missing standalone draft cannot silently hide durable rows`() {
        assertTrue(needsSavedRowsReview("deleted-day", null, 12, 0, false))
        assertTrue(needsSavedRowsReview(null, null, 2, 0, false))
        assertFalse(needsSavedRowsReview(null, null, 2, 2, false))
        assertFalse(needsSavedRowsReview("day", "day", 12, 0, false))
        assertFalse(needsSavedRowsReview("day", null, 12, 0, true))
    }
}
