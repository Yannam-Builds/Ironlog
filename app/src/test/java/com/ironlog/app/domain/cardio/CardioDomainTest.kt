package com.ironlog.app.domain.cardio

import org.junit.Assert.*
import org.junit.Test

class CardioDomainTest {
    private fun clock(ms: Long, boot: Int = 1, utc: Long = ms) = CardioClock(utc, ms, boot)
    private fun command(type: CardioCommandType, ms: Long, id: String = "$type-$ms", boot: Int = 1) =
        CardioCommand("session", id, type, clock(ms, boot))
    private fun started() = CardioSessionReducer.apply(CardioSession("session", CardioSport.RUN), command(CardioCommandType.START, 0))
    private fun sample(xMeters: Double, ms: Long, accuracy: Double = 3.0) = CardioRouteSample(
        latitude = 0.0, longitude = xMeters / 111195.0802335329,
        accuracyMeters = accuracy, timestampEpochMs = ms, elapsedRealtimeMs = ms, bootCount = 1)
    private fun point(x: Double, ms: Long, sequence: Long, segment: Int = 0, quality: CardioPointQuality = CardioPointQuality.ACCEPTED) =
        CardioTrackPoint("session", sequence, segment, sample(x, ms), quality)

    @Test fun `GPS preparation is excluded from elapsed and active durations`() {
        val preparing = CardioSession("session", CardioSport.RUN, preparedAt = clock(0))
        assertNull(preparing.startedAt)
        assertEquals(0L, CardioMetricsEngine.calculate(preparing, emptyList(), clock(60000)).elapsedDurationMs)
        val recording = CardioSessionReducer.apply(preparing, command(CardioCommandType.START, 60000))
        val metrics = CardioMetricsEngine.calculate(recording, emptyList(), clock(70000))
        assertEquals(10000L, metrics.elapsedDurationMs)
        assertEquals(10000L, metrics.activeDurationMs)
    }

    @Test fun `foreign duplicate and backwards commands cannot change session ownership or timeline`() {
        val start = started()
        assertEquals(start, CardioSessionReducer.apply(start, command(CardioCommandType.START, 100)))
        assertEquals(start, CardioSessionReducer.apply(start, command(CardioCommandType.PAUSE, 100).copy(sessionUid = "other")))
        val paused = CardioSessionReducer.apply(start, command(CardioCommandType.PAUSE, 100))
        assertEquals(paused, CardioSessionReducer.apply(paused, command(CardioCommandType.RESUME, 50)))
        assertEquals(paused, CardioSessionReducer.apply(paused, command(CardioCommandType.RESUME, 200, "PAUSE-100")))
        val resumed = CardioSessionReducer.apply(paused, command(CardioCommandType.RESUME, 200))
        assertEquals(1, resumed.segmentIndex)
        assertEquals(CardioStatus.RECORDING, resumed.status)
        assertEquals(resumed, CardioSessionReducer.apply(resumed, command(CardioCommandType.RESUME, 300)))
    }

    @Test fun `interruption requires explicit resume and finalization requires commit`() {
        val interrupted = CardioSessionReducer.apply(started(), command(CardioCommandType.INTERRUPT, 100))
        assertEquals(CardioStatus.INTERRUPTED, interrupted.status)
        val resumed = CardioSessionReducer.apply(interrupted, command(CardioCommandType.RESUME, 200, boot = 2))
        assertEquals(1, resumed.segmentIndex)
        val finishing = CardioSessionReducer.apply(resumed, command(CardioCommandType.FINISH, 300, boot = 2))
        assertEquals(CardioStatus.FINALIZING, finishing.status)
        assertFalse(CardioSessionReducer.acceptsSample(finishing, "session", sample(0.0, 301)))
        val complete = CardioSessionReducer.apply(finishing, command(CardioCommandType.COMPLETE, 400, boot = 2))
        assertEquals(CardioStatus.COMPLETED, complete.status)
        assertEquals(300L, complete.endedAt!!.timestampEpochMs)
        assertEquals(complete, CardioSessionReducer.apply(complete, command(CardioCommandType.FINISH, 500, boot = 2)))
    }

    @Test fun `late samples before current resume and foreign callbacks are ignored`() {
        val paused = CardioSessionReducer.apply(started(), command(CardioCommandType.PAUSE, 100))
        assertFalse(CardioSessionReducer.acceptsSample(paused, "session", sample(5.0, 150)))
        val resumed = CardioSessionReducer.apply(paused, command(CardioCommandType.RESUME, 200))
        assertFalse(CardioSessionReducer.acceptsSample(resumed, "session", sample(5.0, 150)))
        assertFalse(CardioSessionReducer.acceptsSample(resumed, "foreign", sample(5.0, 250)))
        assertTrue(CardioSessionReducer.acceptsSample(resumed, "session", sample(5.0, 250)))
    }

    @Test fun `quality rejects teleport stale invalid duplicate and reordered samples explicitly`() {
        val prev = sample(0.0, 1000)
        assertEquals(CardioPointQuality.IMPLAUSIBLE_JUMP, RouteQualityPolicy.classify(sample(100.0, 2000), prev, CardioSport.RUN, clock(2000)).quality)
        assertEquals(CardioPointQuality.STALE, RouteQualityPolicy.classify(sample(1.0, 2000), prev, CardioSport.RUN, clock(40000)).quality)
        assertEquals(CardioPointQuality.INVALID, RouteQualityPolicy.classify(sample(1.0, 2000).copy(latitude = Double.NaN), prev, CardioSport.RUN, clock(2000)).quality)
        assertEquals(CardioPointQuality.OUT_OF_ORDER, RouteQualityPolicy.classify(prev, prev, CardioSport.RUN, clock(2000)).quality)
        assertEquals(CardioPointQuality.OUT_OF_ORDER, RouteQualityPolicy.classify(sample(1.0, 500), prev, CardioSport.RUN, clock(2000)).quality)
        assertEquals(CardioPointQuality.POOR_ACCURACY, RouteQualityPolicy.classify(sample(1.0, 2000, 80.0), prev, CardioSport.RUN, clock(2000)).quality)
        assertTrue(RouteQualityPolicy.classify(sample(100.0, 31000), prev, CardioSport.RUN, clock(31000)).startsNewSegment)
    }

    @Test fun `dateline edge is short and stationary jitter does not accumulate distance`() {
        val a = sample(0.0, 0).copy(longitude = 179.9999)
        val b = sample(0.0, 10000).copy(longitude = -179.9999)
        assertEquals(22.239, CardioMetricsEngine.geodesicMeters(a, b), 0.02)
        val points = (0L..100L).map { point(if (it % 2 == 0L) 0.0 else 1.0, it * 1000, it) }
        assertEquals(0.0, CardioMetricsEngine.calculate(started(), points, clock(100000)).distanceMeters, 0.0001)
    }

    @Test fun `reboot clock is a continuity gap and future samples are rejected`() {
        val previous = sample(0.0, 100000)
        val reboot = sample(20.0, 101000).copy(elapsedRealtimeMs = 1000, bootCount = 2)
        val decision = RouteQualityPolicy.classify(reboot, previous, CardioSport.RUN, clock(2000, 2, 102000))
        assertEquals(CardioPointQuality.ACCEPTED, decision.quality)
        assertTrue(decision.startsNewSegment)
        assertEquals(CardioPointQuality.FUTURE, RouteQualityPolicy.classify(sample(0.0, 10000), null, CardioSport.RUN, clock(1000)).quality)
        val points = listOf(point(0.0, 100000, 0), CardioTrackPoint("session", 1, 0, reboot, CardioPointQuality.ACCEPTED))
        assertEquals(0.0, CardioMetricsEngine.calculate(started(), points, clock(2000, 2, 102000)).distanceMeters, 0.001)
    }

    @Test fun `live speed is bounded to recent evidence while average pace uses full active time`() {
        val points = (0L..60L).map { point(if (it < 30) it * 10.0 else 300.0 + (it - 30) * 5.0, it * 1000, it) }
        assertEquals(5.0, CardioMetricsEngine.liveSpeedMetersPerSecond(points)!!, 0.001)
        val metrics = CardioMetricsEngine.calculate(started(), points, clock(60000))
        assertEquals(450.0, metrics.distanceMeters, 0.01)
        assertEquals(133.3333, metrics.averagePaceSecondsPerKm!!, 0.001)
    }

    @Test fun `slow sustained movement accumulates from stable anchors at one hertz`() {
        val points = (0L..30L).map { point(it.toDouble(), it * 1000, it) }
        val distance = CardioMetricsEngine.calculate(started(), points, clock(30000)).distanceMeters
        assertEquals(30.0, distance, 3.01)
        assertEquals(1.0, CardioMetricsEngine.liveSpeedMetersPerSecond(points)!!, 0.11)
    }

    @Test fun `metrics cannot bridge short pause even when persisted segment is malformed`() {
        var session = started()
        session = CardioSessionReducer.apply(session, command(CardioCommandType.PAUSE, 1000))
        session = CardioSessionReducer.apply(session, command(CardioCommandType.RESUME, 3000))
        val points = listOf(point(0.0, 1000, 0), point(10.0, 3000, 1))
        assertEquals(0.0, CardioMetricsEngine.calculate(session, points, clock(4000)).distanceMeters, 0.0)
    }

    @Test fun `same boot monotonic ordering survives backwards wall clock correction`() {
        val session = CardioSessionReducer.apply(CardioSession("session", CardioSport.RUN),
            command(CardioCommandType.START, 1000).copy(clock = clock(1000, utc = 100000)))
        val a = sample(0.0, 1100).copy(timestampEpochMs = 90000)
        val b = sample(5.0, 2100).copy(timestampEpochMs = 89000)
        assertTrue(CardioSessionReducer.acceptsSample(session, "session", a))
        assertEquals(CardioPointQuality.ACCEPTED, RouteQualityPolicy.classify(b, a, CardioSport.RUN, clock(2100, utc = 89000)).quality)
        val points = listOf(CardioTrackPoint("session", 0, 0, a, CardioPointQuality.ACCEPTED), CardioTrackPoint("session", 1, 0, b, CardioPointQuality.ACCEPTED))
        assertEquals(5.0, CardioMetricsEngine.calculate(session, points, clock(2100, utc = 89000)).distanceMeters, 0.01)
    }

    @Test fun `pause movement rejected evidence and missing GPS never create connecting distance`() {
        var state = started()
        state = CardioSessionReducer.apply(state, command(CardioCommandType.PAUSE, 10000))
        state = CardioSessionReducer.apply(state, command(CardioCommandType.RESUME, 70000))
        state = CardioSessionReducer.apply(state, command(CardioCommandType.FINISH, 80000))
        val points = listOf(point(0.0, 0, 0), point(50.0, 10000, 1), point(250.0, 70000, 2, 1), point(300.0, 80000, 3, 1))
        val metrics = CardioMetricsEngine.calculate(state, points)
        assertEquals(100.0, metrics.distanceMeters, 0.02)
        assertEquals(80000L, metrics.elapsedDurationMs)
        assertEquals(20000L, metrics.activeDurationMs)
        assertEquals(20000L, metrics.movingDurationMs)
        assertNull(metrics.elevationGainMeters)
        val gaps = listOf(point(0.0, 0, 0), point(10.0, 1000, 1, quality = CardioPointQuality.POOR_ACCURACY), point(50.0, 5000, 2), point(100.0, 30000, 3))
        assertEquals(0.0, CardioMetricsEngine.calculate(started(), gaps, clock(30000)).distanceMeters, 0.01)
    }

    @Test fun `monotonic timers survive wall clock changes and summaries handle zero distance`() {
        val state = CardioSessionReducer.apply(started(), command(CardioCommandType.FINISH, 300000).copy(clock = clock(300000, utc = 10000)))
        val metrics = CardioMetricsEngine.calculate(state, emptyList())
        assertEquals(300000L, metrics.elapsedDurationMs)
        assertEquals(300000L, metrics.activeDurationMs)
        assertNull(metrics.averagePaceSecondsPerKm)
        assertNull(CardioMetricsEngine.liveSpeedMetersPerSecond(emptyList()))
        assertEquals(0.0, metrics.averageSpeedMetersPerSecond, 0.0)
    }

    @Test fun `kilometer and mile splits interpolate only accepted same segment edges`() {
        val session = CardioSessionReducer.apply(started(), command(CardioCommandType.FINISH, 360000))
        val points = (0L..36L).map { point(it * 50.0, it * 10000, it) }
        val km = CardioSplitCalculator.calculate(session, points, CardioDistanceUnit.KILOMETERS)
        assertEquals(2, km.size)
        assertTrue(km.first().complete)
        assertEquals(1000.0, km.first().distanceMeters, 0.01)
        assertEquals(200000L, km.first().activeDurationMs)
        assertFalse(km.last().complete)
        assertEquals(800.0, km.last().distanceMeters, 0.05)
        val miles = CardioSplitCalculator.calculate(session, points, CardioDistanceUnit.MILES)
        assertEquals(1609.344, miles.first().distanceMeters, 0.001)
        assertEquals(321869L, miles.first().activeDurationMs)
    }

    @Test fun `split records active and elapsed pause times separately without counting relocation`() {
        var session = started()
        session = CardioSessionReducer.apply(session, command(CardioCommandType.PAUSE, 150000))
        session = CardioSessionReducer.apply(session, command(CardioCommandType.RESUME, 210000))
        session = CardioSessionReducer.apply(session, command(CardioCommandType.FINISH, 360000))
        val first = (0L..15L).map { point(it * (500.0 / 15), it * 10000, it) }
        val second = (0L..15L).map { point(700.0 + it * (500.0 / 15), 210000 + it * 10000, 16 + it, 1) }
        val split = CardioSplitCalculator.calculate(session, first + second, CardioDistanceUnit.KILOMETERS).first()
        assertTrue(split.complete)
        assertEquals(300000L, split.activeDurationMs)
        assertEquals(360000L, split.elapsedDurationMs)
    }
}
