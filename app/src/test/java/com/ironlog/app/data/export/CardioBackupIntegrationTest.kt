package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.cardio.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardioBackupIntegrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun clock(ms: Long) = CardioClock(1700000000000L + ms, ms, 1)
    private suspend fun completed(repo: CardioRepository) {
        repo.prepare(CardioSport.RUN, clock(0), "route")
        repo.command(CardioCommand("route", "start", CardioCommandType.START, clock(0)))
        repo.appendSamples("route", listOf(
            CardioRouteSample(0.0, 0.0, 2.0, clock(0).timestampEpochMs, 0, 1),
            CardioRouteSample(0.0, 0.001, 2.0, clock(30000).timestampEpochMs, 30000, 1)), clock(30000))
        repo.finalize(CardioCommand("route", "finish", CardioCommandType.FINISH, clock(30000)))
    }

    @Test fun `mixed v1 outdoor v2 indoor backups retain saved evidence and malformed replacement rolls back all history`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val repo = CardioRepository(store)
            val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
            completed(repo)
            // A historical cache can intentionally differ from current calculations.
            val sessions = store.boxFor(CardioSessionEntity::class.java)
            sessions.put(sessions.all.single().apply { calculationVersion = 1; distanceMeters = 9876.5 })
            repo.saveIndoorActivity("indoor", CardioSport.STATIONARY_BIKE, 100000, 60000, 5000.0, "Ride", "Machine distance")
            val original = backups.exportDatabase()
            val preview = backups.previewRestore(original.toString(), "replace")
            backups.runConfirmedImport(original.toString(), "replace", preview.databaseFingerprint)
            assertEquals(9876.5, repo.activity("route")!!.metrics.distanceMeters, 0.0)
            assertEquals(1, repo.activity("route")!!.metrics.calculationVersion)
            assertEquals(2, repo.activity("indoor")!!.metrics.calculationVersion)
            assertEquals(5000.0, repo.activity("indoor")!!.metrics.distanceMeters, 0.0)
            assertTrue(repo.points("indoor").isEmpty())
            assertTrue(repo.activity("indoor")!!.splits.isEmpty())
            assertEquals(2, repo.points("route").size)
            val before = backups.exportDatabase()
            val malformed = JSONObject(before.toString())
            malformed.getJSONObject("cardio").getJSONArray("sessions").getJSONObject(0).put("mileSplitsJson",
                """[{"index":1,"distanceMeters":1609.344,"activeDurationMs":10,"elapsedDurationMs":10,"complete":true,"calculationVersion":3}]""")
            val badPreview = backups.previewRestore(malformed.toString(), "replace")
            assertFalse(badPreview.preview.valid)
            assertThrows(IllegalArgumentException::class.java) { runBlocking {
                backups.runConfirmedImport(malformed.toString(), "replace", badPreview.databaseFingerprint)
            } }
            assertEquals(backupFingerprint(before), backupFingerprint(backups.exportDatabase()))
        }
    }

    @Test fun `automatic paused live owner blocks every restore mode without changing history`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
            val incoming = backups.exportDatabase()
            val repo = CardioRepository(store)
            repo.prepare(CardioSport.RUN, clock(0), "owner")
            repo.command(CardioCommand("owner", "start", CardioCommandType.START, clock(0)))
            repo.command(CardioCommand("owner", "stop", CardioCommandType.AUTO_PAUSE, clock(10000)))
            val before = backups.exportDatabase()
            for (mode in listOf("merge", "append", "replace")) {
                val preview = backups.previewRestore(incoming.toString(), mode)
                assertThrows(IllegalStateException::class.java) { runBlocking {
                    backups.runConfirmedImport(incoming.toString(), mode, preview.databaseFingerprint)
                } }
                assertEquals(backupFingerprint(before), backupFingerprint(backups.exportDatabase()))
                assertEquals(CardioStatus.AUTOPAUSED, repo.active()!!.status)
            }
        }
    }
    @Test fun `full backup round trip collision rejection and malformed rollback`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val cardio = CardioRepository(store)
            val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
            completed(cardio)
            val original = backups.exportDatabase()
            assertEquals(2, original.getJSONObject("cardio").getJSONArray("points").length())
            assertFalse(backups.previewRestore(original.toString(), "merge").preview.valid)
            assertThrows(IllegalArgumentException::class.java) { runBlocking { backups.runConfirmedImport(original.toString()) } }
            assertEquals(1L, store.boxFor(CardioSessionEntity::class.java).count())
            cardio.delete("route")
            backups.runConfirmedImport(original.toString())
            assertEquals(2, cardio.points("route").size)
            assertEquals(1, cardio.completed().size)
            assertTrue(cardio.completed().single().session.startedAt!!.bootCount < 0)
            val corrupted = JSONObject(original.toString())
            corrupted.getJSONObject("cardio").getJSONArray("points").getJSONObject(0).put("latitude", 999.0)
            val before = backups.exportDatabase().getJSONObject("cardio").toString()
            assertThrows(IllegalArgumentException::class.java) { runBlocking { backups.runConfirmedImport(corrupted.toString()) } }
            assertEquals(before, backups.exportDatabase().getJSONObject("cardio").toString())
        }
    }
    @Test fun `old strength only replacement clears cardio atomically and reports removal`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
            val old = backups.exportDatabase().also { it.remove("cardio") }
            val repo = CardioRepository(store)
            completed(repo)
            val impact = backups.previewRestore(old.toString(), "replace")
            assertTrue(impact.preview.valid)
            assertEquals(1, impact.removed["cardio_sessions"])
            backups.runConfirmedImport(old.toString(), "replace", impact.databaseFingerprint)
            assertEquals(0L, store.boxFor(CardioSessionEntity::class.java).count())
            assertEquals(0L, store.boxFor(CardioTrackPointEntity::class.java).count())
            assertEquals(0L, store.boxFor(CardioSessionEventEntity::class.java).count())
        }
    }
    @Test fun `merging interrupted foreign owner cannot strand existing interrupted session`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
            val repo = CardioRepository(store)
            repo.prepare(CardioSport.RUN, clock(0), "foreign")
            repo.command(CardioCommand("foreign", "start", CardioCommandType.START, clock(0)))
            repo.command(CardioCommand("foreign", "interrupt", CardioCommandType.INTERRUPT, clock(30000)))
            val incoming = backups.exportDatabase()
            repo.delete("foreign")
            repo.prepare(CardioSport.RUN, clock(40000), "local")
            repo.command(CardioCommand("local", "start", CardioCommandType.START, clock(40000)))
            repo.appendSamples("local", listOf(
                CardioRouteSample(0.0, 0.0, 2.0, clock(40000).timestampEpochMs, 40000, 1),
            ), clock(40000))
            repo.command(CardioCommand("local", "interrupt", CardioCommandType.INTERRUPT, clock(50000)))
            val before = backups.exportDatabase()
            for (mode in listOf("merge", "append")) {
                val preview = backups.previewRestore(incoming.toString(), mode)
                assertFalse(preview.preview.valid)
                assertTrue(preview.preview.reason.orEmpty().contains("one unfinished cardio"))
                assertThrows(IllegalArgumentException::class.java) { runBlocking { backups.runConfirmedImport(incoming.toString(), mode) } }
                assertEquals(backupFingerprint(before), backupFingerprint(backups.exportDatabase()))
                assertEquals("local", repo.active()!!.sessionUid)
            }
            // Existing interrupted ownership does not block harmless completed history imports.
            val terminal = CardioSessionEntity().apply { uid = "completed-foreign"; status = "COMPLETED" }
            incoming.put("cardio", CardioBackupCodec.encode(listOf(terminal), emptyList(), emptyList()))
            val replacement = backups.previewRestore(incoming.toString(), "replace")
            assertThrows(IllegalStateException::class.java) {
                runBlocking { backups.runConfirmedImport(incoming.toString(), "replace", replacement.databaseFingerprint) }
            }
            assertEquals(backupFingerprint(before), backupFingerprint(backups.exportDatabase()))
            assertTrue(backups.previewRestore(incoming.toString(), "merge").preview.valid)
            backups.runConfirmedImport(incoming.toString(), "merge")
            assertEquals("local", repo.active()!!.sessionUid)
            assertEquals(1, repo.points("local").size)
            assertEquals(2L, store.boxFor(CardioSessionEntity::class.java).count())
        }
    }

    @Test fun `multiple incoming owners fail replace before any local history changes`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val backups = ImportExportRepository(store, temporary.newFolder(), appearanceBackupStore = null)
            completed(CardioRepository(store))
            val before = backups.exportDatabase()
            val incoming = JSONObject(before.toString()).put("cardio", CardioBackupCodec.encode(
                listOf("a", "b").map { uid -> CardioSessionEntity().apply { this.uid = uid; status = "INTERRUPTED" } }, emptyList(), emptyList()))
            val impact = backups.previewRestore(incoming.toString(), "replace")
            assertFalse(impact.preview.valid)
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { backups.runConfirmedImport(incoming.toString(), "replace", impact.databaseFingerprint) }
            }
            assertEquals(backupFingerprint(before), backupFingerprint(backups.exportDatabase()))
            assertEquals("route", store.boxFor(CardioSessionEntity::class.java).all.single().uid)
        }
    }

}
