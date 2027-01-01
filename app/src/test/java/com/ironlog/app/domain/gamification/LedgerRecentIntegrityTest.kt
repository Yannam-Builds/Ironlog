package com.ironlog.app.domain.gamification

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class LedgerRecentIntegrityTest {
    private val now = Instant.parse("2026-10-22T12:00:00Z")
    private val engine = IronLedgerEngine(ZoneOffset.UTC, Clock.fixed(now, ZoneOffset.UTC))
    private fun workout(id: String, at: Instant, sets: Int = 8, duration: Int = 3600, imported: Boolean = false) =
        HistoryEntry(id, at.toString(), duration = duration, imported = imported, exercises = listOf(
            HistoryExercise(id = "$id-row", exerciseId = "bench", name = "Bench Press", trackingType = "weight_reps",
                sets = List(sets) { HistoryExerciseSet(id = "$id-$it", weight = 50.0, reps = 8.0) })))
    private fun score(history: List<HistoryEntry>) = engine.rebuild(history, 3, AthleteCalibration()).integrityScore

    @Test fun oldRepeatedSessionsAgeOutWithoutDeletingRetainedHistory() {
        val history = (1..5).map { workout("old-$it", now.minusSeconds(100L * 86400).plusSeconds(it.toLong())) } +
            workout("recent", now.minusSeconds(86400))
        assertEquals(1.0, score(history), 0.00001)
        assertEquals(6, engine.rebuild(history, 3, AthleteCalibration()).verifiedSessions)
    }

    @Test fun recentShortSessionsAreConsideredEvenWhenTheyDoNotEarnCredit() {
        val short = workout("short", now.minusSeconds(3600), sets = 1, duration = 300)
        assertEquals(0.97, score(listOf(short)), 0.00001)
        assertEquals(0, engine.rebuild(listOf(short), 3, AthleteCalibration()).verifiedSessions)
    }

    @Test fun recentPenaltyUsesAnExplicitNinetyDayBoundaryAndRejectsFutureOrInvalidDates() {
        val boundary = now.minusSeconds(90L * 86400)
        assertEquals(0.97, score(listOf(workout("at", boundary, 1, 300))), 0.00001)
        assertEquals(1.0, score(listOf(workout("before", boundary.minusMillis(1), 1, 300))), 0.00001)
        assertEquals(1.0, score(listOf(workout("future", now.plusSeconds(1), 1, 300),
            workout("bad", now, 1, 300).copy(date = "not-a-date"))), 0.00001)
    }

    @Test fun importedAndNativeHistoryRetainEqualCreditAndTheirOldPenaltiesBothExpire() {
        val old = (1..4).map { workout("old-$it", now.minusSeconds(100L * 86400).plusSeconds(it.toLong())) }
        val native = engine.rebuild(old, 3, AthleteCalibration())
        val imported = engine.rebuild(old.map { it.copy(imported = true) }, 3, AthleteCalibration(importedHistory = true))
        assertEquals(1.0, imported.integrityScore, 0.00001)
        assertEquals(native.totalXp, imported.totalXp)
        assertEquals(native.verifiedSessions, imported.verifiedSessions)
    }
}
