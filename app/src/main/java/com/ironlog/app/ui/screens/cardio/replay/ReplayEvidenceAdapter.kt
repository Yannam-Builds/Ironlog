package com.ironlog.app.ui.screens.cardio.replay

import com.ironlog.app.domain.cardio.*
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.export.RouteShareRedactor
import com.ironlog.app.data.repository.CardioSavedActivity
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser

sealed interface ReplayEvidenceResult {
    data class Success(val evidence: ReplayEvidence) : ReplayEvidenceResult
    data class Unavailable(val reason: String) : ReplayEvidenceResult
}
data class ReplaySummary(val distanceM: Double, val activeMs: Long, val elapsedMs: Long, val movingMs: Long?, val elevationGainM: Double?)
data class ReplayObservation(val sequence: Long, val atMs: Long, val segment: Int, val position: List<Double>?, val altitudeM: Double?, val usable: Boolean, val geometryBreakBefore: Boolean? = null)
data class ReplayEdge(val fromSequence: Long, val toSequence: Long, val distanceM: Double)
data class ReplayInterval(val startMs: Long, val endMs: Long, val kind: String)
data class ReplayEvidence(val protocolVersion: Int = 1, val sourceId: String, val generation: Long, val sport: String, val metricsVersion: Int, val durationMs: Long, val privacy: String, val savedSummary: ReplaySummary, val observations: List<ReplayObservation>, val edges: List<ReplayEdge>, val intervals: List<ReplayInterval>) {
    /** Required nullable fields stay explicit; an absent optional geometry flag stays absent. */
    fun toJson(): String {
        val gson = GsonBuilder().serializeNulls().create()
        val json = JsonParser.parseString(gson.toJson(this)).asJsonObject
        json.getAsJsonArray("observations").forEach { if (it.asJsonObject.get("geometryBreakBefore").isJsonNull) it.asJsonObject.remove("geometryBreakBefore") }
        return gson.toJson(json)
    }
}

/** Pure snapshot adapter. No repository access, persistence, or UI ownership. */
object ReplayEvidenceAdapter {
    private const val MAX_SAFE = 9007199254740991L
    private fun safe(value: Long) = value in 0..MAX_SAFE
    private fun distance(value: Double) = value.isFinite() && value >= 0
    fun adapt(activity: CardioSavedActivity, points: List<CardioTrackPoint>, generation: Long, privacy: RoutePrivacyChoice): ReplayEvidenceResult =
        adapt(activity.session, activity.metrics, points, generation, privacy)

    fun adapt(session: CardioSession, metrics: CardioMetrics, points: List<CardioTrackPoint>, generation: Long, privacy: RoutePrivacyChoice): ReplayEvidenceResult {
        fun unavailable(reason: String) = ReplayEvidenceResult.Unavailable(reason)
        if (session.status != CardioStatus.COMPLETED) return unavailable("Activity is not completed")
        if (!session.sport.isOutdoor) return unavailable("Indoor activity has no route evidence")
        if (metrics.calculationVersion !in 1..2) return unavailable("Unsupported metrics version")
        if (privacy != RoutePrivacyChoice.FULL_ROUTE && privacy != RoutePrivacyChoice.ENDPOINT_HIDDEN) return unavailable("Unsupported privacy choice")
        if (session.sessionUid.all { it.isWhitespace() || it == '\uFEFF' } || session.sessionUid.length > 256 || !safe(generation)) return unavailable("Invalid replay identity")
        if (!distance(metrics.distanceMeters) || !safe(metrics.activeDurationMs) || !safe(metrics.elapsedDurationMs) ||
            metrics.movingDurationMs?.let { !safe(it) } == true || metrics.elevationGainMeters?.let { !distance(it) } == true) return unavailable("Invalid saved summary")
        val start = session.startedAt ?: return unavailable("Missing start clock")
        val finish = session.endedAt ?: return unavailable("Missing finish clock")
        val clocks = session.events.map { it.clock } + listOf(start, finish)
        if (clocks.any { !safe(it.elapsedRealtimeMs) || !safe(it.timestampEpochMs) }) return unavailable("Invalid journal clock")
        val multiBoot = clocks.map { it.bootCount }.distinct().size > 1
        // Each boot requires journal evidence. UTC is used only to join coherent boot origins.
        val origins = clocks.groupBy { it.bootCount }.mapValues { (_, list) -> list.first() }
        if (multiBoot && origins.values.any { it.timestampEpochMs < start.timestampEpochMs }) return unavailable("Ambiguous cross-boot clock")
        fun at(clock: CardioClock): Long? {
            val origin = origins[clock.bootCount] ?: return null
            if (!safe(clock.elapsedRealtimeMs) || !safe(clock.timestampEpochMs)) return null
            if (multiBoot && kotlin.math.abs((clock.timestampEpochMs - origin.timestampEpochMs) - (clock.elapsedRealtimeMs - origin.elapsedRealtimeMs)) > 2000) return null
            val value = if (clock.bootCount == start.bootCount) clock.elapsedRealtimeMs - start.elapsedRealtimeMs
                else origin.timestampEpochMs - start.timestampEpochMs + clock.elapsedRealtimeMs - origin.elapsedRealtimeMs
            return value.takeIf(::safe)
        }
        val duration = at(finish) ?: return unavailable("Ambiguous finish clock")
        val eventTimes = session.events.map { at(it.clock) ?: return unavailable("Ambiguous journal clock") }
        if (eventTimes.zipWithNext().any { (a,b) -> a > b } || eventTimes.any { it > duration }) return unavailable("Journal clock rollback")
        if (session.events.firstOrNull()?.type != CardioCommandType.START || eventTimes.firstOrNull() != 0L ||
            session.events.none { it.type == CardioCommandType.FINISH && at(it.clock) == duration }) return unavailable("Incomplete timing journal")
        val intervals = mutableListOf<ReplayInterval>()
        var kind = "recording"
        var manual = false
        var opened = 0L
        var finished = false
        for ((index,event) in session.events.withIndex()) {
            val t = eventTimes[index]
            if (finished) { if (event.type != CardioCommandType.COMPLETE) return unavailable("Events after finish"); continue }
            val next = when (event.type) {
                CardioCommandType.START -> "recording"
                CardioCommandType.PAUSE -> { manual = true; "paused" }
                CardioCommandType.AUTO_PAUSE -> if (kind == "recording") "paused" else kind
                CardioCommandType.RESUME -> { manual = false; "recording" }
                CardioCommandType.AUTO_RESUME -> if (!manual && kind == "paused") "recording" else kind
                CardioCommandType.INTERRUPT -> "interrupted"
                CardioCommandType.FINISH -> { finished = true; kind }
                CardioCommandType.DISCARD -> return unavailable("Discarded journal")
                CardioCommandType.COMPLETE -> kind
            }
            if (next != kind || finished) { if (t > opened) intervals += ReplayInterval(opened,t,kind); opened=t; kind=next }
        }
        val recording = CardioMetricsEngine.recordingPoints(session, points)
        if (recording.size > 1_000_000 || intervals.size > 1_000_000) return unavailable("Evidence limit exceeded")
        if (multiBoot && recording.any { at(it.sample.clock) == null }) return unavailable("Ambiguous observation clock")
        // The redactor chooses its endpoint zones from ACCEPTED fixes. Validate those
        // identities and clocks before choosing zones: dropping a corrupt endpoint
        // afterwards could otherwise reveal the first usable location.
        if (privacy == RoutePrivacyChoice.ENDPOINT_HIDDEN) {
            var prior: CardioTrackPoint? = null
            var sequence = -1L
            var time = -1L
            for (point in recording) {
                val t = at(point.sample.clock)
                if (!safe(point.sequence) || point.sequence <= sequence || t == null || t <= time || t > duration)
                    return unavailable("Ambiguous private route chronology")
                if (point.quality == CardioPointQuality.ACCEPTED) {
                    val decision = RouteQualityPolicy.classify(point.sample, prior?.sample,
                        session.sport, point.sample.clock)
                    if (decision.quality != CardioPointQuality.ACCEPTED)
                        return unavailable("Invalid private route endpoint evidence")
                    prior = point
                } else prior = null
                sequence = point.sequence
                time = t
            }
        }
        val visibleChunks = if (privacy == RoutePrivacyChoice.ENDPOINT_HIDDEN) RouteShareRedactor.redact(recording).segments else emptyList()
        // Use complete evidence identity: malformed duplicate sequences must never unhide a different fix.
        val visible = visibleChunks.flatten().toHashSet()
        val chunkStarts = visibleChunks.mapNotNullTo(HashSet()) { it.firstOrNull() }
        val observations = mutableListOf<ReplayObservation>()
        var previous: CardioTrackPoint? = null
        var segment = -1
        var breakPending = true
        var lastSequence = -1L
        var lastTime = -1L
        for (point in recording) {
            val t = at(point.sample.clock)
            if (!safe(point.sequence) || point.sequence <= lastSequence || t == null || t <= lastTime || t > duration || !RouteQualityPolicy.isValid(point.sample)) { breakPending=true; previous=null; continue }
            val before = previous
            val decision = RouteQualityPolicy.classify(point.sample,before?.sample?.takeIf { !breakPending && before.quality == CardioPointQuality.ACCEPTED },session.sport,point.sample.clock)
            val usable = point.quality == CardioPointQuality.ACCEPTED && decision.quality == CardioPointQuality.ACCEPTED
            val discontinuous = breakPending || before == null || before.segmentIndex != point.segmentIndex || before.sample.bootCount != point.sample.bootCount ||
                before.quality != CardioPointQuality.ACCEPTED || !usable || decision.startsNewSegment
            if (discontinuous) segment++
            val located = privacy == RoutePrivacyChoice.FULL_ROUTE || point in visible
            val sample = point.sample
            val altitude = sample.altitudeMeters?.takeIf { usable && located && sample.verticalAccuracyMeters?.let { it <= 10.0 } == true }
            observations += ReplayObservation(point.sequence,t,segment,if (located) listOf(sample.longitude,sample.latitude) else null,altitude,usable,
                true.takeIf { discontinuous || (privacy == RoutePrivacyChoice.ENDPOINT_HIDDEN && point in chunkStarts) })
            lastSequence=point.sequence; lastTime=t; previous=point; breakPending=!usable
        }
        val bySequence = observations.associateBy { it.sequence }
        val edges = CardioMetricsEngine.edges(session,points).mapNotNull { edge ->
            val a=bySequence[edge.from.sequence]; val b=bySequence[edge.to.sequence]
            if (a == null || b == null || !a.usable || !b.usable || a.segment != b.segment) null
            else ReplayEdge(a.sequence,b.sequence,edge.distance)
        }
        var intervalCursor = 0
        for (edge in edges) {
            val a = bySequence.getValue(edge.fromSequence).atMs
            val b = bySequence.getValue(edge.toSequence).atMs
            while (intervalCursor < intervals.size && intervals[intervalCursor].endMs <= a) intervalCursor++
            var covered = a
            var cursor = intervalCursor
            while (cursor < intervals.size && intervals[cursor].startMs < b) {
                val interval = intervals[cursor++]
                if (interval.kind != "recording" || interval.startMs > covered) return unavailable("Contradictory recording journal")
                covered = interval.endMs
            }
            if (covered < b) return unavailable("Missing recording coverage")
        }
        return ReplayEvidenceResult.Success(ReplayEvidence(sourceId=session.sessionUid,generation=generation,sport=session.sport.name,
            metricsVersion=metrics.calculationVersion,durationMs=duration,privacy=if (privacy == RoutePrivacyChoice.FULL_ROUTE) "full" else "hide-ends",
            savedSummary=ReplaySummary(metrics.distanceMeters,metrics.activeDurationMs,metrics.elapsedDurationMs,metrics.movingDurationMs,metrics.elevationGainMeters),
            observations=observations,edges=edges,intervals=intervals))
    }
}
