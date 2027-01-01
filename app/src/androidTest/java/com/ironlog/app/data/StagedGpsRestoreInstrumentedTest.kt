package com.ironlog.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ironlog.app.data.export.BackupArchive
import com.ironlog.app.data.export.CardioBackupCodec
import com.ironlog.app.data.export.CardioPointStage
import com.ironlog.app.services.BackupRestoreWorker
import com.ironlog.app.data.export.FitActivityCodec
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.RestoreSelection
import com.ironlog.app.data.repository.selectRestorePayload
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.ImportExportRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class StagedGpsRestoreInstrumentedTest {
    @Test fun legacyArrayKeepsRouteEvidenceAcrossReplace() = roundTrip(73, 1)

    @Test fun compressedBackupRetainsTwoHundredThousandPoints() = roundTrip(200_000, 2)

    @Test fun binaryBackupRetainsEveryPointField() = roundTrip(10_245, 3)

    @Test fun stagedBatchesSurviveReopenAndCopyExactlyOnce() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(context.cacheDir.toPath(), "gps-stage-restart-").toFile()
        val job = java.util.UUID.randomUUID()
        val uid = "restart-route"
        try {
            CardioPointStage.create(folder, job).use { stage ->
                stage.preserveForRestart()
                assertThrows(IllegalStateException::class.java) {
                    stage.load { emit ->
                        repeat(1_200) { emit(point(uid, it)) }
                        error("Simulated process interruption after the first committed batch.")
                    }
                }
            }
            CardioPointStage.create(folder, job).use { stage ->
                stage.load { emit -> repeat(2_500) { emit(point(uid, it)) } }
                var next = 0L
                stage.forEachInRouteOrder(setOf(uid)) { row ->
                    assertEquals(next++, row.sequence)
                    assertEquals(point(uid, row.sequence.toInt()).sampleIdentity, row.sampleIdentity)
                }
                assertEquals(2_500L, next)
            }
            assertTrue(folder.listFiles().orEmpty().isEmpty())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun workManagerRestoreCommitsOnceAndRemovesItsSource(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.packageName.endsWith(".debug"))
        assertTrue(android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val uid = "worker-fixture-" + java.util.UUID.randomUUID()
        val session = CardioSessionEntity().apply {
            this.uid = uid
            status = "COMPLETED"
            sport = "WALK"
            nextSequence = 1
        }
        val payload = JSONObject()
            .put("type", ImportExportRepository.EXPORT_TYPE)
            .put("version", ImportExportRepository.EXPORT_VERSION)
            .put("data", com.ironlog.app.data.repository.emptyBackupTrainingData())
            .put("cardio", CardioBackupCodec.encode(listOf(session), listOf(point(uid, 0)), emptyList()))
            .toString()
        val repository = ImportExportRepository()
        try {
            val impact = repository.previewRestore(payload, "merge")
            assertTrue(impact.preview.errors.toString(), impact.preview.valid)
            val job = BackupRestoreWorker.enqueue(context, payload, impact, null, false)
            val manager = WorkManager.getInstance(context)
            val state = kotlinx.coroutines.withTimeout(45_000) {
                var info: WorkInfo
                do {
                    kotlinx.coroutines.delay(200)
                    info = requireNotNull(manager.getWorkInfoById(job).get())
                } while (!info.state.isFinished)
                info
            }
            assertEquals(state.outputData.getString("error"), WorkInfo.State.SUCCEEDED, state.state)
            assertFalse(File(context.noBackupFilesDir, "restore-jobs/$job.json").exists())
            assertEquals(1, CardioRepository().points(uid).size)
            repository.runConfirmedImport(payload, "merge", impact.databaseFingerprint, restoreJobId = job.toString())
            assertEquals(1, CardioRepository().points(uid).size)
        } finally {
            CardioRepository().delete(uid)
        }
    }

    private fun roundTrip(size: Int, expectedVersion: Int): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "gps-restore-test-").toFile()
        try {
            MyObjectBox.builder().androidContext(context).directory(File(root, "source"))
                .maxSizeInKByte(IRONLOG_DB_MAX_SIZE_KIB).build().use { source ->
                MyObjectBox.builder().androidContext(context).directory(File(root, "destination"))
                    .maxSizeInKByte(IRONLOG_DB_MAX_SIZE_KIB).build().use { target ->
                    val repository = ImportExportRepository(target, File(root, "recovery"), appearanceBackupStore = null)
                    val export = ImportExportRepository(source, appearanceBackupStore = null)
                    val route = "instrumented-route"
                    source.boxFor(CardioSessionEntity::class.java).put(CardioSessionEntity().apply {
                        uid = route
                        status = "COMPLETED"
                        sport = "RUN"
                        startedAtEpochMs = 1700000000000
                        endedAtEpochMs = startedAtEpochMs!! + size * 1000L
                        startedElapsedRealtimeMs = 0
                        endedElapsedRealtimeMs = size * 1000L
                        startedBootCount = 12
                        endedBootCount = 13
                        activeDurationMs = size * 1000L
                        elapsedDurationMs = activeDurationMs
                        distanceMeters = size * 2.0
                        nextSequence = size.toLong()
                    })
                    val box = source.boxFor(CardioTrackPointEntity::class.java)
                    for (start in 0 until size step 1024) {
                        box.put((start until minOf(size, start + 1024)).map { index -> point(route, index) })
                    }
                    val session = source.boxFor(CardioSessionEntity::class.java).all.single()
                    val event = CardioSessionEventEntity().apply {
                        sessionUid = route
                        commandUid = "finish"
                        identity = "${route.length}:$route$commandUid"
                        type = "FINISH"
                        timestampEpochMs = session.endedAtEpochMs!!
                        elapsedRealtimeMs = session.elapsedDurationMs
                        bootCount = 12
                    }
                    source.boxFor(CardioSessionEventEntity::class.java).put(event)
                    val cache = File(root, "route-cache")
                    val payload = export.exportDatabase(binaryRoutes = expectedVersion == 3, routeCache = cache)
                    if (expectedVersion == 3) {
                        val repeated = export.exportDatabase(routeCache = cache)
                        assertEquals(payload.getJSONObject("cardio").toString(), repeated.getJSONObject("cardio").toString())
                        assertEquals(1, cache.listFiles().orEmpty().size)
                    }
                    val version = payload.getJSONObject("cardio").getInt("version")
                    assertEquals(expectedVersion, version)
                    val text = if (expectedVersion == 3) {
                        val out = java.io.ByteArrayOutputStream()
                        BackupArchive.write(payload, out)
                        val bytes = out.toByteArray()
                        BackupArchive.readLegacyOrArchive(bytes.inputStream())
                    } else payload.toString()
                    val memory = Runtime.getRuntime()
                    val usedBefore = memory.totalMemory() - memory.freeMemory()
                    val heapPeak = java.util.concurrent.atomic.AtomicLong(usedBefore)
                    val monitor = kotlin.concurrent.thread(isDaemon = true, name = "restore-heap") {
                        try {
                            while (true) {
                                heapPeak.accumulateAndGet(memory.totalMemory() - memory.freeMemory(), ::maxOf)
                                Thread.sleep(25)
                            }
                        } catch (_: InterruptedException) {
                            // The benchmark stops this sampler after commit.
                        }
                    }
                    val before = System.nanoTime()
                    val mode = if (expectedVersion == 1) "replace" else "merge"
                    val preview = repository.previewRestore(text, mode)
                    assertTrue(preview.preview.errors.toString(), preview.preview.valid)
                    assertEquals(size, preview.preview.counts.cardioPoints)
                    assertEquals(0L, target.boxFor(CardioTrackPointEntity::class.java).count())
                    val previewTime = (System.nanoTime() - before) / 1_000_000
                    val started = System.nanoTime()
                    val receipt = "instrumentation-receipt"
                    val result = try {
                        repository.runConfirmedImport(text, mode, preview.databaseFingerprint, restoreJobId = receipt)
                    } finally {
                        monitor.interrupt()
                        monitor.join()
                    }
                    assertTrue(repository.completedRestore(receipt)?.valid == true)
                    assertFalse(repository.exportDatabase().getJSONObject("data").getJSONArray("app_settings").toString()
                        .contains("last_restore_receipt"))
                    val restoreTime = (System.nanoTime() - started) / 1_000_000
                    assertTrue(result.valid)
                    val restored = target.boxFor(CardioTrackPointEntity::class.java)
                    assertEquals(size.toLong(), restored.count())
                    val bootMap = mutableMapOf<Int, Int>()
                    restored.query().order(CardioTrackPointEntity_.sequence).build().use { query ->
                        for (offset in 0 until size step 4096) {
                            query.find(offset.toLong(), 4096).forEachIndexed { index, actual ->
                                val expected = point(route, offset + index)
                                assertEquals(expected.identity, actual.identity)
                                assertEquals(expected.sampleIdentity, actual.sampleIdentity)
                                assertEquals(expected.sessionUid, actual.sessionUid)
                                assertEquals(expected.sequence, actual.sequence)
                                assertEquals(expected.segmentIndex, actual.segmentIndex)
                                assertEquals(expected.timestampEpochMs, actual.timestampEpochMs)
                                assertEquals(expected.elapsedRealtimeMs, actual.elapsedRealtimeMs)
                                assertEquals(expected.latitude.toRawBits(), actual.latitude.toRawBits())
                                assertEquals(expected.longitude.toRawBits(), actual.longitude.toRawBits())
                                assertEquals(expected.accuracyMeters, actual.accuracyMeters, 0.0)
                                assertEquals(expected.altitudeMeters, actual.altitudeMeters)
                                assertEquals(expected.verticalAccuracyMeters, actual.verticalAccuracyMeters)
                                assertEquals(expected.speedMetersPerSecond, actual.speedMetersPerSecond)
                                assertEquals(expected.bearingDegrees, actual.bearingDegrees)
                                assertEquals(expected.quality, actual.quality)
                                assertEquals(expected.qualityVersion, actual.qualityVersion)
                                assertTrue(actual.bootCount < 0)
                                assertEquals(bootMap.getOrPut(expected.bootCount) { actual.bootCount }, actual.bootCount)
                            }
                        }
                    }
                    assertEquals(2, bootMap.values.toSet().size)
                    assertEquals(bootMap[12], target.boxFor(CardioSessionEventEntity::class.java).all.single().bootCount)
                    assertEquals(session.distanceMeters, target.boxFor(CardioSessionEntity::class.java).all.single().distanceMeters, 0.0)

                    if (expectedVersion == 3) {
                        val subset = selectRestorePayload(text, RestoreSelection.CARDIO)
                        val conflict = repository.previewRestore(subset, "merge")
                        assertFalse(conflict.preview.valid)
                        val keep = repository.previewRestore(subset, "merge", keepExistingCardio = true)
                        assertTrue(keep.preview.errors.toString(), keep.preview.valid)
                        repository.runConfirmedImport(subset, "merge", keep.databaseFingerprint, keepExistingCardio = true)
                        assertEquals(size.toLong(), restored.count())
                        val saved = CardioRepository(target).activity(route)!!
                        val fit = FitActivityCodec.export(saved, CardioRepository(target).points(route), RoutePrivacyChoice.FULL_ROUTE)
                        File(context.cacheDir, "ironlog-check.fit").writeBytes(fit)
                        val fitBackup = FitActivityCodec.toBackup(fit.inputStream())
                        val fitPreview = repository.previewRestore(fitBackup, "merge")
                        assertTrue(fitPreview.preview.errors.toString(), fitPreview.preview.valid)
                        val accepted = (0 until size).count { it % 7 != 0 }
                        assertEquals(accepted, fitPreview.preview.counts.cardioPoints)
                        repository.runConfirmedImport(fitBackup, "merge", fitPreview.databaseFingerprint)
                        assertEquals(size.toLong() + accepted, restored.count())
                        fit[fit.lastIndex] = (fit.last().toInt() xor 1).toByte()
                        assertThrows(IllegalArgumentException::class.java) { FitActivityCodec.toBackup(fit.inputStream()) }
                    }

                    if (expectedVersion == 1) {
                        val savedPreview = repository.previewRestore(text, "replace")
                        val changed = JSONObject(text)
                        changed.getJSONObject("cardio").getJSONArray("points").getJSONObject(0).put("latitude", 48.125)
                        assertThrows(IllegalStateException::class.java) {
                            runBlocking {
                                repository.runConfirmedImport(changed.toString(), "replace", savedPreview.databaseFingerprint,
                                    onPhase = { phase -> if (phase == "Finishing restore") error("Simulated stop before commit") })
                            }
                        }
                        assertEquals(size.toLong(), restored.count())
                        val original = restored.query().order(CardioTrackPointEntity_.sequence).build().use { it.findFirst() }!!
                        assertEquals(point(route, 0).latitude, original.latitude, 0.0)
                        val corrupt = JSONObject(text)
                        val rows = corrupt.getJSONObject("cardio").getJSONArray("points")
                        rows.getJSONObject(1).put("sampleIdentity", rows.getJSONObject(0).getString("sampleIdentity"))
                        val failure = repository.previewRestore(corrupt.toString(), "replace")
                        assertFalse(failure.preview.valid)
                        assertThrows(IllegalArgumentException::class.java) {
                            runBlocking {
                                repository.runConfirmedImport(corrupt.toString(), "replace", preview.databaseFingerprint)
                            }
                        }
                        assertEquals(size.toLong(), restored.count())
                    }
                    assertTrue(File(root, "restore-staging").listFiles().orEmpty().isEmpty())
                    android.util.Log.i("IronLogRestoreTest", "points=$size previewMs=$previewTime restoreMs=$restoreTime heapBefore=$usedBefore heapPeak=${heapPeak.get()}")
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun point(route: String, index: Int): CardioTrackPointEntity = CardioTrackPointEntity().apply {
        sessionUid = route
        sequence = index.toLong()
        identity = "${route.length}:$route$index"
        sampleIdentity = "${route.length}:$route:sample:$index"
        timestampEpochMs = 1700000000000L + index * 1000L
        elapsedRealtimeMs = index * 1000L
        segmentIndex = if (index >= 40) 1 else 0
        bootCount = if (segmentIndex == 0) 12 else 13
        latitude = 52.2 + index * .0000001
        longitude = 21.0 + index * .0000003
        accuracyMeters = 4.0
        altitudeMeters = if (index % 3 == 0) 132.25 else null
        verticalAccuracyMeters = if (altitudeMeters == null) null else 2.5
        speedMetersPerSecond = 2.25
        bearingDegrees = 185.625
        quality = if (index % 7 == 0) "POOR_ACCURACY" else "ACCEPTED"
        qualityVersion = 1
    }
}
