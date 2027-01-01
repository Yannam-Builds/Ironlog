package com.ironlog.app.services.location

import com.ironlog.app.domain.cardio.*
import org.junit.Assert.*
import org.junit.Test

class CardioAutoPauseDetectorTest {
    private fun sample(ms: Long, speed: Double? = 0.0) = CardioRouteSample(52.0, 21.0, 3.0, ms, ms, 1, speedMetersPerSecond = speed)
    private fun observe(detector: CardioAutoPauseDetector, ms: Long, speed: Double? = 0.0, sport: CardioSport = CardioSport.RUN,
        status: CardioStatus = CardioStatus.RECORDING, sample: CardioRouteSample = sample(ms, speed)) = detector.observe(sport, status, sample, CardioClock(ms, ms, 1))

    @Test fun fiveSecondsOfValidLowSpeedAreRequiredForEachOutdoorSport() {
        for ((sport, speed) in listOf(CardioSport.RUN to 0.7, CardioSport.WALK to 0.4, CardioSport.BIKE to 1.3)) {
            val detector = CardioAutoPauseDetector()
            for (second in 0L..5L) assertNull(observe(detector, second * 1000, speed, sport))
            assertEquals(CardioCommandType.AUTO_PAUSE, observe(detector, 6000, speed, sport))
        }
    }

    @Test fun resumeHasSeparateDwellAndHysteresisAndManualPauseAlwaysWins() {
        val detector = CardioAutoPauseDetector()
        for (second in 0L..8L) assertNull(observe(detector, second * 1000, 1.1, status = CardioStatus.AUTOPAUSED))
        for (second in 9L..11L) assertNull(observe(detector, second * 1000, 1.4, status = CardioStatus.AUTOPAUSED))
        assertEquals(CardioCommandType.AUTO_RESUME, observe(detector, 12000, 1.4, status = CardioStatus.AUTOPAUSED))
        for (second in 13L..30L) assertNull(observe(detector, second * 1000, 3.0, status = CardioStatus.PAUSED))
    }

    @Test fun staleInaccurateMissingSpeedRebootAndGapEvidenceResetDwell() {
        val invalid = listOf<(CardioRouteSample) -> CardioRouteSample>(
            { it.copy(accuracyMeters = 10.1) }, { it.copy(elapsedRealtimeMs = 0) },
            { it.copy(speedMetersPerSecond = null) }, { it.copy(bootCount = 2) },
            { it.copy(latitude = Double.NaN) })
        for (change in invalid) {
            val detector = CardioAutoPauseDetector()
            for (second in 0L..4L) assertNull(observe(detector, second * 1000))
            assertNull(observe(detector, 5000, sample = change(sample(5000))))
            for (second in 6L..9L) assertNull(observe(detector, second * 1000))
        }
        val detector = CardioAutoPauseDetector()
        for (second in 0L..4L) observe(detector, second * 1000)
        assertNull(observe(detector, 20000))
        assertNull(observe(detector, 21000))
        assertNull(observe(detector, 22000))
    }

    @Test fun indoorAndAbsentSpeedNeverInventAutomaticMovementEvidence() {
        val detector = CardioAutoPauseDetector()
        for (second in 0L..30L) {
            assertNull(observe(detector, second * 1000, sport = CardioSport.TREADMILL))
            assertNull(observe(detector, second * 1000, speed = null))
        }
    }
}
