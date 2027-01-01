package com.ironlog.app.ui.screens.history

import com.ironlog.app.ui.model.HistoryEntry
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class HistoryComparisonPolicyTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private fun entry(id: String, date: String, name: String = "Push", day: String? = null) =
        HistoryEntry(id = id, date = date, name = name, planDayUid = day)

    @Test fun previousSessionUsesAllHistoryAndSameDayRatherThanAdjacentWorkout() {
        val current = entry("current", "2026-10-01T10:00:00Z", day = "push")
        val previous = entry("previous", "2026-09-27", "Old push name", "push")
        val legs = entry("legs", "2026-09-30", "Legs", "legs")
        assertEquals(previous, previousComparableWorkout(current, listOf(current, legs, previous), zone))
    }

    @Test fun stableDayIdentityPreventsComparingDifferentDaysWithSameName() {
        val current = entry("current", "2026-10-01", day = "a")
        assertNull(previousComparableWorkout(current, listOf(entry("other", "2026-09-30", day = "b")), zone))
    }

    @Test fun legacyNamesNormalizeWhitespaceCaseAndIgnoreInvalidOrLaterDates() {
        val current = entry("current", "2026-10-01", "  PUSH   Day ")
        val valid = entry("valid", "2026-09-29", "push day")
        assertEquals(valid, previousComparableWorkout(current, listOf(
            entry("invalid", "garbage", "push day"), entry("future", "2026-10-02", "push day"),
            entry("other", "2026-09-30", "pull day"), valid), zone))
        assertNull(previousComparableWorkout(current.copy(date = "garbage"), listOf(valid), zone))
    }
}
