package com.ironlog.app.domain.gamification

import com.ironlog.app.ui.model.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class LedgerTemporalPolicyTest {
    private val now = Instant.parse("2026-10-22T12:00:00Z")

    @Test fun ordinaryMinuteTicksDoNotCreatePersistenceBoundaries() {
        assertEquals(Instant.parse("2026-10-23T00:00:00Z"), nextLedgerPersistenceBoundary(emptyList(), now, ZoneOffset.UTC))
        assertEquals(nextLedgerPersistenceBoundary(emptyList(), now, ZoneOffset.UTC),
            nextLedgerPersistenceBoundary(emptyList(), now.plusSeconds(60), ZoneOffset.UTC))
    }

    @Test fun futureProofBecomesEligibleAtItsTimestampAndRecentPenaltyAgesOutAtItsBoundary() {
        val future = now.plusSeconds(90)
        assertEquals(future, nextLedgerPersistenceBoundary(listOf(HistoryEntry("future", future.toString())), now, ZoneOffset.UTC))
        val old = now.minusSeconds(90L * 86400).plusSeconds(20)
        assertEquals(now.plusSeconds(20).plusMillis(1), nextLedgerPersistenceBoundary(listOf(HistoryEntry("old", old.toString())), now, ZoneOffset.UTC))
    }

    @Test fun midnightAndWeekRolloverRespectTheRealLocalZoneIncludingDaylightSaving() {
        val zone = ZoneId.of("Europe/Warsaw")
        val beforeFallback = Instant.parse("2026-10-24T23:00:00Z")
        assertEquals(Instant.parse("2026-10-25T23:00:00Z"), nextLedgerPersistenceBoundary(emptyList(), beforeFallback, zone))
        assertEquals(Instant.parse("2026-10-23T00:00:00Z"), nextLedgerPersistenceBoundary(listOf(HistoryEntry("bad", "invalid")), now, ZoneOffset.UTC))
    }

    @Test fun retainedRawCheckInCanBecomeEligibleAndExpireAsTheClockAdvances() {
        val codec = com.ironlog.app.domain.intelligence.RecoveryCheckInCodec
        val recordedAt = now.plusSeconds(600).toEpochMilli()
        val raw = codec.encode(com.ironlog.app.domain.intelligence.ManualRecoveryInput(soreness = 2, sleepQuality = 4, energy = 4), recordedAt)
        org.junit.Assert.assertNull(codec.decode(raw, now.toEpochMilli()))
        org.junit.Assert.assertNotNull(codec.decode(raw, now.plusSeconds(360).toEpochMilli()))
        org.junit.Assert.assertNull(codec.decode(raw, recordedAt + codec.MAX_AGE_MS + 1))
    }
}
