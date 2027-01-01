package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.cardio.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Opt-in HOST integration; temporary stores only. Never the phone or production ObjectBox singleton. */
class BackupRepositoryScaleBenchmarkTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun aboveLegacyCeilingMergeAndReplacePreserveAllSavedEvidence(): Unit = runBlocking(Dispatchers.IO) {
        assumeTrue("Opt-in host benchmark", System.getenv("IRONLOG_BACKUP_SCALE") == "1")
        val sizes = (System.getenv("IRONLOG_BACKUP_SCALE_SIZES") ?: "200000,800000").split(',').map(String::toInt)
        for (size in sizes) {
            val start = System.nanoTime()
            MyObjectBox.builder().directory(temporary.newFolder()).maxSizeInKByte(IRONLOG_DB_MAX_SIZE_KIB).build().use { store ->
                try {
                    val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
                    val unrelated = backups.exportDatabase().toString()
                    val uid = "scale-00000000-0000-0000-0000-000000000001"
                    val end = size * 1000L
                    store.boxFor(CardioSessionEntity::class.java).put(CardioSessionEntity().apply {
                        this.uid = uid; sport = "RUN"; status = "COMPLETED"; nextSequence = size.toLong()
                        preparedAtEpochMs = 1700000000000L; preparedElapsedRealtimeMs = 0; preparedBootCount = 1
                        startedAtEpochMs = preparedAtEpochMs; startedElapsedRealtimeMs = 0; startedBootCount = 1
                        endedAtEpochMs = preparedAtEpochMs + end; endedElapsedRealtimeMs = end; endedBootCount = 1
                        distanceMeters = size * 2.75; elapsedDurationMs = end; activeDurationMs = end
                        title = "Synthetic scale fixture"; calculationVersion = 2
                    })
                    store.boxFor(CardioSessionEventEntity::class.java).put(listOf("START", "FINISH", "COMPLETE").mapIndexed { index, type ->
                        CardioSessionEventEntity().apply {
                            sessionUid = uid; commandUid = type; identity = "${uid.length}:$uid$type"; orderIndex = index.toLong(); this.type = type
                            timestampEpochMs = 1700000000000L + if(index == 0) 0 else end
                            elapsedRealtimeMs = if(index == 0) 0 else end; bootCount = 1
                        }
                    })
                    val box = store.boxFor(CardioTrackPointEntity::class.java)
                    for (offset in 0 until size step 1000) box.put((offset until minOf(size, offset + 1000)).map { index ->
                        val sample = CardioRouteSample(52.2297, 21.0122 + index * .00004, 4.0,
                            1700000000000L + index * 1000L, index * 1000L, 1,
                            altitudeMeters = 125.25, verticalAccuracyMeters = 3.0, speedMetersPerSecond = 2.75, bearingDegrees = 90.0)
                        CardioTrackPointEntity().apply {
                            sessionUid = uid; sequence = index.toLong(); identity = "${uid.length}:$uid$index"
                            sampleIdentity = "${uid.length}:$uid$sample"
                            timestampEpochMs = sample.timestampEpochMs; elapsedRealtimeMs = sample.elapsedRealtimeMs; bootCount = 1
                            latitude = sample.latitude; longitude = sample.longitude; accuracyMeters = sample.accuracyMeters
                            altitudeMeters = sample.altitudeMeters; verticalAccuracyMeters = sample.verticalAccuracyMeters
                            speedMetersPerSecond = sample.speedMetersPerSecond; bearingDegrees = sample.bearingDegrees
                            quality = "ACCEPTED"; qualityVersion = 1
                        }
                    })
                    val merge = backups.previewRestore(unrelated, "merge")
                    assertTrue(merge.preview.errors.toString(), merge.preview.valid)
                    val encoded = backups.exportDatabase().toString()
                    val impact = backups.previewRestore(encoded, "replace")
                    assertTrue(impact.preview.errors.toString(), impact.preview.valid)
                    assertEquals(size, impact.preview.counts.cardioPoints)
                    backups.runConfirmedImport(encoded, "replace", impact.databaseFingerprint)
                    assertEquals(1L, store.boxFor(CardioSessionEntity::class.java).count())
                    assertEquals(size.toLong(), box.count())
                    assertEquals(3L, store.boxFor(CardioSessionEventEntity::class.java).count())
                    val saved = CardioRepository(store).activity(uid)!!
                    assertEquals(size * 2.75, saved.metrics.distanceMeters, 0.0)
                    assertEquals(end, saved.metrics.activeDurationMs)
                    val runtime = Runtime.getRuntime()
                    println("BACKUP_REPOSITORY_SCALE hostJvm points=$size utf8Bytes=${encoded.toByteArray().size} observedHeapBytes=${runtime.totalMemory()-runtime.freeMemory()} elapsedMs=${(System.nanoTime()-start)/1000000} merge=PASS replace=PASS counts=PASS summaries=PASS")
                } finally { store.closeThreadResources() }
            }
        }
    }
}
