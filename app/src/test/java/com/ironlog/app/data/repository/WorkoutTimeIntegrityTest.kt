package com.ironlog.app.data.repository

import com.ironlog.app.data.model.WorkoutMetadataInput
import com.ironlog.app.data.objectbox.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutTimeIntegrityTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun scenario(block: suspend (io.objectbox.BoxStore, WorkoutRepository) -> Unit) = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            ObjectBoxThreads.register(store)
            try {
                block(store, WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store))
            } finally {
                store.closeThreadResources()
                ObjectBoxThreads.unregister(store)
            }
        }
    }

    @Test fun dateAndDurationEditsKeepBothMetadataPathsConsistent() = scenario { store, repo ->
        val box = store.boxFor(WorkoutEntity::class.java)
        box.put(WorkoutEntity().apply {
            uid = "day"; status = "completed"; startedAt = 1000; durationSeconds = 30; completedAt = 32000
        })
        val history = HistoryRepository(store)
        assertEquals(32000L, history.updateWorkout("day", notes = "keep", updateNotes = true).completedAt)
        assertEquals(130000L, history.updateWorkout("day", startedAt = 100000).completedAt)
        assertEquals(160000L, repo.updateWorkoutMetadata("day", WorkoutMetadataInput(durationSeconds = 60)).completedAt)
        assertEquals(61000L, repo.updateWorkoutMetadata("day", WorkoutMetadataInput(startedAt = 1000)).completedAt)
        assertTrue(runCatching { history.updateWorkout("day", startedAt = Long.MAX_VALUE) }.isFailure)
        assertEquals(1000L, box.all.single().startedAt)
    }

    @Test fun clockRollbackDuringCompletionOrDiscardCannotInvalidateBackup() = scenario { store, repo ->
        val start = System.currentTimeMillis() + 600000
        for (key in listOf("complete", "discard")) {
            store.boxFor(WorkoutEntity::class.java).put(WorkoutEntity().apply {
                uid = key; status = "active"; startedAt = start
            })
            val row = if (key == "complete") repo.completeWorkout(key, durationSecondsOverride = 45)
                else repo.abandonWorkout(key)
            assertEquals(if (key == "complete") start + 45000 else start, row.completedAt)
        }
        val backup = ImportExportRepository(store, temporary.newFolder())
        assertTrue(backup.previewImportPayload(backup.exportDatabase().toString()).replacementSafe)
    }

    @Test fun oldLocalInversionIsPortableWithoutEditingOriginalOrRelaxingImportChecks() = scenario { store, _ ->
        val box = store.boxFor(WorkoutEntity::class.java)
        box.put(WorkoutEntity().apply {
            uid = "legacy"; name = "Press"; status = "completed"; durationSeconds = 90
            startedAt = 20000; completedAt = 10000; notes = "keep"
        })
        val backup = ImportExportRepository(store, temporary.newFolder())
        val exported = backup.exportDatabase()
        assertEquals(10000L, box.all.single().completedAt)
        val preview = backup.previewImportPayload(exported.toString())
        assertTrue(preview.errors.toString(), preview.replacementSafe)
        assertTrue(preview.warnings.any { it.contains("finish time") })
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { destination ->
            val receiver = ImportExportRepository(destination, temporary.newFolder())
            receiver.runConfirmedImport(exported.toString(), "merge")
            val row = destination.boxFor(WorkoutEntity::class.java).all.single()
            assertEquals(110000L, row.completedAt)
            assertEquals("keep", row.notes)
            destination.closeThreadResources()
        }
    }
}
