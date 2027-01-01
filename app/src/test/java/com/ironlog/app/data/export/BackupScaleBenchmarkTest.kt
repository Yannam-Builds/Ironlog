package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.cardio.CardioRouteSample
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/** Opt-in HOST JVM measurement. It is not the required 2 GB Android/device memory acceptance. */
class BackupScaleBenchmarkTest {
    @Test fun measureRealisticLegacyIdentityBackups() {
        assumeTrue("Opt-in host benchmark", System.getenv("IRONLOG_BACKUP_SCALE") == "1")
        val runtime = Runtime.getRuntime()
        fun heapUsed() = runtime.totalMemory() - runtime.freeMemory()
        val sizes = (System.getenv("IRONLOG_BACKUP_SCALE_SIZES") ?: "25000,50000,100000,150000,200000").split(',').map(String::toInt)
        for (size in sizes) {
            System.gc()
            var heap = heapUsed()
            val start = System.nanoTime()
            val uid = "scale-00000000-0000-0000-0000-000000000001"
            val session = CardioSessionEntity().apply {
                this.uid = uid; sport = "RUN"; status = "COMPLETED"; nextSequence = size.toLong()
            }
            val points = (0 until size).map { index ->
                val sample = CardioRouteSample(52.2297, 21.0122 + index % 1000 * .000001, 4.0,
                    1700000000000L + index * 1000L, index * 1000L, 1,
                    altitudeMeters = 125.25, verticalAccuracyMeters = 3.0,
                    speedMetersPerSecond = 2.75, bearingDegrees = 90.0)
                CardioTrackPointEntity().apply {
                    sessionUid = uid; sequence = index.toLong(); identity = "${uid.length}:$uid$index"
                    sampleIdentity = "${uid.length}:$uid$sample"
                    timestampEpochMs = sample.timestampEpochMs; elapsedRealtimeMs = sample.elapsedRealtimeMs; bootCount = 1
                    latitude = sample.latitude; longitude = sample.longitude; accuracyMeters = sample.accuracyMeters
                    altitudeMeters = sample.altitudeMeters; verticalAccuracyMeters = sample.verticalAccuracyMeters
                    speedMetersPerSecond = sample.speedMetersPerSecond; bearingDegrees = sample.bearingDegrees
                    quality = "ACCEPTED"; qualityVersion = 1
                }
            }
            heap = maxOf(heap, heapUsed())
            val payload = CardioBackupCodec.encode(listOf(session), points, emptyList())
            heap = maxOf(heap, heapUsed())
            val bytes = payload.toString().toByteArray(Charsets.UTF_8).size
            var result = "PASS"
            try { assertEquals(size, CardioBackupCodec.decode(payload).points.size) }
            catch (limit: IllegalArgumentException) { result = "REJECTED:${limit.message}" }
            heap = maxOf(heap, heapUsed())
            println("BACKUP_SCALE hostJvm points=$size utf8Bytes=$bytes observedHeapBytes=$heap elapsedMs=${(System.nanoTime()-start)/1000000} result=$result")
        }
    }
}
