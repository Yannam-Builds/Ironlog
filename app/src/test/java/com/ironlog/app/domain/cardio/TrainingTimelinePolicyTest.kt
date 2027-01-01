package com.ironlog.app.domain.cardio

import com.ironlog.app.ui.screens.cardio.weeklyStrengthText
import com.ironlog.app.data.repository.CardioSavedActivity
import com.ironlog.app.ui.model.HistoryEntry
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TrainingTimelinePolicyTest {
    @Test fun weeklyCardUsesSelectedUnitsAndSingularCount() {
        org.junit.Assert.assertEquals("Strength · 1 session · 661 lb", weeklyStrengthText(1, 300.0, "lbs"))
        org.junit.Assert.assertEquals("Strength · 2 sessions · 300 kg", weeklyStrengthText(2, 300.0, "kg"))
    }

    @Test fun `mixed identities filters local weeks and totals remain separate`() {
        val now = Instant.parse("2026-10-15T12:00:00Z")
        val strength = listOf(HistoryEntry("same", "2026-10-12", duration = 600), HistoryEntry("old", "2026-10-11T19:00:00Z"))
        fun activity(id: String, sport: CardioSport, at: String, meters: Double, ms: Long, status: CardioStatus = CardioStatus.COMPLETED): CardioSavedActivity {
            val clock = CardioClock(Instant.parse(at).toEpochMilli(), 0, 1)
            return CardioSavedActivity(CardioSession(id, sport, status, startedAt = clock), CardioMetrics(meters, ms, ms), emptyList())
        }
        val cardio = listOf(activity("same", CardioSport.RUN, "2026-10-12T10:00:00Z", 1000.0, 300000),
            activity("bike", CardioSport.BIKE, "2026-10-13T10:00:00Z", 10000.0, 900000),
            activity("active", CardioSport.RUN, "2026-10-14T10:00:00Z", 5000.0, 1000000, CardioStatus.RECORDING),
            activity("future", CardioSport.RUN, "2026-10-16T10:00:00Z", 10000.0, 1000000))
        val rows = TrainingTimelinePolicy.activities(strength, cardio, now = now, zone = ZoneId.of("Europe/Warsaw"))
        assertEquals(4, rows.size)
        assertTrue(rows.any { it.key == "strength:same" }); assertTrue(rows.any { it.key == "cardio:same" })
        assertEquals(1, TrainingTimelinePolicy.activities(strength, cardio, TrainingActivityFilter.RUN, now).size)
        val totals = TrainingTimelinePolicy.weekly(strength, cardio, now, ZoneId.of("Europe/Warsaw"))
        assertEquals(1, totals.strengthCount); assertEquals(0.0, totals.strengthVolumeKg, 0.0)
        assertEquals(1000.0, totals.run.distanceMeters, 0.0); assertEquals(10000.0, totals.bike.distanceMeters, 0.0)
        assertEquals(30, totals.combinedActiveMinutes.toInt())
    }
}
