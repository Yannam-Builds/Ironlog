package com.ironlog.app.domain.cardio

import com.google.gson.JsonParser
import com.ironlog.app.data.export.CardioBackupCodec
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.CardioSavedActivity
import java.io.StringWriter
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.ui.screens.cardio.replay.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CardioReplayGoldenTest {
    private val uid = " synthetic Ω route "
    private fun clock(t: Long, boot: Int = 1) = CardioClock(1700000000000L + t, 100000L + t, boot)
    private fun session(end: Long, events: List<Pair<Long, CardioCommandType>> = emptyList()) = CardioSession(uid, CardioSport.RUN, CardioStatus.COMPLETED,
        startedAt = clock(0), endedAt = clock(end), events = (listOf(0L to CardioCommandType.START) + events + listOf(end to CardioCommandType.FINISH, end to CardioCommandType.COMPLETE)).mapIndexed { i, (t, type) -> CardioSessionEvent(uid, "$i", type, clock(t)) })
    private fun point(seq: Long, t: Long, lon: Double, quality: CardioPointQuality = CardioPointQuality.ACCEPTED, lat: Double = 0.0, altitude: Double? = null, vertical: Double? = null) =
        CardioTrackPoint(uid, seq, 0, CardioRouteSample(lat, lon, 3.0, clock(t).timestampEpochMs, clock(t).elapsedRealtimeMs, 1, altitude, vertical), quality)
    private fun evidence(s: CardioSession, p: List<CardioTrackPoint>, name: String, privacy: RoutePrivacyChoice = RoutePrivacyChoice.FULL_ROUTE, version: Int = 2): ReplayEvidence {
        val metrics = CardioMetricsEngine.calculate(s, p).copy(calculationVersion = version)
        val result = ReplayEvidenceAdapter.adapt(s, metrics, p, 7, privacy)
        assertTrue("Expected evidence: $result", result is ReplayEvidenceResult.Success)
        val e = (result as ReplayEvidenceResult.Success).evidence
        assertEquals(uid, e.sourceId)
        assertEquals(metrics.distanceMeters, e.edges.sumOf { it.distanceM }, 1e-8)
        assertEquals(metrics.distanceMeters, e.savedSummary.distanceM, 0.0)
        assertEquals(s.endedAt!!.timestampEpochMs - s.startedAt!!.timestampEpochMs, e.durationMs)
        assertEquals(e.durationMs, e.intervals.sumOf { it.endMs - it.startMs })
        assertTrue(e.observations.zipWithNext().all { (a,b) -> a.sequence < b.sequence && a.atMs < b.atMs })
        val spool = StringWriter()
        val streamed = ReplayPagedEvidence.write(CardioSavedActivity(s,metrics,emptyList()),7,privacy,
            { offset,limit -> p.sortedBy { it.sequence }.drop(offset.toInt()).take(limit) },spool,requireVisibleRoute = false)
        for (key in listOf("observations","edges","intervals")) streamed.add(key,com.google.gson.JsonArray())
        spool.toString().lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val packet = JsonParser.parseString(line).asJsonObject
            for (key in listOf("observations","edges","intervals")) packet.getAsJsonArray(key).forEach { streamed.getAsJsonArray(key).add(it) }
        }
        assertEquals("Streaming evidence must match pure oracle: $name",JsonParser.parseString(e.toJson()),streamed)
        val sessionRow = CardioSessionEntity().apply {
            uid = s.sessionUid; sport = s.sport.name; status = s.status.name
            preparedAtEpochMs = s.startedAt!!.timestampEpochMs; preparedElapsedRealtimeMs = s.startedAt!!.elapsedRealtimeMs; preparedBootCount = s.startedAt!!.bootCount
            startedAtEpochMs = s.startedAt!!.timestampEpochMs; startedElapsedRealtimeMs = s.startedAt!!.elapsedRealtimeMs; startedBootCount = s.startedAt!!.bootCount
            endedAtEpochMs = s.endedAt!!.timestampEpochMs; endedElapsedRealtimeMs = s.endedAt!!.elapsedRealtimeMs; endedBootCount = s.endedAt!!.bootCount
            nextSequence = (p.maxOfOrNull { it.sequence } ?: -1L)+1; segmentIndex = p.maxOfOrNull { it.segmentIndex } ?: 0
            distanceMeters = metrics.distanceMeters; elapsedDurationMs = metrics.elapsedDurationMs; activeDurationMs = metrics.activeDurationMs
            movingDurationMs = metrics.movingDurationMs; elevationGainMeters = metrics.elevationGainMeters; calculationVersion = metrics.calculationVersion
        }
        val pointRows = p.map { point -> CardioTrackPointEntity().apply {
            sessionUid = s.sessionUid; sequence = point.sequence; segmentIndex = point.segmentIndex
            identity = "${sessionUid.length}:$sessionUid$sequence"; sampleIdentity = "synthetic-$sequence"
            timestampEpochMs = point.sample.timestampEpochMs; elapsedRealtimeMs = point.sample.elapsedRealtimeMs; bootCount = point.sample.bootCount
            latitude = point.sample.latitude; longitude = point.sample.longitude; accuracyMeters = point.sample.accuracyMeters
            altitudeMeters = point.sample.altitudeMeters; verticalAccuracyMeters = point.sample.verticalAccuracyMeters
            speedMetersPerSecond = point.sample.speedMetersPerSecond; bearingDegrees = point.sample.bearingDegrees; quality = point.quality.name; qualityVersion = point.qualityVersion
        } }
        val eventRows = s.events.mapIndexed { index,event -> CardioSessionEventEntity().apply {
            sessionUid = s.sessionUid; commandUid = event.commandUid; identity = "${sessionUid.length}:$sessionUid$commandUid"
            orderIndex = index.toLong(); type = event.type.name; timestampEpochMs = event.clock.timestampEpochMs; elapsedRealtimeMs = event.clock.elapsedRealtimeMs; bootCount = event.clock.bootCount
        } }
        File("build/outputs/replay-raw-golden").apply { mkdirs() }.resolve("$name.json")
            .writeText(CardioBackupCodec.encode(listOf(sessionRow),pointRows,eventRows).toString())
        File("build/outputs/replay-golden").apply { mkdirs() }.resolve("$name.json").writeText(e.toJson())
        return e
    }
    @Test fun irregularCadence() { val e = evidence(session(20000), listOf(point(0,0,0.0),point(1,1700,0.00004),point(2,8000,0.00012),point(3,19000,0.0002)), "irregular-cadence"); assertEquals(3,e.edges.size) }
    @Test fun manualPauseRetainsSixtySeconds() { val e = evidence(session(80000,listOf(10000L to CardioCommandType.PAUSE,70000L to CardioCommandType.RESUME)), listOf(point(0,0,0.0),point(1,9000,0.0001),point(2,71000,0.0002),point(3,79000,0.0003)), "manual-pause"); assertEquals(60000,e.intervals.filter { it.kind=="paused" }.sumOf { it.endMs-it.startMs }) }
    @Test fun autoAndManualPausePriority() { val e=evidence(session(40000,listOf(5000L to CardioCommandType.AUTO_PAUSE,10000L to CardioCommandType.PAUSE,15000L to CardioCommandType.AUTO_RESUME,30000L to CardioCommandType.RESUME)), emptyList(),"auto-manual"); assertEquals(25000,e.intervals.filter { it.kind=="paused" }.sumOf { it.endMs-it.startMs }) }
    @Test fun rejectedJump() { val e=evidence(session(5000),listOf(point(0,0,0.0),point(1,1000,0.0001),point(2,2000,1.0,CardioPointQuality.IMPLAUSIBLE_JUMP),point(3,3000,0.0002),point(4,4000,0.0003)),"rejected-jump"); assertFalse(e.observations[2].usable); assertEquals(2,e.edges.size) }
    @Test fun datelineAndMissingAltitude() { val e=evidence(session(10000),listOf(point(0,0,179.99995),point(1,5000,-179.99995,altitude=20.0)),"dateline"); assertTrue(e.savedSummary.distanceM in 10.0..12.0); assertTrue(e.observations.all { it.altitudeM==null }) }
    @Test fun stableAnchorAndZeroDistance() { val p=(0L..5L).map { point(it,it*5000,it*0.000008) }; val e=evidence(session(26000),p,"stable-anchor"); assertEquals(1,e.edges.size); assertEquals(0,e.edges[0].fromSequence); evidence(session(10000),listOf(point(0,0,0.0),point(1,5000,0.0)),"zero-distance") }
    @Test fun savedV1SummaryIsImmutable() { val s=session(10000); val p=listOf(point(0,0,0.0),point(1,5000,0.0001)); evidence(s,p,"v1",version=1); val m=CardioMetrics(999.0,10000,8888,7777,10.0,1); val e=(ReplayEvidenceAdapter.adapt(s,m,p,0,RoutePrivacyChoice.FULL_ROUTE) as ReplayEvidenceResult.Success).evidence; assertEquals(999.0,e.savedSummary.distanceM,0.0); assertEquals(8888,e.savedSummary.activeMs) }
    @Test fun endpointPrivacyRetainsDistanceAndWithholdsAltitude() { val p=(0L..10L).map { point(it,it*10000,it*0.0005,altitude=100.0+it,vertical=2.0) }; val e=evidence(session(100001),p,"endpoint-hidden",RoutePrivacyChoice.ENDPOINT_HIDDEN); assertTrue(e.observations.first().position==null); assertTrue(e.observations.last().position==null); assertTrue(e.observations.filter { it.position==null }.all { it.altitudeM==null }); assertTrue(e.observations.any { it.position!=null }) }
    @Test fun unavailableForUnsupportedOrAmbiguousEvidence() { val s=session(10000); val m=CardioMetrics(0.0,10000,10000); assertTrue(ReplayEvidenceAdapter.adapt(s.copy(status=CardioStatus.RECORDING),m,emptyList(),0,RoutePrivacyChoice.FULL_ROUTE) is ReplayEvidenceResult.Unavailable); assertTrue(ReplayEvidenceAdapter.adapt(s,m.copy(calculationVersion=3),emptyList(),0,RoutePrivacyChoice.FULL_ROUTE) is ReplayEvidenceResult.Unavailable) }
    @Test fun coherentMultibootAndRollback() {
        val s0=session(40000,listOf(10000L to CardioCommandType.INTERRUPT,30000L to CardioCommandType.RESUME))
        fun reboot(c: CardioClock) = if(c.timestampEpochMs >= clock(30000).timestampEpochMs) c.copy(bootCount=2,elapsedRealtimeMs=c.elapsedRealtimeMs-125000) else c
        val s=s0.copy(endedAt=reboot(s0.endedAt!!),events=s0.events.map { it.copy(clock=reboot(it.clock)) })
        val p=listOf(point(0,0,0.0),point(1,9000,0.0001),point(2,31000,0.0002),point(3,39000,0.0003)).map { it.copy(sample=it.sample.let { a -> val c=reboot(a.clock); a.copy(bootCount=c.bootCount,elapsedRealtimeMs=c.elapsedRealtimeMs) }) }
        val e=evidence(s,p,"multiboot")
        assertEquals(20000,e.intervals.single { it.kind=="interrupted" }.let { it.endMs-it.startMs })
        assertTrue(e.observations[2].geometryBreakBefore==true)
        val bad=s.copy(events=s.events.map { if(it.clock.bootCount==2) it.copy(clock=it.clock.copy(timestampEpochMs=it.clock.timestampEpochMs-100000)) else it })
        assertTrue(ReplayEvidenceAdapter.adapt(bad,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.FULL_ROUTE) is ReplayEvidenceResult.Unavailable)
    }
    @Test fun privacyReentryBreaksGeometryWithoutChangingMetricSegment() {
        val s=session(40000).copy(sport=CardioSport.BIKE)
        val p=listOf(point(0,0,0.0),point(1,10000,0.0021),point(2,25000,-0.0021),point(3,40000,0.0))
        val e=evidence(s,p,"privacy-reentry",RoutePrivacyChoice.ENDPOINT_HIDDEN)
        assertNotNull(e.observations[1].position); assertNotNull(e.observations[2].position)
        assertTrue(e.observations[2].geometryBreakBefore==true)
        assertEquals(e.observations[1].segment,e.observations[2].segment)
        assertEquals(3,e.edges.size)
        val json=JsonParser.parseString(e.toJson()).asJsonObject
        assertEquals(setOf("protocolVersion","sourceId","generation","sport","metricsVersion","durationMs","privacy","savedSummary","observations","edges","intervals"),json.keySet())
        assertTrue(json.getAsJsonArray("observations")[0].asJsonObject.get("position").isJsonNull)
    }
    @Test fun malformedAndOutOfOrderObservationsCannotBridge() {
        val p=listOf(point(0,0,0.0),point(1,1000,Double.NaN),point(2,2000,0.0001),point(3,1500,0.00015),point(4,4000,0.0002),point(5,5000,0.0003))
        val s=session(6000); val e=(ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.FULL_ROUTE) as ReplayEvidenceResult.Success).evidence
        assertEquals(listOf(0L,2L,4L,5L),e.observations.map { it.sequence })
        assertTrue(e.edges.none { it.fromSequence==0L || it.fromSequence==2L })
    }
    @Test fun sameBootUtcRollbackUsesMonotonicClockAndAltitudeRequiresAccuracy() {
        val s0=session(10000); val s=s0.copy(endedAt=s0.endedAt!!.copy(timestampEpochMs=clock(0).timestampEpochMs-1),events=s0.events.map { if(it.type==CardioCommandType.FINISH || it.type==CardioCommandType.COMPLETE) it.copy(clock=it.clock.copy(timestampEpochMs=clock(0).timestampEpochMs-1)) else it })
        val p=listOf(point(0,0,0.0,altitude=10.0,vertical=1.0),point(1,5000,0.0001,altitude=20.0,vertical=11.0))
        val e=(ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.FULL_ROUTE) as ReplayEvidenceResult.Success).evidence
        assertEquals(10000,e.durationMs); assertEquals(10.0,e.observations[0].altitudeM!!,0.0); assertNull(e.observations[1].altitudeM)
    }
    @Test fun duplicateSequenceCannotExposeHiddenEndpoint() {
        val s=session(15000); val p=listOf(point(0,0,0.0),point(0,5000,0.003),point(1,10000,0.006),point(2,15000,0.01))
        assertTrue(ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.ENDPOINT_HIDDEN) is ReplayEvidenceResult.Unavailable)
    }
    @Test fun contradictoryJournalCannotEmitAnEdgeAcrossManualPause() {
        val s=session(40000,listOf(5000L to CardioCommandType.AUTO_PAUSE,10000L to CardioCommandType.PAUSE,15000L to CardioCommandType.AUTO_RESUME))
        val p=listOf(point(0,16000,0.0),point(1,20000,0.0001))
        assertEquals(1,CardioMetricsEngine.edges(s,p).size)
        assertTrue(ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.FULL_ROUTE) is ReplayEvidenceResult.Unavailable)
    }
    @Test fun malformedAcceptedEndpointsCannotChoosePrivacyZones() {
        val s=session(20000)
        val normal=(0L..4L).map { point(it,it*5000,it*0.0005) }
        val badSamples=listOf<(CardioRouteSample) -> CardioRouteSample>(
            { it.copy(altitudeMeters=Double.NaN) }, { it.copy(accuracyMeters=26.0) },
            { it.copy(verticalAccuracyMeters=-1.0) }, { it.copy(elapsedRealtimeMs=-1) })
        for (endpoint in listOf(0,normal.lastIndex)) for (corrupt in badSamples) {
            val points=normal.mapIndexed { index,p -> if(index==endpoint) p.copy(sample=corrupt(p.sample)) else p }
            assertTrue("Malformed accepted endpoint must fail closed",ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,points),points,0,RoutePrivacyChoice.ENDPOINT_HIDDEN) is ReplayEvidenceResult.Unavailable)
        }
    }
    @Test fun acceptedOutOfOrderPrivacyClocksFailClosed() {
        val s=session(10000); val p=listOf(point(0,5000,0.0),point(1,1000,0.01),point(2,10000,0.02))
        assertTrue(ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.ENDPOINT_HIDDEN) is ReplayEvidenceResult.Unavailable)
    }
    @Test fun bomOnlyIdentityIsUnavailable() {
        val s=session(10000).copy(sessionUid=" \uFEFF\t")
        assertTrue(ReplayEvidenceAdapter.adapt(s,CardioMetrics(0.0,10000,10000),emptyList(),0,RoutePrivacyChoice.FULL_ROUTE) is ReplayEvidenceResult.Unavailable)
    }
    @Test fun acceptedEndpointRejectedByNativeQualityCannotChoosePrivacyZone() {
        val s=session(10000); val p=listOf(point(0,0,0.0),point(1,5000,0.0001),point(2,10000,0.01))
        assertTrue(ReplayEvidenceAdapter.adapt(s,CardioMetricsEngine.calculate(s,p),p,0,RoutePrivacyChoice.ENDPOINT_HIDDEN) is ReplayEvidenceResult.Unavailable)
    }
}
