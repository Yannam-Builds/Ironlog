package com.ironlog.app.ui.viewmodel

import com.ironlog.app.domain.gamification.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class LedgerLogPresentationTest {
    @Test fun bonusAndWorkoutEventsAreGloballyOrderedAndKeepTheirIdentities() {
        val entries = listOf(
            XpLogEntry("bonus", "old bonus", "", 5, occurredAt = 1000, sourceId = "bonus-a"),
            XpLogEntry("workout", "new proof", "", 50, occurredAt = 3000, sourceId = "workout-b"),
            XpLogEntry("bonus", "unknown date", "", 5, sourceId = "bonus-c"),
            XpLogEntry("workout", "middle proof", "", 40, occurredAt = 2000, sourceId = "workout-d"))
        assertEquals(listOf("workout-b", "workout-d", "bonus-a", "bonus-c"), chronologicalXpLogs(entries).map { it.sourceId })
    }

    @Test fun datesAreFormattedInTheAthletesLocalZoneAndMissingDatesAreExplicit() {
        val epoch = Instant.parse("2026-10-22T00:30:00Z").toEpochMilli()
        assertTrue(ledgerEventDateLabel(epoch, ZoneOffset.ofHours(-4), Locale.US).startsWith("21 Oct 2026"))
        assertEquals("Date unavailable", ledgerEventDateLabel(null, ZoneOffset.UTC, Locale.US))
    }

    @Test fun gradeBrowserUsesTheSameBalanceAndIntegrityGatesAsTheEngine() {
        assertNull(gradeMinimumIntegrity(IronGrade.GRAPHITE))
        assertEquals(0.88, gradeMinimumIntegrity(IronGrade.IRIDIUM)!!, 0.0)
        assertEquals(0.95, gradeMinimumIntegrity(IronGrade.APEX)!!, 0.0)
        assertNull(gradeMinimumBalance(IronGrade.OBSIDIAN))
        for (grade in listOf(IronGrade.IRIDIUM, IronGrade.AETHER, IronGrade.APEX)) assertEquals(300, gradeMinimumBalance(grade))
    }
}
