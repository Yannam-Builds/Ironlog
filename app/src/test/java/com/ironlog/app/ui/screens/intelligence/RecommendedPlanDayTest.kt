package com.ironlog.app.ui.screens.intelligence

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.UiPlan
import com.ironlog.app.ui.model.UiPlanDay
import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendedPlanDayTest {
    @Test fun `latest actual instant wins across offset and invalid legacy dates`() {
        val plan = UiPlan("p", "Plan", days = listOf(UiPlanDay("a", "A"), UiPlanDay("b", "B")))
        val history = listOf(
            HistoryEntry("invalid", "zzz", planDayUid = "a"),
            HistoryEntry("earlier", "2026-10-26T01:00:00+02:00", planDayUid = "a"),
            HistoryEntry("latest", "2026-10-26T00:00:00Z", planDayUid = "b"),
        )
        assertEquals("a", recommendedPlanDayId(plan, history))
    }
}
