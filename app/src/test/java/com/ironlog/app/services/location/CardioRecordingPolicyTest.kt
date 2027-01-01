package com.ironlog.app.services.location

import com.ironlog.app.domain.cardio.*
import org.junit.Assert.*
import org.junit.Test

class CardioRecordingPolicyTest {
    private val now = CardioClock(100000, 50000, 3)
    private fun fix(age: Long = 0, accuracy: Double = 5.0, boot: Int = 3) =
        CardioRouteSample(52.0, 21.0, accuracy, 100000-age, 50000-age, boot)
    @Test fun staleForeignAndImpreciseFixesCannotStart() {
        assertTrue(CardioRecordingPolicy.fixReady(fix(), now))
        assertTrue(CardioRecordingPolicy.fixReady(fix(10000,25.0), now))
        assertFalse(CardioRecordingPolicy.fixReady(fix(10001), now))
        assertFalse(CardioRecordingPolicy.fixReady(fix(0,25.1), now))
        assertFalse(CardioRecordingPolicy.fixReady(fix(0,5.0,2), now))
        assertFalse(CardioRecordingPolicy.fixReady(fix(-1), now))
        assertFalse(CardioRecordingPolicy.fixReady(fix(0,Double.NaN), now))
    }
    @Test fun commandsNeverClaimMissingOrForeignOwner() {
        assertFalse(CardioRecordingPolicy.owns(null,"new"))
        assertFalse(CardioRecordingPolicy.owns("live","stale"))
        assertFalse(CardioRecordingPolicy.owns("", ""))
        assertTrue(CardioRecordingPolicy.owns("live","live"))
    }

    @Test fun stoppedSourceClosesBothLiveStatusesAtCheckpointBeforeResume() {
        for (automatic in listOf(false, true)) {
            val start = CardioClock(0, 0, 1)
            var session = CardioSessionReducer.apply(CardioSession("recovery", CardioSport.RUN),
                CardioCommand("recovery", "start", CardioCommandType.START, start))
            if (automatic) session = CardioSessionReducer.apply(session,
                CardioCommand("recovery", "auto", CardioCommandType.AUTO_PAUSE, CardioClock(5000, 5000, 1)))
            val checkpoint = CardioClock(10000, 10000, 1)
            session = session.copy(lastDurableCheckpoint = checkpoint)
            // Failed FINISH rolled back, or a failed interruption left this owner live with GPS stopped.
            val recovery = CardioRecordingPolicy.interruptionForStoppedSource(session, "recover")!!
            assertEquals(CardioCommandType.INTERRUPT, recovery.type)
            assertEquals(checkpoint, recovery.clock)
            session = CardioSessionReducer.apply(session, recovery)
            assertEquals(CardioStatus.INTERRUPTED, session.status)
            session = CardioSessionReducer.apply(session,
                CardioCommand("recovery", "resume", CardioCommandType.RESUME, CardioClock(60000, 60000, 1)))
            val metrics = CardioMetricsEngine.calculate(session, emptyList(), CardioClock(65000, 65000, 1))
            assertEquals(15000L, metrics.activeDurationMs)
            assertEquals(65000L, metrics.elapsedDurationMs)
        }
    }

    @Test fun stoppedSourceRecoveryDoesNotModifyClosedOrManuallyPausedOwners() {
        val checkpoint = CardioClock(10000, 10000, 1)
        for (status in listOf(CardioStatus.PAUSED, CardioStatus.INTERRUPTED, CardioStatus.FINALIZING,
            CardioStatus.COMPLETED, CardioStatus.DISCARDED, CardioStatus.PREPARING)) {
            assertNull(CardioRecordingPolicy.interruptionForStoppedSource(
                CardioSession("closed", CardioSport.RUN, status, lastDurableCheckpoint = checkpoint), "retry"))
        }
    }

    @Test fun stoppedSourceRecoveryFallsBackToLastDurableJournalClock() {
        val start = CardioClock(1000, 1000, 1)
        val session = CardioSessionReducer.apply(CardioSession("fallback", CardioSport.RUN),
            CardioCommand("fallback", "start", CardioCommandType.START, start))
        assertEquals(start, CardioRecordingPolicy.interruptionForStoppedSource(session, "retry")?.clock)
    }
}
