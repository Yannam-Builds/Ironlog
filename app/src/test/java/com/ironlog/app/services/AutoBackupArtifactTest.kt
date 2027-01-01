package com.ironlog.app.services

import com.ironlog.app.data.export.BackupLimitExceededException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutoBackupArtifactTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun backupScheduleTimeoutIsRetryableAndOuterCancellationPropagates() = runTest {
        val localTimeout = runCatching { awaitBackupScheduleOperation(10) { awaitCancellation() } }.exceptionOrNull()
        assertTrue(localTimeout is IllegalStateException)
        val callerCancellation = runCatching {
            withTimeout(10) { awaitBackupScheduleOperation(20) { awaitCancellation() } }
        }.exceptionOrNull()
        assertTrue(callerCancellation is TimeoutCancellationException)
    }

    @Test fun failedWriterNeverPublishesPartialJson() = runBlocking {
        val directory = temporary.newFolder()
        val destination = File(directory, "ironlog_backup_auto_failed.json")
        var failure: String? = null
        val outcome = runAutoBackupAttempt(0, { failure = it }) {
            writeAutoBackupAtomically(destination, "complete") { file, _ ->
                file.writeText("partial")
                throw IOException("private/path must not reach the setting")
            }
        }
        assertEquals(AutoBackupAttempt.RETRY, outcome)
        assertEquals("write_failed", failure)
        assertFalse(destination.exists())
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    @Test fun cancellationPropagatesWithoutRetryOrPartialFile() = runBlocking {
        val directory = temporary.newFolder()
        val destination = File(directory, "ironlog_backup_auto_cancelled.json")
        val cancellation = CancellationException("cancelled")
        var failureRecorded = false
        try {
            runAutoBackupAttempt(0, { failureRecorded = true }) {
                writeAutoBackupAtomically(destination, "complete") { file, _ ->
                    file.writeText("partial")
                    throw cancellation
                }
            }
            fail("Cancellation must propagate")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
        assertFalse(failureRecorded)
        assertFalse(destination.exists())
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    @Test fun completeWriteIsPublishedAndTemporaryFilesAreNeverBackupCandidates() = runBlocking {
        val directory = temporary.newFolder()
        val destination = File(directory, "ironlog_backup_auto_complete.json")
        val abandoned = File(directory, "ironlog_backup_auto_interrupted.json.tmp").apply { writeText("partial") }
        writeAutoBackupAtomically(destination, "complete")
        assertEquals("complete", destination.readText())
        assertEquals(listOf(destination), completedAutoBackups(directory))
        assertTrue(abandoned.exists())
    }

    @Test fun existingBackupSurvivesCommitCollision() = runBlocking {
        val directory = temporary.newFolder()
        val destination = File(directory, "ironlog_backup_auto_existing.json").apply { writeText("previous") }
        assertEquals(AutoBackupAttempt.RETRY, runAutoBackupAttempt(0, {}) {
            writeAutoBackupAtomically(destination, "replacement")
        })
        assertEquals("previous", destination.readText())
        assertEquals(listOf(destination), directory.listFiles().orEmpty().toList())
    }

    @Test fun exportLimitIsVisibleAndDoesNotRetry() = runBlocking {
        var failure: String? = null
        assertEquals(AutoBackupAttempt.FAILURE, runAutoBackupAttempt(0, { failure = it }) {
            throw BackupLimitExceededException()
        })
        assertEquals("export_limit", failure)
        assertTrue(requireNotNull(autoBackupErrorMessage(failure)).contains("supported backup size"))
    }

    @Test fun failureSettingWriteCannotMaskRetryOrTerminalFailure() = runBlocking {
        val cannotRecord: suspend (String) -> Unit = { throw IOException("No storage") }
        assertEquals(AutoBackupAttempt.RETRY, runAutoBackupAttempt(0, cannotRecord) {
            throw IOException("Backup write failed")
        })
        assertEquals(AutoBackupAttempt.FAILURE, runAutoBackupAttempt(3, cannotRecord) {
            throw IOException("Backup write failed")
        })
        assertEquals(AutoBackupAttempt.FAILURE, runAutoBackupAttempt(0, cannotRecord) {
            throw BackupLimitExceededException()
        })
    }

    @Test fun cancellationFromFailureSettingWritePropagates() = runBlocking {
        val cancellation = CancellationException("Cancelled while recording failure")
        try {
            runAutoBackupAttempt(0, { throw cancellation }) {
                throw IOException("Backup write failed")
            }
            fail("Cancellation from failure persistence must propagate")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
    }

    @Test fun unknownPersistedFailureCannotExposeRawDetails() {
        assertNull(autoBackupErrorMessage(null))
        assertNull(autoBackupErrorMessage(""))
        val displayed = requireNotNull(autoBackupErrorMessage("/private/path?secret=123"))
        assertFalse(displayed.contains("/private"))
        assertFalse(displayed.contains("secret"))
    }
}
