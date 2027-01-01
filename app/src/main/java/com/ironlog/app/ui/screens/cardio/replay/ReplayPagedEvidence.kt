package com.ironlog.app.ui.screens.cardio.replay

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.export.RouteShareRedactor
import com.ironlog.app.data.repository.CardioSavedActivity
import com.ironlog.app.domain.cardio.*
import java.io.Writer
import kotlin.math.abs

/** Two bounded passes over a stable repository snapshot. No raw coordinate enters the spool.
 * The small pure adapter remains the journal/header oracle; sample and anchor state is constant size. */
object ReplayPagedEvidence {
    const val PAGE_ROWS = 1000
    const val MAX_MESSAGE_BYTES = 256 * 1024
    private const val MAX_SAFE = 9007199254740991L
    private val gson = GsonBuilder().serializeNulls().create()

    fun write(activity: CardioSavedActivity, generation: Long, privacy: RoutePrivacyChoice,
              page: (Long, Int) -> List<CardioTrackPoint>, output: Writer, requireVisibleRoute: Boolean = true, checkCancelled: () -> Unit = {}): JsonObject {
        val session = activity.session
        val base = ReplayEvidenceAdapter.adapt(activity, emptyList(), generation, privacy)
        require(base is ReplayEvidenceResult.Success) { (base as ReplayEvidenceResult.Unavailable).reason }
        val evidence = base.evidence
        val start = requireNotNull(session.startedAt)
        val clocks = session.events.map { it.clock } + listOf(start, requireNotNull(session.endedAt))
        val origins = clocks.groupBy { it.bootCount }.mapValues { it.value.first() }
        val multiBoot = origins.size > 1
        fun at(clock: CardioClock): Long? {
            val origin = origins[clock.bootCount] ?: return null
            if (clock.elapsedRealtimeMs !in 0..MAX_SAFE || clock.timestampEpochMs !in 0..MAX_SAFE) return null
            if (multiBoot && abs((clock.timestampEpochMs-origin.timestampEpochMs)-(clock.elapsedRealtimeMs-origin.elapsedRealtimeMs)) > 2000) return null
            return (if (clock.bootCount == start.bootCount) clock.elapsedRealtimeMs-start.elapsedRealtimeMs
                else origin.timestampEpochMs-start.timestampEpochMs+clock.elapsedRealtimeMs-origin.elapsedRealtimeMs).takeIf { it in 0..MAX_SAFE }
        }
        val routes = CardioMetricsEngine.routeIntervals(session, requireNotNull(session.endedAt))
        val routeIndex = ReplayRouteIntervalIndex(routes)
        fun interval(point: CardioTrackPoint): Int = routeIndex.find(point.sample.clock)
        fun scan(accept: (CardioTrackPoint, Int) -> Unit) {
            var offset = 0L
            while (true) {
                checkCancelled()
                val rows = page(offset, PAGE_ROWS)
                require(rows.size <= PAGE_ROWS) { "Repository page exceeds replay limit" }
                if (rows.isEmpty()) break
                require(offset + rows.size <= 1_000_000) { "Evidence limit exceeded" }
                for (point in rows) {
                    require(point.sessionUid == session.sessionUid) { "Replay source changed" }
                    accept(point, interval(point))
                }
                offset += rows.size
                if (rows.size < PAGE_ROWS) break
            }
        }
        // Validate all private endpoint candidates before selecting zones, including rejected clocks.
        var first: CardioTrackPoint? = null
        var last: CardioTrackPoint? = null
        var prior: CardioTrackPoint? = null
        var lastSequence = -1L
        var lastTime = -1L
        var count = 0L
        scan { raw, route ->
            count++
            val point = if (route < 0) raw.copy(quality = CardioPointQuality.INVALID) else raw
            val t = at(point.sample.clock)
            if (multiBoot) require(t != null) { "Ambiguous observation clock" }
            if (privacy == RoutePrivacyChoice.ENDPOINT_HIDDEN) {
                require(point.sequence in 0..MAX_SAFE && point.sequence > lastSequence && t != null && t > lastTime && t <= evidence.durationMs) { "Ambiguous private route chronology" }
                if (point.quality == CardioPointQuality.ACCEPTED) {
                    require(RouteQualityPolicy.classify(point.sample, prior?.sample, session.sport, point.sample.clock).quality == CardioPointQuality.ACCEPTED) { "Invalid private route endpoint evidence" }
                    if (first == null) first = point
                    last = point
                    prior = point
                } else prior = null
                lastSequence = point.sequence; lastTime = requireNotNull(t)
            }
        }
        require(!requireVisibleRoute || count > 0) { "No GPS route recorded" }
        val zones = listOfNotNull(first, last)
        val packets = PacketWriter(session.sessionUid, generation, output)
        evidence.intervals.forEach { packets.add("intervals", gson.toJsonTree(it)) }
        var group: Pair<Int,Int>? = null
        var displaySegment = -1
        var previous: CardioTrackPoint? = null
        var rawPrevious: CardioTrackPoint? = null
        var previousObservation: ReplayObservation? = null
        var visiblePrevious: CardioTrackPoint? = null
        var anchor: CardioTrackPoint? = null
        var anchorObservation: ReplayObservation? = null
        var segment = -1
        var breakPending = true
        lastSequence = -1; lastTime = -1
        var usableCount = 0
        var coverageCursor = 0
        scan { raw, route ->
            val nextGroup = route to raw.segmentIndex
            if (group != nextGroup) { displaySegment++; group = nextGroup }
            val point = raw.copy(segmentIndex = displaySegment, quality = if (route < 0) CardioPointQuality.INVALID else raw.quality)
            val t = at(point.sample.clock)
            val valid = point.sequence in 0..MAX_SAFE && point.sequence > lastSequence && t != null && t > lastTime && t <= evidence.durationMs && RouteQualityPolicy.isValid(point.sample)
            var observation: ReplayObservation? = null
            if (valid) {
                val before = previous
                val decision = RouteQualityPolicy.classify(point.sample, before?.sample?.takeIf { !breakPending && before.quality == CardioPointQuality.ACCEPTED }, session.sport, point.sample.clock)
                val usable = point.quality == CardioPointQuality.ACCEPTED && decision.quality == CardioPointQuality.ACCEPTED
                val discontinuous = breakPending || before == null || before.segmentIndex != point.segmentIndex || before.sample.bootCount != point.sample.bootCount || before.quality != CardioPointQuality.ACCEPTED || !usable || decision.startsNewSegment
                if (discontinuous) segment++
                val located = privacy == RoutePrivacyChoice.FULL_ROUTE || (RouteShareRedactor.valid(point) && zones.none { RouteShareRedactor.distance(point,it) <= 200.0 })
                val visibleBefore = visiblePrevious
                val startsVisible = located && (visibleBefore == null || visibleBefore.sessionUid != point.sessionUid || visibleBefore.segmentIndex != point.segmentIndex || point.sequence != visibleBefore.sequence+1 || visibleBefore.sample.bootCount != point.sample.bootCount || point.sample.elapsedRealtimeMs <= visibleBefore.sample.elapsedRealtimeMs || zones.any { RouteShareRedactor.crossesZone(visibleBefore,point,it,200.0) })
                visiblePrevious = point.takeIf { located && RouteShareRedactor.valid(point) }
                observation = ReplayObservation(point.sequence, requireNotNull(t), segment, if (located) listOf(point.sample.longitude, point.sample.latitude) else null,
                    point.sample.altitudeMeters?.takeIf { usable && located && point.sample.verticalAccuracyMeters?.let { it <= 10.0 } == true }, usable,
                    true.takeIf { discontinuous || (privacy == RoutePrivacyChoice.ENDPOINT_HIDDEN && startsVisible) })
                val json = gson.toJsonTree(observation).asJsonObject
                if (observation.geometryBreakBefore == null) json.remove("geometryBreakBefore")
                packets.add("observations",json)
                if (usable && located) usableCount++
                lastSequence = point.sequence; lastTime = requireNotNull(t)
                previous = point; breakPending = !usable
            } else { breakPending = true; previous = null; visiblePrevious = null }
            // Match the durable metric edge algorithm, retaining only its raw predecessor and 30s anchor.
            val a = rawPrevious
            if (a != null) {
                val ia = interval(a)
                val continuous = a.sequence < raw.sequence && a.segmentIndex == raw.segmentIndex && a.quality == CardioPointQuality.ACCEPTED && raw.quality == CardioPointQuality.ACCEPTED && RouteQualityPolicy.isValid(a.sample) && RouteQualityPolicy.isValid(raw.sample) && a.sample.bootCount == raw.sample.bootCount && ia >= 0 && ia == route
                val decision = if (continuous) RouteQualityPolicy.classify(raw.sample,a.sample,session.sport,raw.sample.clock) else null
                if (!continuous || a.sample.accuracyMeters > RouteQualityPolicy.MAX_ACCURACY_METERS || decision?.quality != CardioPointQuality.ACCEPTED || decision?.startsNewSegment != false) { anchor = null; anchorObservation = null }
                else {
                    val from = anchor ?: a
                    val fromObservation = anchorObservation ?: previousObservation
                    if (raw.sample.elapsedRealtimeMs-from.sample.elapsedRealtimeMs > CardioMetricsEngine.LIVE_WINDOW_MS) { anchor = raw; anchorObservation = observation }
                    else {
                        val distance = CardioMetricsEngine.geodesicMeters(from.sample,raw.sample)
                        if (distance + 0.000001 >= CardioMetricsEngine.MIN_EDGE_METERS) {
                            if (fromObservation != null && observation != null && fromObservation.usable && observation.usable && fromObservation.segment == observation.segment) {
                                var covered = fromObservation.atMs
                                while (coverageCursor < evidence.intervals.size && evidence.intervals[coverageCursor].endMs <= fromObservation.atMs) coverageCursor++
                                var coverageIndex = coverageCursor
                                while (coverageIndex < evidence.intervals.size && evidence.intervals[coverageIndex].startMs < observation.atMs) {
                                    val i = evidence.intervals[coverageIndex++]
                                    require(i.kind == "recording" && i.startMs <= covered) { "Contradictory recording journal" }; covered = i.endMs
                                }
                                require(covered >= observation.atMs) { "Missing recording coverage" }
                                packets.add("edges",gson.toJsonTree(ReplayEdge(from.sequence,raw.sequence,distance)))
                            }
                            anchor = raw; anchorObservation = observation
                        } else { anchor = from; anchorObservation = fromObservation }
                    }
                }
            }
            rawPrevious = raw; previousObservation = observation
        }
        require(!requireVisibleRoute || usableCount > 0) { if (privacy == RoutePrivacyChoice.ENDPOINT_HIDDEN) "No visible GPS route remains after hiding endpoints" else "No usable GPS route recorded" }
        packets.finish()
        return JsonObject().apply {
            addProperty("protocolVersion",evidence.protocolVersion); addProperty("sourceId",evidence.sourceId); addProperty("generation",evidence.generation)
            addProperty("sport",evidence.sport); addProperty("metricsVersion",evidence.metricsVersion); addProperty("durationMs",evidence.durationMs)
            addProperty("privacy",evidence.privacy); add("savedSummary",gson.toJsonTree(evidence.savedSummary))
        }
    }

    private class PacketWriter(val uid: String, val generation: Long, val output: Writer) {
        private var index = 0
        private var rows = 0
        private var wireBytes = 2048
        private var packet = fresh()
        private fun fresh() = JsonObject().apply {
            addProperty("type","chunk"); addProperty("sourceId",uid); addProperty("generation",generation); addProperty("chunkIndex",index)
            add("observations",com.google.gson.JsonArray()); add("edges",com.google.gson.JsonArray()); add("intervals",com.google.gson.JsonArray())
        }
        fun add(kind: String, row: com.google.gson.JsonElement) {
            if (rows == PAGE_ROWS) flush()
            val bytes = gson.toJson(row).toByteArray(Charsets.UTF_8).size + 1
            if (wireBytes + bytes > MAX_MESSAGE_BYTES) flush()
            require(bytes + wireBytes <= MAX_MESSAGE_BYTES) { "Replay row exceeds wire limit" }
            packet.getAsJsonArray(kind).add(row)
            wireBytes += bytes
            rows++
        }
        private fun flush() {
            if (rows == 0) return
            val wire = gson.toJson(packet)
            require(wire.toByteArray(Charsets.UTF_8).size <= MAX_MESSAGE_BYTES)
            output.write(wire); output.write("\n"); index++; rows = 0; wireBytes = 2048; packet = fresh()
        }
        fun finish() { flush(); output.flush() }
    }
}

/** Preserves the engine's first inclusive interval at a shared pause boundary. */
internal class ReplayRouteIntervalIndex(intervals: List<Pair<CardioClock, CardioClock>>) {
    private data class Row(val index: Int, val start: Long, val end: Long)
    private data class Group(val rows: List<Row>, val maximumEnds: LongArray)
    private val groups = intervals.withIndex().groupBy { it.value.first.bootCount }.mapValues { (_, values) ->
        val rows = values.map { Row(it.index, it.value.first.elapsedRealtimeMs, it.value.second.elapsedRealtimeMs) }
        require(rows.zipWithNext().all { (a,b) -> a.start <= b.start }) { "Ambiguous recording intervals" }
        var maximum = Long.MIN_VALUE
        Group(rows, LongArray(rows.size) { i -> maximum = maxOf(maximum, rows[i].end); maximum })
    }
    fun find(clock: CardioClock): Int {
        val group = groups[clock.bootCount] ?: return -1
        var low = 0; var high = group.rows.size
        while (low < high) { val middle = (low + high) ushr 1; if (group.maximumEnds[middle] < clock.elapsedRealtimeMs) low = middle + 1 else high = middle }
        return group.rows.getOrNull(low)?.takeIf { it.start <= clock.elapsedRealtimeMs && clock.elapsedRealtimeMs <= it.end }?.index ?: -1
    }
}
