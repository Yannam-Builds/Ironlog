package com.ironlog.app.domain.cardio

import kotlin.math.roundToLong

object CardioSplitCalculator {
    /** Boundary interpolation occurs within one accepted edge, never across a continuity gap. */
    fun calculate(session: CardioSession, points: List<CardioTrackPoint>, unit: CardioDistanceUnit): List<CardioSplit> {
        return analyze(session, CardioMetricsEngine.edges(session, points), unit).first
    }

    fun boundaries(session: CardioSession, points: List<CardioTrackPoint>, unit: CardioDistanceUnit): List<CardioSplitBoundary> =
        analyze(session, CardioMetricsEngine.edges(session, points), unit).second

    internal fun analyze(session: CardioSession, edges: List<CardioMetricsEngine.Edge>, unit: CardioDistanceUnit): Pair<List<CardioSplit>, List<CardioSplitBoundary>> {
        val start = session.startedAt ?: return emptyList<CardioSplit>() to emptyList()
        val boundaries = mutableListOf<CardioSplitBoundary>()
        if (edges.isEmpty()) return emptyList<CardioSplit>() to emptyList()
        val splits = mutableListOf<CardioSplit>()
        var accumulated = 0.0
        var boundary = unit.meters
        var previousActive = 0L
        var previousElapsed = 0L
        for (edge in edges) {
            val endDistance = accumulated + edge.distance
            while (endDistance + 0.000001 >= boundary) {
                val fraction = ((boundary - accumulated) / edge.distance).coerceIn(0.0, 1.0)
                val a = edge.from.sample.clock
                val b = edge.to.sample.clock
                val at = CardioClock(a.timestampEpochMs + ((b.timestampEpochMs - a.timestampEpochMs) * fraction).roundToLong(),
                    a.elapsedRealtimeMs + ((b.elapsedRealtimeMs - a.elapsedRealtimeMs) * fraction).roundToLong(), a.bootCount)
                val longitudeDelta = ((edge.to.sample.longitude - edge.from.sample.longitude + 540.0) % 360.0) - 180.0
                val longitude = ((edge.from.sample.longitude + longitudeDelta * fraction + 540.0) % 360.0) - 180.0
                boundaries += CardioSplitBoundary(boundaries.size + 1,
                    edge.from.sample.latitude + (edge.to.sample.latitude - edge.from.sample.latitude) * fraction, longitude, at)
                val active = CardioMetricsEngine.activeAt(session, at)
                val elapsed = cardioDurationMs(start, at)
                splits += CardioSplit(splits.size + 1, unit.meters, (active - previousActive).coerceAtLeast(0),
                    (elapsed - previousElapsed).coerceAtLeast(0), true)
                previousActive = active
                previousElapsed = elapsed
                boundary += unit.meters
            }
            accumulated = endDistance
        }
        val remainder = accumulated - splits.size * unit.meters
        if (remainder > 0.000001) {
            val end = session.endedAt ?: edges.last().to.sample.clock
            splits += CardioSplit(splits.size + 1, remainder,
                (CardioMetricsEngine.activeAt(session, end) - previousActive).coerceAtLeast(0),
                (cardioDurationMs(start, end) - previousElapsed).coerceAtLeast(0), false)
        }
        return splits to boundaries
    }
}
