package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.domain.cardio.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardioBackupScaleSafetyTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun largePointSectionUsesVersionedCompressedTransportAndRoundTripsLegacyKeys() {
        val uid = "large-route"
        val session = CardioSessionEntity().apply { this.uid = uid; sport = "RUN"; status = "COMPLETED"; nextSequence = 2000 }
        val points = (0 until 2000).map { i -> CardioTrackPointEntity().apply {
            sessionUid = uid; sequence = i.toLong(); identity = "${uid.length}:$uid$i"; sampleIdentity = "legacy-key-$i"
            latitude = 52.0; longitude = 21.0; accuracyMeters = 3.0
            timestampEpochMs = 1700000000000L + i * 1000L; elapsedRealtimeMs = i * 1000L; bootCount = 1; quality = "ACCEPTED"
        } }
        val payload = CardioBackupCodec.encode(listOf(session), points, emptyList())
        assertEquals(2, payload.getInt("version"))
        assertTrue("Point transport must be compact", payload.toString().length < 150000)
        val decoded = CardioBackupCodec.decode(JSONObject(payload.toString()))
        assertEquals(2000, decoded.points.size)
        assertEquals(points.map { it.sampleIdentity }, decoded.points.map { it.sampleIdentity })
        assertEquals(points.map { it.identity }, decoded.points.map { it.identity })
        assertTrue(decoded.points.all { it.bootCount < 0 })
    }
    @Test fun compressedPointCountMismatchIsRejected() {
        val session = CardioSessionEntity().apply { uid = "mismatch"; status = "COMPLETED"; nextSequence = 1000 }
        val points = (0 until 1000).map { index -> CardioTrackPointEntity().apply {
            sessionUid = "mismatch"; sequence = index.toLong(); identity = "8:mismatch$index"; sampleIdentity = "key-$index"
        } }
        val payload = CardioBackupCodec.encode(listOf(session), points, emptyList())
        payload.getJSONObject("points").put("count", 1001)
        assertThrows(IllegalArgumentException::class.java) { CardioBackupCodec.decode(payload) }
    }
    @Test fun decoderBoundsDoNotMaterializeAnotherFullDocumentString() {
        val source = CardioBackupCodec.encode(emptyList(), emptyList(), emptyList())
        val payload = object : JSONObject() { override fun toString(): String = error("Full serialization is not a size check") }
        source.keys().forEach { key -> payload.put(key, source.get(key)) }
        assertTrue(CardioBackupCodec.decode(payload).points.isEmpty())
    }
    @Test fun newlyRecordedSampleKeysAreCompactAndLegacyDuplicateRemainsOnePoint(): Unit = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store); val uid = "key-route"
                val clock = CardioClock(1700000000000L, 1000, 1)
                val sample = CardioRouteSample(52.0, 21.0, 3.0, clock.timestampEpochMs, 1000, 1,
                    altitudeMeters = 125.2, verticalAccuracyMeters = 3.0, speedMetersPerSecond = 2.0, bearingDegrees = 90.0)
                repo.prepare(CardioSport.RUN, clock, uid)
                repo.command(CardioCommand(uid, "start", CardioCommandType.START, clock))
                repo.appendSamples(uid, listOf(sample), clock)
                val box = store.boxFor(CardioTrackPointEntity::class.java)
                val first = box.all.single()
                assertTrue("Do not store the sample's full toString in every index key", first.sampleIdentity.length <= 128)
                box.put(first.apply { sampleIdentity = "${uid.length}:$uid$sample" })
                repo.appendSamples(uid, listOf(sample), clock)
                assertEquals(1L, box.count())
            } finally { store.closeThreadResources() }
        }
    }
}
