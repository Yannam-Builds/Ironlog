package com.ironlog.app.domain.cardio

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in host measurement of the same analysis voice coaching invokes; not Android heartbeat/jank QA. */
class CardioVoiceCostBenchmarkTest {
    @Test fun measureTwentyThousandPointVoiceAnalysis() {
        assumeTrue("Opt-in host benchmark", System.getenv("IRONLOG_BACKUP_SCALE") == "1")
        val start = CardioClock(1700000000000L, 0, 1)
        val session = CardioSession("voice-scale", CardioSport.RUN, CardioStatus.RECORDING,
            preparedAt = start, startedAt = start,
            events = listOf(CardioSessionEvent("voice-scale", "start", CardioCommandType.START, start)))
        val points = (0 until 20000).map { i -> CardioTrackPoint("voice-scale", i.toLong(), 0,
            CardioRouteSample(52.2297, 21.0122 + i * .00004, 4.0, start.timestampEpochMs + i * 1000L,
                i * 1000L, 1, altitudeMeters = 125.25, verticalAccuracyMeters = 3.0, speedMetersPerSecond = 2.75), CardioPointQuality.ACCEPTED) }
        repeat(3) { CardioMetricsEngine.analyzeRoute(session, points) }
        val durations = (0 until 10).map {
            val at = System.nanoTime(); val analysis = CardioMetricsEngine.analyzeRoute(session, points)
            assertTrue(analysis.distanceMeters > 0)
            (System.nanoTime() - at) / 1000000.0
        }.sorted()
        println("VOICE_ROUTE_COST hostJvm points=20000 samples=10 medianMs=${durations[5]} maxMs=${durations.last()}")
    }
}
