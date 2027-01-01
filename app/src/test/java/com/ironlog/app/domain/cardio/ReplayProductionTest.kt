package com.ironlog.app.domain.cardio
import com.google.gson.JsonParser
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.repository.CardioSavedActivity
import com.ironlog.app.ui.screens.cardio.replay.*
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter
class ReplayProductionTest {
    @Test fun creditLinksAllowBothPublishedProviderHostFormsWithoutBroadeningOrigins() {
        for (host in listOf("openmaptiles.org","www.openmaptiles.org","openstreetmap.org","www.openstreetmap.org")) {
            assertTrue(ReplayWebSecurity.externalCreditAllowed("https://$host/copyright"))
            assertFalse(ReplayWebSecurity.externalCreditAllowed("http://$host/copyright"))
            assertFalse(ReplayWebSecurity.externalCreditAllowed("https://$host.evil.example/copyright"))
            assertFalse(ReplayWebSecurity.externalCreditAllowed("https://$host@evil.example/copyright"))
            assertFalse(ReplayWebSecurity.providerAllowed("https://$host/copyright"))
        }
    }
    @Test fun intervalIndexPreservesFirstInclusiveBoundaryAcrossBootsAndOverlaps() {
        val ranges=listOf(clock(0) to clock(100),clock(100) to clock(200),clock(150) to clock(300),
            clock(0).copy(bootCount=2) to clock(500).copy(bootCount=2))
        val index=ReplayRouteIntervalIndex(ranges)
        for (boot in 1..3) for (time in listOf(-1L,0L,99L,100L,149L,150L,200L,299L,300L,500L,501L)) {
            val c=clock(time).copy(bootCount=boot)
            val expected=ranges.indexOfFirst { (a,b) -> a.bootCount==boot && c.elapsedRealtimeMs>=a.elapsedRealtimeMs && c.elapsedRealtimeMs<=b.elapsedRealtimeMs }
            assertEquals(expected,index.find(c))
        }
    }
    @Test fun malformedPrivateEndpointsAreRejectedBeforeSpooling() {
        val normal=(0..4).map(::point); val s=session(10000)
        val corruptions=listOf<(CardioRouteSample)->CardioRouteSample>(
            {it.copy(altitudeMeters=Double.NaN)}, {it.copy(accuracyMeters=26.0)},
            {it.copy(verticalAccuracyMeters=-1.0)}, {it.copy(elapsedRealtimeMs=-1)})
        for (end in listOf(0,normal.lastIndex)) for (corrupt in corruptions) {
            val p=normal.mapIndexed { i,row -> if (i==end) row.copy(sample=corrupt(row.sample)) else row }
            val output=StringWriter()
            assertThrows(IllegalArgumentException::class.java) { ReplayPagedEvidence.write(CardioSavedActivity(s,CardioMetrics(0.0,10000,10000),emptyList()),7,RoutePrivacyChoice.ENDPOINT_HIDDEN,
                {offset,limit->p.drop(offset.toInt()).take(limit)},output) }
            assertEquals("",output.toString())
        }
    }
    private val uid = " exact Ω source "
    private fun clock(t: Long) = CardioClock(1700000000000+t,100000+t,1)
    private fun session(end: Long) = CardioSession(uid,CardioSport.BIKE,CardioStatus.COMPLETED,startedAt=clock(0),endedAt=clock(end),
        events=listOf(CardioSessionEvent(uid,"start",CardioCommandType.START,clock(0)),CardioSessionEvent(uid,"finish",CardioCommandType.FINISH,clock(end))))
    private fun point(i: Int) = CardioTrackPoint(uid,i.toLong(),0,CardioRouteSample(0.0,i*0.00004,3.0,clock(i*1000L).timestampEpochMs,clock(i*1000L).elapsedRealtimeMs,1),CardioPointQuality.ACCEPTED)
    @Test fun providerAndAssetAllowlistRejectsSpoofingAndCleartext() {
        for (host in ReplayWebSecurity.PROVIDER_HOSTS) assertTrue(ReplayWebSecurity.providerAllowed("https://$host/tiles/1"))
        for (url in listOf("http://tiles.openfreemap.org/a","https://tiles.openfreemap.org.evil/a","https://tiles.openfreemap.org@evil/a","https://user@tiles.openfreemap.org/a","https://tiles.mapterhorn.com:444/a","file:///a","content://a","data:text/html,x","javascript:alert(1)")) assertFalse(url,ReplayWebSecurity.providerAllowed(url))
        assertTrue(ReplayWebSecurity.localAssetAllowed(ReplayWebSecurity.PLAYER_URL))
        for (url in listOf("https://appassets.androidplatform.net/assets/secret","https://appassets.androidplatform.net/assets/replay/../secret","https://appassets.androidplatform.net/assets/replay/%2e%2e/secret","https://evil/assets/replay/replay.html")) assertFalse(url,ReplayWebSecurity.localAssetAllowed(url))
    }
    @Test fun attributionLinksOnlyOpenPublishedHttpsCreditDomains() {
        for (url in listOf("https://mapterhorn.com/attribution/","https://openfreemap.org","https://www.openmaptiles.org/","https://www.openstreetmap.org/copyright","https://maplibre.org/")) assertTrue(ReplayWebSecurity.externalCreditAllowed(url))
        for (url in listOf("http://mapterhorn.com/","https://mapterhorn.com.evil/","https://user@mapterhorn.com/","https://mapterhorn.com:444/","javascript:alert(1)","file:///sdcard/secret","https://example.com/")) assertFalse(ReplayWebSecurity.externalCreditAllowed(url))
    }
    @Test fun bridgeStateDoesNotCoerceNumericStrings() {
        val state=org.json.JSONObject().put("positionMs","50000").put("rate",1).put("visualization","2d").put("cameraMode","overview")
        assertNull(ReplayWebHost.validatedState(state))
        state.put("positionMs",50000).put("rate","1")
        assertNull(ReplayWebHost.validatedState(state))
    }
    @Test fun bridgeIdentityAndAckClocksRejectCoercionAndFractions() {
        for (value in listOf("1",true,1.5,Double.NaN,Double.POSITIVE_INFINITY,9007199254740992L,-2)) assertNull(ReplayWebSecurity.bridgeInteger(value))
        assertEquals(1L,ReplayWebSecurity.bridgeInteger(1)); assertEquals(1L,ReplayWebSecurity.bridgeInteger(1.0))
        assertEquals(-1L,ReplayWebSecurity.bridgeInteger(-1,-1)); assertNull(ReplayWebSecurity.bridgeInteger(-1))
    }
    @Test fun acknowledgementsRequireExactSourceGenerationIndexAndAreSingleUse() {
        val window = ReplayAcknowledgements(uid,7)
        window.expect(-1)
        assertFalse(window.acknowledge(uid.trim(),7,-1)); assertFalse(window.acknowledge(uid,8,-1)); assertFalse(window.acknowledge(uid,7,0))
        assertTrue(window.acknowledge(uid,7,-1)); assertFalse(window.acknowledge(uid,7,-1))
        window.expect(0); assertThrows(IllegalStateException::class.java) { window.expect(1) }
        assertTrue(window.acknowledge(uid,7,0)); window.expect(1); window.close(); assertFalse(window.acknowledge(uid,7,1))
        assertThrows(IllegalStateException::class.java) { window.expect(2) }
    }
    @Test fun pagesAndPacketsRemainBoundedAcrossBoundaryAnchorsAndPrivateZones() {
        val p=(0..2500).map(::point); val s=session(2500001)
        val activity=CardioSavedActivity(s,CardioMetricsEngine.calculate(s,p),emptyList())
        for (privacy in listOf(RoutePrivacyChoice.FULL_ROUTE,RoutePrivacyChoice.ENDPOINT_HIDDEN)) {
            val output=StringWriter(); val reads=mutableListOf<Long>()
            val h=ReplayPagedEvidence.write(activity,7,privacy,{ offset,limit -> assertEquals(1000,limit); reads+=offset; p.drop(offset.toInt()).take(limit) },output)
            for (key in listOf("observations","edges","intervals")) h.add(key,com.google.gson.JsonArray())
            val packets=output.toString().lineSequence().filter { it.isNotBlank() }.toList()
            assertTrue(packets.size>3)
            packets.forEachIndexed { index,line ->
                assertTrue(line.toByteArray(Charsets.UTF_8).size<=256*1024)
                val packet=JsonParser.parseString(line).asJsonObject
                assertEquals(index,packet.get("chunkIndex").asInt)
                assertEquals(uid,packet.get("sourceId").asString)
                assertTrue(listOf("observations","edges","intervals").sumOf { packet.getAsJsonArray(it).size() }<=1000)
                for (key in listOf("observations","edges","intervals")) packet.getAsJsonArray(key).forEach { h.getAsJsonArray(key).add(it) }
            }
            assertEquals(listOf(0L,1000L,2000L,0L,1000L,2000L),reads)
            val expected=(ReplayEvidenceAdapter.adapt(activity,p,7,privacy) as ReplayEvidenceResult.Success).evidence
            assertEquals(JsonParser.parseString(expected.toJson()),h)
        }
    }
    @Test fun cancellationStopsBeforeAnotherRepositoryPageOrPacket() {
        val p=(0..2500).map(::point); val s=session(2500001); var checks=0; var reads=0
        val failure=assertThrows(CancellationException::class.java) {
            ReplayPagedEvidence.write(CardioSavedActivity(s,CardioMetrics(1.0,2500001,2500001),emptyList()),7,RoutePrivacyChoice.FULL_ROUTE,
                { offset,limit -> reads++; p.drop(offset.toInt()).take(limit) },StringWriter()) { if (++checks==2) throw CancellationException("closed") }
        }
        assertEquals("closed",failure.message); assertEquals(1,reads)
    }
    @Test fun absentOrHiddenRouteProvidesHonestUnavailableReason() {
        val s=session(10000); val a=CardioSavedActivity(s,CardioMetrics(0.0,10000,10000),emptyList())
        assertTrue(assertThrows(IllegalArgumentException::class.java) { ReplayPagedEvidence.write(a,1,RoutePrivacyChoice.FULL_ROUTE,{ _,_ -> emptyList() },StringWriter()) }.message!!.contains("No GPS"))
        val p=listOf(point(0),point(1))
        assertTrue(assertThrows(IllegalArgumentException::class.java) { ReplayPagedEvidence.write(a,1,RoutePrivacyChoice.ENDPOINT_HIDDEN,{ offset,limit -> p.drop(offset.toInt()).take(limit) },StringWriter()) }.message!!.contains("No visible GPS"))
    }
}
