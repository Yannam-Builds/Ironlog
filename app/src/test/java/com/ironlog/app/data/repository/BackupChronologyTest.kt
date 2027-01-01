package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.MyObjectBox
import com.ironlog.app.data.objectbox.WorkoutEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupChronologyTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun payload(completedAt: String) = """{"type":"ironlog_watermelon_export","version":1,"data":{"workouts":[{"id":"imported","status":"completed","started_at":2000,"completed_at":$completedAt}]}}"""

    @Test fun `reversed completion cannot pass preview`() {
        val preview = ImportExportRepository().previewImportPayload(payload("1000"))
        assertFalse(preview.valid)
        assertTrue(preview.errors.any { it.contains("completed_at") })
    }

    @Test fun `unknown and equal completion timestamps retain legacy compatibility`() {
        listOf("null", "2000").forEach { completed ->
            val preview = ImportExportRepository().previewImportPayload(payload(completed))
            assertTrue(preview.errors.toString(), preview.valid)
        }
    }

    @Test fun `reversed chronology cannot mutate a nonempty store in either restore mode`() = runBlocking {
        val store = MyObjectBox.builder().directory(temporary.newFolder("db")).build()
        try {
            val box = store.boxFor(WorkoutEntity::class.java)
            box.put(WorkoutEntity().apply { uid = "retained"; status = "completed"; startedAt = 1000; completedAt = 2000 })
            val repository = ImportExportRepository(store, temporary.newFolder("recovery"))
            listOf("merge", "replace").forEach { mode ->
                val preview = repository.previewRestore(payload("1000"), mode)
                assertTrue("Invalid $mode must fail before writes", runCatching {
                    repository.runConfirmedImport(payload("1000"), mode, preview.databaseFingerprint)
                }.isFailure)
                assertEquals(listOf("retained"), box.all.map { it.uid })
                assertEquals(2000L, box.all.single().completedAt)
            }
        } finally { store.closeThreadResources(); store.close() }
    }
}
