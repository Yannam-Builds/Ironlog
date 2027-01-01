package com.ironlog.app.domain.cardio

import org.junit.Assert.*
import org.junit.Test

class CardioPhase7Test {
    private fun clock(ms: Long) = CardioClock(ms, ms, 1)
    private fun start(sport: CardioSport = CardioSport.RUN) = CardioSessionReducer.apply(CardioSession("s", sport), command(CardioCommandType.START, 0))
    private fun command(type: CardioCommandType, ms: Long) = CardioCommand("s", "$type-$ms", type, clock(ms))
    private fun point(index: Int, meters: Double = index * 5.0, altitude: Double? = null, accuracy: Double? = 2.0, segment: Int = 0) =
        CardioTrackPoint("s", index.toLong(), segment, CardioRouteSample(0.0, meters / 111195.0802335329, 3.0,
            index * 1000L, index * 1000L, 1, altitude, accuracy), CardioPointQuality.ACCEPTED)

    @Test fun automaticPauseRetainsActiveTimeAndNeverOverridesManualPause() {
        val auto = CardioSessionReducer.apply(start(), command(CardioCommandType.AUTO_PAUSE, 1000))
        assertEquals(CardioStatus.AUTOPAUSED, auto.status)
        assertTrue(CardioSessionReducer.acceptsSample(auto, "s", point(2).sample))
        assertFalse(CardioSessionReducer.acceptsSample(auto, "s", point(0).sample))
        val manual = CardioSessionReducer.apply(auto, command(CardioCommandType.PAUSE, 2000))
        assertEquals(CardioStatus.PAUSED, manual.status)
        assertEquals(manual, CardioSessionReducer.apply(manual, command(CardioCommandType.AUTO_RESUME, 3000)))
        val resumed = CardioSessionReducer.apply(auto, command(CardioCommandType.AUTO_RESUME, 4000))
        assertEquals(1, resumed.segmentIndex)
        assertEquals(5000L, CardioMetricsEngine.calculate(resumed, emptyList(), clock(5000)).activeDurationMs)
        val explicit = CardioSessionReducer.apply(auto, command(CardioCommandType.RESUME, 4000))
        assertEquals(5000L, CardioMetricsEngine.calculate(explicit, emptyList(), clock(5000)).activeDurationMs)
        assertEquals(CardioStatus.INTERRUPTED, CardioSessionReducer.apply(auto, command(CardioCommandType.INTERRUPT, 4000)).status)
        assertEquals(CardioStatus.FINALIZING, CardioSessionReducer.apply(auto, command(CardioCommandType.FINISH, 4000)).status)
    }

    @Test fun rawAutomaticallyPausedCoordinatesNeverEnterRouteMetrics() {
        var session = CardioSessionReducer.apply(start(), command(CardioCommandType.AUTO_PAUSE, 2000))
        session = CardioSessionReducer.apply(session, command(CardioCommandType.AUTO_RESUME, 6000))
        val points = (0..7).map { point(it, segment = if (it >= 6) 1 else 0) }
        val analysis = CardioMetricsEngine.analyzeRoute(session, points)
        assertEquals(listOf(0L, 1L, 2L, 6L, 7L), CardioMetricsEngine.recordingPoints(session, points).filter { it.quality == CardioPointQuality.ACCEPTED }.map { it.sequence })
        assertEquals(15.0, analysis.distanceMeters, 0.001)
        assertEquals(3000L, analysis.movingDurationMs)
        assertEquals(7000L, CardioMetricsEngine.metricsAt(session, analysis, clock(7000)).activeDurationMs)
    }

    @Test fun displayCopiesRetainPauseSentinelsAndBreakEvenWithoutPausedFixes() {
        var session = CardioSessionReducer.apply(start(), command(CardioCommandType.AUTO_PAUSE, 2000))
        session = CardioSessionReducer.apply(session, command(CardioCommandType.AUTO_RESUME, 6000))
        val raw = listOf(point(0), point(1), point(3), point(6), point(7))
        val display = CardioMetricsEngine.recordingPoints(session, raw)
        assertEquals(CardioPointQuality.INVALID, display[2].quality)
        assertEquals(CardioPointQuality.ACCEPTED, raw[2].quality)
        assertNotEquals(display[1].segmentIndex, display[3].segmentIndex)
        val noPausedFixes = CardioMetricsEngine.recordingPoints(session, raw.filter { it.sequence != 3L })
        assertNotEquals(noPausedFixes[1].segmentIndex, noPausedFixes[2].segmentIndex)
        assertTrue(raw.all { it.segmentIndex == 0 })
    }

    @Test fun cachedAnalysisKeepsRouteFixedWhileDurationTicks() {
        val session = start()
        val analysis = CardioMetricsEngine.analyzeRoute(session, (0..10).map { point(it) })
        val first = CardioMetricsEngine.metricsAt(session, analysis, clock(10000))
        val later = CardioMetricsEngine.metricsAt(session, analysis, clock(30000))
        assertEquals(first.distanceMeters, later.distanceMeters, 0.0)
        assertEquals(first.movingDurationMs, later.movingDurationMs)
        assertEquals(30000L, later.activeDurationMs)
        assertEquals(2, later.calculationVersion)
        assertEquals(1, RouteQualityPolicy.VERSION)
        assertEquals(first, CardioMetricsEngine.calculate(session, (0..10).map { point(it) }, clock(10000)))
    }

    @Test fun movingEstimateExcludesSlowDriftAndMissingEvidence() {
        val slow = (0..20).map { point(it, it * 0.3) }
        val measured = CardioMetricsEngine.calculate(start(), slow, clock(20000))
        assertEquals(0L, measured.movingDurationMs)
        assertNull(CardioMetricsEngine.calculate(start(), emptyList(), clock(20000)).movingDurationMs)
        assertNull(CardioMetricsEngine.calculate(start(CardioSport.TREADMILL), emptyList(), clock(20000)).movingDurationMs)
    }

    @Test fun medianElevationRejectsSpikesRequiresAccuracyAndResetsAcrossGaps() {
        val noisy = (0..10).map { point(it, altitude = if (it == 5) 1000.0 else 100.0) }
        assertEquals(0.0, CardioMetricsEngine.analyzeRoute(start(), noisy).elevationGainMeters!!, 0.0)
        assertNull(CardioMetricsEngine.analyzeRoute(start(), noisy.map { it.copy(sample = it.sample.copy(verticalAccuracyMeters = null)) }).elevationGainMeters)
        assertNull(CardioMetricsEngine.analyzeRoute(start(), noisy.map { it.copy(sample = it.sample.copy(verticalAccuracyMeters = 11.0)) }).elevationGainMeters)
        val climb = (0..10).map { point(it, altitude = 100.0 + it) }
        assertEquals(6.0, CardioMetricsEngine.analyzeRoute(start(), climb).elevationGainMeters!!, 0.0)
        val descent = (0..10).map { point(it, altitude = 110.0 - it) }
        assertEquals(0.0, CardioMetricsEngine.analyzeRoute(start(), descent).elevationGainMeters!!, 0.0)
        val shortSegments = (0..7).map { point(it, altitude = if (it < 4) 0.0 else 100.0, segment = it / 4) }
        assertNull(CardioMetricsEngine.analyzeRoute(start(), shortSegments).elevationGainMeters)
        val rejected = (0..8).map { point(it, altitude = it * 10.0).let { p -> if (it == 4) p.copy(quality = CardioPointQuality.POOR_ACCURACY) else p } }
        assertNull(CardioMetricsEngine.analyzeRoute(start(), rejected).elevationGainMeters)
    }

    @Test fun splitBoundaryInterpolatesAcrossDatelineAndDoesNotBridgeGap() {
        val points = (0..30).map { index -> point(index, index * 50.0).let {
            it.copy(sample = it.sample.copy(longitude = ((179.995 + index * 50.0 / 111195.0802335329 + 540) % 360) - 180,
                elapsedRealtimeMs = index * 5000L, timestampEpochMs = index * 5000L))
        } }
        val analysis = CardioMetricsEngine.analyzeRoute(start(), points)
        assertEquals(1, analysis.kilometerBoundaries.size)
        val boundary = analysis.kilometerBoundaries.single()
        assertTrue(kotlin.math.abs(boundary.longitude) > 179.9)
        assertEquals(100000L, boundary.clock.elapsedRealtimeMs)
        assertEquals(CardioSplitCalculator.boundaries(start(), points, CardioDistanceUnit.KILOMETERS), analysis.kilometerBoundaries)
        val gap = points.map { if (it.sequence == 15L) it.copy(quality = CardioPointQuality.STALE) else it }
        assertTrue(CardioMetricsEngine.analyzeRoute(start(), gap).distanceMeters < analysis.distanceMeters)
    }
}
