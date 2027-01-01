package com.ironlog.app.services

import com.ironlog.app.data.export.BackupLimitExceededException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val AUTO_BACKUP_ERROR_KEY = "last_auto_backup_error"

/** Never render persisted exception messages: they can contain file paths or private data. */
internal fun autoBackupErrorMessage(code: String?): String? = when {
    code.isNullOrBlank() -> null
    code == "export_limit" -> "Auto backup could not finish because your data exceeds the supported backup size. Your existing copies are still available."
    else -> "Auto backup could not finish. Your existing copies are still available. Please try again later."
}

internal enum class AutoBackupAttempt { SUCCESS, RETRY, FAILURE }

/** Kept independent of WorkManager so failure and cancellation behavior can be exercised on JVM. */
internal suspend fun runAutoBackupAttempt(
    attemptCount: Int,
    onFailure: suspend (String) -> Unit,
    operation: suspend () -> Unit,
): AutoBackupAttempt = try {
    operation()
    AutoBackupAttempt.SUCCESS
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    val limitExceeded = error is BackupLimitExceededException
    try {
        onFailure(if (limitExceeded) "export_limit" else "write_failed")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // A full disk or unavailable database can also prevent recording the failure.
        // Keep the original retry/failure decision so reporting cannot disable retries.
    }
    if (limitExceeded || attemptCount >= 3) AutoBackupAttempt.FAILURE else AutoBackupAttempt.RETRY
}

/** Only a fully written, flushed sibling becomes discoverable under the final JSON name. */
internal suspend fun writeAutoBackupAtomically(
    destination: File,
    payload: String,
    writer: suspend (File, String) -> Unit = { file, text ->
        FileOutputStream(file).use { stream ->
            val buffered = stream.bufferedWriter(Charsets.UTF_8)
            buffered.write(text)
            buffered.flush()
            stream.fd.sync()
        }
    },
) {
    currentCoroutineContext().ensureActive()
    val directory = requireNotNull(destination.parentFile)
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Backup directory unavailable")
    val temporary = File.createTempFile(".${destination.name}.", ".tmp", directory)
    try {
        writer(temporary, payload)
        currentCoroutineContext().ensureActive()
        if (destination.exists() || !temporary.renameTo(destination)) {
            throw IOException("Could not commit backup")
        }
    } finally {
        temporary.delete()
    }
}

internal fun completedAutoBackups(directory: File): List<File> = directory.listFiles().orEmpty()
    .filter { it.isFile && it.name.startsWith("ironlog_backup_auto_") && it.extension.equals("json", true) }
    .sortedByDescending { it.lastModified() }
