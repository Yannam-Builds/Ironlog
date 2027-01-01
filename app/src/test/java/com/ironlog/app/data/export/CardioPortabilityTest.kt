package com.ironlog.app.data.export

import com.ironlog.app.domain.cardio.*
import com.ironlog.app.data.objectbox.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import javax.xml.parsers.DocumentBuilderFactory

class CardioPortabilityTest {
    private fun point(n: Long, lon: Double, segment: Int = 0) = CardioTrackPoint("s", n, segment,
        CardioRouteSample(0.0, lon, 5.0, 1700000000000L + n * 1000, n * 1000, 1), CardioPointQuality.ACCEPTED)

    @Test fun gpxEscapesAndKeepsGaps() {
        val xml = CardioGpxExporter.export(listOf(point(0, 0.0), point(1, 0.01, 1)), "A & <B>", RoutePrivacyChoice.FULL_ROUTE)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        assertEquals(2, doc.getElementsByTagName("trkseg").length)
        assertEquals("A & <B>", doc.getElementsByTagName("name").item(0).textContent)
        assertTrue(xml.contains("Z</time>"))
    }
    @Test fun redactsEveryReentryAndNeverBridgesIt() {
        val points = listOf(0.0, .01, .02, .001, .03, .04).mapIndexed { i, lon -> point(i.toLong(), lon) }
        val result = RouteShareRedactor.redact(points)
        assertEquals(listOf(listOf(1L, 2L), listOf(4L)), result.segments.map { s -> s.map { it.sequence } })
        assertEquals(null, result.startMarker)
        assertEquals(null, result.endMarker)
    }
    @Test fun datelineAndSparseCrossingsNeverConnectAcrossHome() {
        val route = listOf(point(0, 179.999), point(1, 179.99), point(2, -179.99), point(3, -179.98))
        val redacted = RouteShareRedactor.redact(route)
        assertEquals(listOf(listOf(1L), listOf(2L)), redacted.segments.map { it.map { p -> p.sequence } })
        val xml = CardioGpxExporter.export(route, "Private")
        assertFalse(xml.contains("179.999"))
        assertFalse(xml.contains("-179.98"))
    }
    @Test fun fractionalSequenceIsRejected() {
        val session = CardioSessionEntity().apply { uid = "s"; nextSequence = 1 }
        val p = CardioTrackPointEntity().apply { sessionUid = "s"; identity = "1:s0"; sampleIdentity = "sample" }
        val encoded = CardioBackupCodec.encode(listOf(session), listOf(p), emptyList())
        encoded.getJSONArray("points").getJSONObject(0).put("sequence", 0.5)
        assertThrows(IllegalArgumentException::class.java) { CardioBackupCodec.decode(encoded) }
    }
    @Test fun missingCardioRemainsCompatible() { assertTrue(CardioBackupCodec.decode(null).sessions.isEmpty()) }
    @Test fun preparingBackupStillRequiresFirstStartAndFinalizingRemainsRetryable() {
        val preparing = CardioSessionEntity().apply { uid = "preparing" }
        val finalizing = CardioSessionEntity().apply { uid = "finalizing"; status = "FINALIZING"; startedAtEpochMs = 100; startedElapsedRealtimeMs = 100; endedAtEpochMs = 200; endedElapsedRealtimeMs = 200 }
        val restoredPreparing = CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(preparing), emptyList(), emptyList())).sessions.single()
        val restoredFinalizing = CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(finalizing), emptyList(), emptyList())).sessions.single()
        assertEquals("PREPARING", restoredPreparing.status)
        assertNull(restoredPreparing.startedAtEpochMs)
        assertEquals("FINALIZING", restoredFinalizing.status)
    }
    @Test fun sameBootMonotonicEvidenceSurvivesWallClockMovingBackwards() {
        val session = CardioSessionEntity().apply { uid = "s"; nextSequence = 2; status = "COMPLETED"; startedAtEpochMs = 1000; startedElapsedRealtimeMs = 100; endedAtEpochMs = 500; endedElapsedRealtimeMs = 200 }
        val points = (0L..1L).map { index -> CardioTrackPointEntity().apply {
            sessionUid = "s"; sequence = index; identity = "1:s$index"; sampleIdentity = "sample-$index"
            timestampEpochMs = 1000 - index * 500; elapsedRealtimeMs = 100 + index * 100
            quality = "ACCEPTED"; accuracyMeters = 5.0
        } }
        val restored = CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(session), points, emptyList()))
        assertEquals(2, restored.points.size)
    }
    @Test fun rejectedNanIsLosslessAndAcceptedNanFails() {
        val session = CardioSessionEntity().apply { uid = "s"; nextSequence = 1 }
        val p = CardioTrackPointEntity().apply { sessionUid = "s"; identity = "1:s0"; sampleIdentity = "sample"; latitude = Double.NaN }
        val encoded = CardioBackupCodec.encode(listOf(session), listOf(p), emptyList())
        assertTrue(encoded.toString().contains("nonFinite"))
        assertTrue(CardioBackupCodec.decode(JSONObject(encoded.toString())).points.single().latitude.isNaN())
        p.quality = "ACCEPTED"
        assertThrows(IllegalArgumentException::class.java) { CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(session), listOf(p), emptyList())) }
    }
    @Test fun importedLiveSessionCannotReuseBootOwnership() {
        val s = CardioSessionEntity().apply { uid = "s"; status = "RECORDING"; startedAtEpochMs = 10; startedElapsedRealtimeMs = 10 }
        val restored = CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(s), emptyList(), emptyList())).sessions.single()
        assertEquals("INTERRUPTED", restored.status)
        assertEquals(-1, restored.preparedBootCount)
        assertTrue(restored.gapPending)
    }
    @Test fun moreThanOneIncomingNonterminalOwnerIsRejected() {
        listOf("PREPARING", "RECORDING", "PAUSED", "AUTOPAUSED", "INTERRUPTED", "FINALIZING").forEach { status ->
            val first = CardioSessionEntity().apply { uid = "first"; this.status = "INTERRUPTED" }
            val second = CardioSessionEntity().apply { uid = "second"; this.status = status }
            assertThrows(IllegalArgumentException::class.java) {
                CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(first, second), emptyList(), emptyList()))
            }
        }
    }

    @Test fun mixedHistoricalAndNewVersionsKeepAuthoritativeSummariesAndSplitVersions() {
        fun session(uid: String, version: Int) = CardioSessionEntity().apply {
            this.uid = uid; status = "COMPLETED"; calculationVersion = version
            distanceMeters = 1234.5; activeDurationMs = 12000; elapsedDurationMs = 15000
            kilometerSplitsJson = """[{"index":1,"distanceMeters":1000.0,"activeDurationMs":11000,"elapsedDurationMs":14000,"complete":true,"calculationVersion":$version}]"""
        }
        val historical = session("historical", 1)
        val modern = session("modern", 2).apply { sport = "WALK" }
        val encoded = CardioBackupCodec.encode(listOf(historical, modern), emptyList(), emptyList())
        assertEquals(1, encoded.getInt("version"))
        val decoded = CardioBackupCodec.decode(encoded)
        assertEquals(listOf(1, 2), decoded.sessions.map { it.calculationVersion })
        assertEquals(listOf(historical.kilometerSplitsJson, modern.kilometerSplitsJson), decoded.sessions.map { it.kilometerSplitsJson })
        assertEquals(listOf(1234.5, 1234.5), decoded.sessions.map { it.distanceMeters })
        encoded.getJSONArray("sessions").getJSONObject(1).put("calculationVersion", 3)
        assertThrows(IllegalArgumentException::class.java) { CardioBackupCodec.decode(encoded) }
    }

    @Test fun automaticPauseImportClosesAtForeignCheckpointAndRetainsJournalAndRawPoints() {
        val s = CardioSessionEntity().apply {
            uid = "s"; status = "AUTOPAUSED"; calculationVersion = 2; nextSequence = 1
            startedAtEpochMs = 100; startedElapsedRealtimeMs = 100; startedBootCount = 7
            checkpointEpochMs = 300; checkpointElapsedRealtimeMs = 300; checkpointBootCount = 7
        }
        val journal = listOf("START", "AUTO_PAUSE").mapIndexed { index, type -> CardioSessionEventEntity().apply {
            sessionUid = "s"; commandUid = "command-$index"; identity = "1:s$commandUid"; orderIndex = index.toLong()
            this.type = type; timestampEpochMs = 100 + index * 100L; elapsedRealtimeMs = timestampEpochMs; bootCount = 7
        } }
        val raw = CardioTrackPointEntity().apply {
            sessionUid = "s"; identity = "1:s0"; sampleIdentity = "raw"; sequence = 0; segmentIndex = 3
            latitude = 51.123; longitude = 21.456; altitudeMeters = 98.765; timestampEpochMs = 123; elapsedRealtimeMs = 123
            quality = "ACCEPTED"; accuracyMeters = 2.0; bootCount = 7
        }
        val restored = CardioBackupCodec.decode(CardioBackupCodec.encode(listOf(s), listOf(raw), journal))
        assertEquals("INTERRUPTED", restored.sessions.single().status)
        assertTrue(restored.sessions.single().gapPending)
        assertEquals(listOf("START", "AUTO_PAUSE", "INTERRUPT"), restored.events.map { it.type })
        assertEquals(300L, restored.events.last().elapsedRealtimeMs)
        assertEquals(restored.points.single().bootCount, restored.events.last().bootCount)
        assertTrue(restored.points.single().bootCount < 0)
        assertEquals(raw.latitude, restored.points.single().latitude, 0.0)
        assertEquals(raw.altitudeMeters, restored.points.single().altitudeMeters)
        assertEquals(raw.identity, restored.points.single().identity)
        assertEquals(raw.sampleIdentity, restored.points.single().sampleIdentity)
        assertEquals(3, restored.points.single().segmentIndex)
        assertEquals(123L, restored.points.single().timestampEpochMs)
    }

}
