package com.ironlog.app.ui.screens.plans

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.UiPlanDay
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgramInsightsScopeTest {
    private val days = listOf(UiPlanDay("a", "Push"), UiPlanDay("b", "Push"))
    private val history = listOf(
        HistoryEntry("1", "2026-10-18", name = "Renamed session", planDayUid = "a"),
        HistoryEntry("2", "2026-10-18", name = "Push", planDayUid = "other-plan"),
        HistoryEntry("3", "2026-10-18", name = "Push"),
        HistoryEntry("4", "2026-10-18", planDayUid = "b"),
    )

    @Test fun `scope uses provenance and excludes unrelated or unlinked history`() {
        assertEquals(listOf("1", "4"), programWorkouts(history, days).map { it.id })
    }

    @Test fun `same named days remain distinct and renamed sessions still count`() {
        assertEquals(listOf("Push" to 1, "Push" to 1), computePerDayAdherence(history, days))
    }

    @Test fun `missing program has no attributable sessions`() {
        assertEquals(emptyList<HistoryEntry>(), programWorkouts(history, emptyList()))
    }
}
