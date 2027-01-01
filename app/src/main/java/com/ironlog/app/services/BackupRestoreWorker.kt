package com.ironlog.app.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ironlog.app.data.export.MAX_JSON_BACKUP_DOCUMENT_BYTES
import com.ironlog.app.data.export.readUtf8Document
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.data.repository.ImportPreview
import com.ironlog.app.data.repository.RestoreImpact
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Restarts validation from the private source after process loss. The receipt prevents double commits. */
class BackupRestoreWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val source = sourceFile(applicationContext, id)
        val repository = ImportExportRepository()
        val stop = cancellationFile(applicationContext, id)
        fun checkStop() {
            if (stop.isFile) throw RestoreStoppedException()
        }
        var nextStopCheck = 0L
        try {
            val restore = AutoBackupMutationCoordinator.runSerialized {
                val committed = repository.completedRestore(id.toString()) ?: repository.runConfirmedImport(
                    source.inputStream().use { readUtf8Document(it, MAX_JSON_BACKUP_DOCUMENT_BYTES, "Backup") },
                    mode = requireNotNull(inputData.getString("mode")),
                    expectedDatabaseFingerprint = requireNotNull(inputData.getString("fingerprint")),
                    trustedRecoveryFile = inputData.getString("recovery")?.let(::File),
                    restoreJobId = id.toString(),
                    keepExistingCardio = inputData.getBoolean("keepExistingCardio", false),
                    onPhase = { phase ->
                        checkStop()
                        setProgressAsync(workDataOf("phase" to phase))
                    },
                    checkStop = {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now >= nextStopCheck) {
                            nextStopCheck = now + 150L
                            checkStop()
                        }
                    },
                )
                try {
                    BackupScheduler.reconcile(applicationContext)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    timber.log.Timber.w(error, "Could not reconcile automatic backups after restore")
                    // Retry the schedule without importing again once the restore receipt is durable.
                    return@runSerialized null
                }
                committed
            } ?: return@withContext Result.retry()
            source.delete()
            stop.delete()
            runCatching { com.ironlog.app.widget.WidgetUpdateWorker.enqueueOneTime(applicationContext) }
            Result.success(
                workDataOf(
                    "workouts" to restore.workouts,
                    "sets" to restore.sets,
                    "snapshot" to restore.recoverySnapshot,
                )
            )
        } catch (cancelled: CancellationException) {
            // WorkManager also cancels a worker when the system stops it. Keep its source for retry.
            throw cancelled
        } catch (failure: Exception) {
            source.delete()
            stop.delete()
            Result.failure(workDataOf("error" to (failure.message ?: "Could not restore backup").take(480)))
        }
    }

    companion object {
        internal const val WORK_NAME = "ironlog-backup-restore"

        suspend fun enqueue(
            context: Context, payload: String, impact: RestoreImpact, recovery: File?, keepExistingCardio: Boolean,
        ): UUID =
            withContext(Dispatchers.IO) {
                val request = OneTimeWorkRequestBuilder<BackupRestoreWorker>()
                    .setInputData(workDataOf(
                        "mode" to impact.mode,
                        "keepExistingCardio" to keepExistingCardio,
                        "fingerprint" to impact.databaseFingerprint,
                        "recovery" to recovery?.absolutePath,
                    )).build()
                val work = WorkManager.getInstance(context)
                val source = sourceFile(context, request.id)
                check(source.parentFile?.mkdirs() == true || source.parentFile?.isDirectory == true)
                try {
                    FileOutputStream(source).use { file ->
                        val writer = OutputStreamWriter(file, Charsets.UTF_8)
                        writer.write(payload)
                        writer.flush()
                        file.fd.sync()
                    }
                    work.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request).result.get()
                    check(work.getWorkInfoById(request.id).get() != null) {
                        "A restore is already in progress."
                    }
                } catch (failure: Exception) {
                    if (work.getWorkInfoById(request.id).get() == null) source.delete()
                    throw failure
                }
                request.id
            }

        internal fun summary(data: androidx.work.Data): ImportPreview = ImportPreview(
            valid = true,
            workouts = data.getInt("workouts", 0),
            sets = data.getInt("sets", 0),
            recoverySnapshot = data.getString("snapshot"),
        )

        internal suspend fun requestStop(context: Context, id: UUID) = withContext(Dispatchers.IO) {
            val work = WorkManager.getInstance(context).getWorkInfoById(id).get()
            if (work != null && !work.state.isFinished) {
                val flag = cancellationFile(context, id)
                check(flag.createNewFile() || flag.isFile) { "Could not request restore cancellation" }
            }
        }

        private fun cancellationFile(context: Context, id: UUID): File =
            File(sourceFile(context, id).parentFile, "$id.cancel")

        private fun sourceFile(context: Context, id: UUID): File =
            File(File(context.noBackupFilesDir, "restore-jobs"), "$id.json")
    }
}

private class RestoreStoppedException : IllegalStateException("Restore stopped. Your existing data was kept.")
