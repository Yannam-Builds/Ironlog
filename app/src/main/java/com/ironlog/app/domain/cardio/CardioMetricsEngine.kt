package com.ironlog.app.domain.cardio

import kotlin.math.*

/**
 * Version 2 retains version 1 spherical great-circle distance (mean Earth radius 6371008.8m), using displacement
 * from a stable anchor until it reaches 3m. The anchor is retained at most 30 seconds and resets
 * at every raw-edge continuity failure. Raw samples are retained unchanged. Endpoint uncertainty
 * can omit at most a trailing sub-3m displacement per uninterrupted stretch; very slow movement
 * below 3m per 30 seconds can remain indistinguishable from stationary noise under this policy.
 * Accepted edges estimate moving time; five-fix medians estimate elevation with explicit accuracy. Active durations include GPS dropouts while
 * recording, but never manual pauses or interruptions. Cross-boot unobserved time is excluded.
 */
object CardioMetricsEngine {
    const val VERSION = 2
    const val MIN_EDGE_METERS = 3.0
    const val LIVE_WINDOW_MS = 30000L
    const val LIVE_MAX_POINTS = 32

    fun geodesicMeters(a: CardioRouteSample, b: CardioRouteSample): Double {
        val phi1 = Math.toRadians(a.latitude)
        val phi2 = Math.toRadians(b.latitude)
        val dPhi = phi2 - phi1
        val dLambda = Math.toRadians(((b.longitude - a.longitude + 540.0) % 360.0) - 180.0)
        val h = (sin(dPhi / 2).pow(2) + cos(phi1) * cos(phi2) * sin(dLambda / 2).pow(2)).coerceIn(0.0, 1.0)
        return 6371008.8 * 2 * atan2(sqrt(h), sqrt(1 - h))
    }

    internal data class Edge(val from: CardioTrackPoint, val to: CardioTrackPoint, val distance: Double)

    /** Sort by durable sequence, never by coordinates/timestamp; rejected evidence breaks the chain. */
    internal fun edges(session: CardioSession, points: List<CardioTrackPoint>): List<Edge> {
        val ordered = points.filter { it.sessionUid == session.sessionUid }.sortedBy { it.sequence }
        val result = mutableListOf<Edge>()
        val intervals = routeIntervals(session, session.endedAt ?: ordered.lastOrNull()?.sample?.clock ?: session.lastDurableCheckpoint ?: session.startedAt ?: return emptyList())
        var anchor: CardioTrackPoint? = null
        for ((a, b) in ordered.zipWithNext()) {
            val intervalA = recordedInterval(intervals, a.sample.clock)
            val intervalB = recordedInterval(intervals, b.sample.clock)
            val discontinuous = a.sequence >= b.sequence || a.segmentIndex != b.segmentIndex ||
                a.quality != CardioPointQuality.ACCEPTED || b.quality != CardioPointQuality.ACCEPTED ||
                !RouteQualityPolicy.isValid(a.sample) || !RouteQualityPolicy.isValid(b.sample) ||
                a.sample.bootCount != b.sample.bootCount || intervalA == null || intervalA != intervalB
            val decision = if (!discontinuous) RouteQualityPolicy.classify(b.sample, a.sample, session.sport, b.sample.clock) else null
            if (discontinuous || a.sample.accuracyMeters > RouteQualityPolicy.MAX_ACCURACY_METERS ||
                decision?.quality != CardioPointQuality.ACCEPTED || decision?.startsNewSegment != false) {
                anchor = null
                continue
            }
            val from = anchor ?: a
            if (b.sample.elapsedRealtimeMs - from.sample.elapsedRealtimeMs > LIVE_WINDOW_MS) {
                anchor = b
                continue
            }
            val distance = geodesicMeters(from.sample, b.sample)
            if (distance + 0.000001 >= MIN_EDGE_METERS) {
                result += Edge(from, b, distance)
                anchor = b
            } else anchor = from
        }
        return result
    }

    internal fun activeIntervals(session: CardioSession, now: CardioClock): List<Pair<CardioClock, CardioClock>> = intervals(session, now, false)

    internal fun routeIntervals(session: CardioSession, now: CardioClock): List<Pair<CardioClock, CardioClock>> = intervals(session, now, true)

    private fun intervals(session: CardioSession, now: CardioClock, route: Boolean): List<Pair<CardioClock, CardioClock>> {
        val result = mutableListOf<Pair<CardioClock, CardioClock>>()
        var opened: CardioClock? = null
        for (event in session.events) {
            when (event.type) {
                CardioCommandType.START, CardioCommandType.RESUME -> if (route || opened == null) opened = event.clock
                CardioCommandType.PAUSE, CardioCommandType.INTERRUPT, CardioCommandType.FINISH, CardioCommandType.DISCARD -> {
                    opened?.let { start ->
                        val end = if (start.bootCount == event.clock.bootCount) event.clock
                        else session.lastDurableCheckpoint?.takeIf { it.bootCount == start.bootCount } ?: start
                        result += start to end
                    }
                    opened = null
                }
                CardioCommandType.AUTO_RESUME -> if (route) opened = event.clock
                CardioCommandType.AUTO_PAUSE -> if (route) { opened?.let { result += it to event.clock }; opened = null }
                CardioCommandType.COMPLETE -> Unit
            }
        }
        opened?.let { start ->
            val end = if (start.bootCount == now.bootCount) now
                else session.lastDurableCheckpoint?.takeIf { it.bootCount == start.bootCount } ?: start
            result += start to end
        }
        return result
    }

    private fun recordedInterval(intervals: List<Pair<CardioClock, CardioClock>>, at: CardioClock): CardioClock? =
        intervals.firstOrNull { (start, end) ->
            start.bootCount == at.bootCount && at.elapsedRealtimeMs >= start.elapsedRealtimeMs && at.elapsedRealtimeMs <= end.elapsedRealtimeMs
        }?.first

    internal fun activeAt(session: CardioSession, at: CardioClock): Long =
        activeIntervals(session, session.endedAt ?: at).sumOf { (start, end) ->
            when {
                at.bootCount == start.bootCount && at.elapsedRealtimeMs < start.elapsedRealtimeMs -> 0L
                at.bootCount == start.bootCount -> cardioDurationMs(start, end.copy(elapsedRealtimeMs = min(end.elapsedRealtimeMs, at.elapsedRealtimeMs)))
                at.timestampEpochMs >= end.timestampEpochMs -> cardioDurationMs(start, end)
                else -> 0L
            }
        }

    /** Display/export copies preserve raw evidence and every journal/quality continuity break.
     * Outside-recording copies become INVALID sentinels; derived display segments also break when
     * no raw fix exists inside a pause. Never persist these copies over the source evidence.
     */
    fun recordingPoints(session: CardioSession, points: List<CardioTrackPoint>): List<CardioTrackPoint> {
        if (!session.sport.isOutdoor) return emptyList()
        val ordered = points.filter { it.sessionUid == session.sessionUid }.sortedBy { it.sequence }
        val end = session.endedAt ?: ordered.lastOrNull()?.sample?.clock ?: session.lastDurableCheckpoint ?: session.startedAt ?: return emptyList()
        val intervals = routeIntervals(session, end)
        var previousGroup: Pair<Int, Int>? = null
        var displaySegment = -1
        return ordered.map { point ->
            val at = point.sample.clock
            val interval = intervals.indexOfFirst { (start, finish) ->
                start.bootCount == at.bootCount && at.elapsedRealtimeMs >= start.elapsedRealtimeMs && at.elapsedRealtimeMs <= finish.elapsedRealtimeMs
            }
            val group = interval to point.segmentIndex
            if (group != previousGroup) { displaySegment++; previousGroup = group }
            point.copy(segmentIndex = displaySegment, quality = if (interval < 0) CardioPointQuality.INVALID else point.quality)
        }
    }

    /** Route evidence is independent of the UI timer; callers cache this on a background dispatcher. */
    fun analyzeRoute(session: CardioSession, points: List<CardioTrackPoint>): CardioRouteAnalysis {
        val accepted = edges(session, points)
        val movingThreshold = when (session.sport) { CardioSport.RUN -> 0.8; CardioSport.WALK -> 0.5; CardioSport.BIKE -> 1.4; else -> Double.POSITIVE_INFINITY }
        val moving = accepted.filter {
            val duration = cardioDurationMs(it.from.sample.clock, it.to.sample.clock)
            duration > 0 && it.distance * 1000.0 / duration >= movingThreshold
        }
        val km = CardioSplitCalculator.analyze(session, accepted, CardioDistanceUnit.KILOMETERS)
        val miles = CardioSplitCalculator.analyze(session, accepted, CardioDistanceUnit.MILES)
        return CardioRouteAnalysis(accepted.sumOf { it.distance },
            moving.takeIf { accepted.isNotEmpty() && session.sport.isOutdoor }?.sumOf { cardioDurationMs(it.from.sample.clock, it.to.sample.clock) },
            elevationGain(session, points), liveSpeedMetersPerSecond(points, session.sport),
            km.first, miles.first, km.second, miles.second, points.maxByOrNull { it.sequence }?.sample?.clock)
    }

    fun metricsAt(session: CardioSession, analysis: CardioRouteAnalysis, now: CardioClock? = null): CardioMetrics {
        val start = session.startedAt ?: return CardioMetrics(0.0, 0, 0)
        val end = session.endedAt ?: now ?: session.lastDurableCheckpoint ?: analysis.evidenceEnd ?: start
        return CardioMetrics(analysis.distanceMeters, cardioDurationMs(start, end),
            activeIntervals(session, end).sumOf { (a, b) -> cardioDurationMs(a, b) }, analysis.movingDurationMs, analysis.elevationGainMeters)
    }

    fun calculate(session: CardioSession, points: List<CardioTrackPoint>, now: CardioClock? = null): CardioMetrics =
        metricsAt(session, analyzeRoute(session, points), now)

    /** Five usable fixes per median, <=10m vertical uncertainty; 2.5m trend reversal deadband. */
    private fun elevationGain(session: CardioSession, points: List<CardioTrackPoint>): Double? {
        if (!session.sport.isOutdoor) return null
        val ordered = points.filter { it.sessionUid == session.sessionUid }.sortedBy { it.sequence }
        val intervals = routeIntervals(session, session.endedAt ?: ordered.lastOrNull()?.sample?.clock ?: return null)
        val window = ArrayDeque<Double>()
        var previous: CardioTrackPoint? = null
        var reference: Double? = null
        var gain = 0.0
        var measured = false
        for (point in ordered) {
            val sample = point.sample
            val before = previous
            val continuous = before != null && before.segmentIndex == point.segmentIndex &&
                before.sample.bootCount == sample.bootCount &&
                recordedInterval(intervals, before.sample.clock) == recordedInterval(intervals, sample.clock) &&
                !RouteQualityPolicy.classify(sample, before.sample, session.sport, sample.clock).startsNewSegment
            val usable = point.quality == CardioPointQuality.ACCEPTED && RouteQualityPolicy.isValid(sample) &&
                sample.accuracyMeters <= RouteQualityPolicy.MAX_ACCURACY_METERS && sample.altitudeMeters != null &&
                sample.verticalAccuracyMeters != null && sample.verticalAccuracyMeters <= 10.0 && recordedInterval(intervals, sample.clock) != null
            if (!continuous || !usable) { window.clear(); reference = null }
            previous = if (usable) point else null
            if (!usable) continue
            window.addLast(sample.altitudeMeters!!)
            if (window.size > 5) window.removeFirst()
            if (window.size < 5) continue
            measured = true
            val median = window.sorted()[2]
            val base = reference
            if (base == null) reference = median
            else if (median - base >= 2.5) { gain += median - base; reference = median }
            else if (base - median >= 2.5) reference = median
        }
        return gain.takeIf { measured }
    }

    /** Trailing 30 seconds, maximum 32 samples, current segment only; gaps have no live speed. */
    fun liveSpeedMetersPerSecond(points: List<CardioTrackPoint>, sport: CardioSport = CardioSport.RUN): Double? {
        val sorted = points.sortedBy { it.sequence }
        val last = sorted.lastOrNull()?.takeIf { it.quality == CardioPointQuality.ACCEPTED } ?: return null
        val tail = sorted.takeLast(LIVE_MAX_POINTS).takeLastWhile {
            it.sessionUid == last.sessionUid && it.segmentIndex == last.segmentIndex && it.quality == CardioPointQuality.ACCEPTED &&
                it.sample.bootCount == last.sample.bootCount && last.sample.elapsedRealtimeMs - it.sample.elapsedRealtimeMs in 0..LIVE_WINDOW_MS
        }
        if (tail.size < 2) return null
        val start = tail.first().sample.clock
        val synthetic = CardioSession(last.sessionUid, sport, CardioStatus.RECORDING, startedAt = start,
            events = listOf(CardioSessionEvent(last.sessionUid, "live", CardioCommandType.START, start)))
        val valid = edges(synthetic, tail)
        if (valid.isEmpty()) return 0.0.takeIf { tail.zipWithNext().all { (a, b) ->
            !RouteQualityPolicy.classify(b.sample, a.sample, sport, b.sample.clock).startsNewSegment
        } }
        if (tail.zipWithNext().any { (a, b) -> RouteQualityPolicy.classify(b.sample, a.sample, sport, b.sample.clock).startsNewSegment }) return null
        val duration = cardioDurationMs(start, last.sample.clock)
        return if (duration > 0) valid.sumOf { it.distance } * 1000.0 / duration else null
    }
}
