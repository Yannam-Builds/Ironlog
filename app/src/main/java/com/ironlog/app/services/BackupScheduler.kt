package com.ironlog.app.services

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ironlog.app.data.repository.SettingsRepository
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

object BackupScheduler {
    private const val BACKUP_WORK_NAME = "ironlog_auto_backup"

    internal suspend fun reconcile(context: Context, settings: SettingsRepository = SettingsRepository()) =
        reconcileAutoBackupSchedule(settings, { hour, minute -> scheduleDaily(context, hour, minute) }, { cancel(context) })

    suspend fun scheduleDaily(context: Context, hour: Int, minute: Int) {
        val req = PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelay(hour, minute), TimeUnit.MILLISECONDS)
            .build()
        val workManager = WorkManager.getInstance(context)
        awaitOperation(workManager.enqueueUniquePeriodicWork(
            BACKUP_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            req,
        ))
    }

    suspend fun cancel(context: Context) {
        val workManager = WorkManager.getInstance(context)
        awaitOperation(workManager.cancelUniqueWork(BACKUP_WORK_NAME))
    }

    private fun initialDelay(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)
    }

    private suspend fun awaitOperation(operation: Operation) {
        awaitBackupScheduleOperation(WORK_MANAGER_OPERATION_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val future = operation.result
                future.addListener(
                    {
                        if (continuation.isActive) {
                            continuation.resumeWith(runCatching {
                                future.get()
                                Unit
                            })
                        }
                    },
                    DIRECT_EXECUTOR,
                )
                continuation.invokeOnCancellation { future.cancel(true) }
            }
        }
    }

    private val DIRECT_EXECUTOR = Executor { command -> command.run() }
    private const val WORK_MANAGER_OPERATION_TIMEOUT_MS = 10_000L
}

internal suspend fun awaitBackupScheduleOperation(timeoutMillis: Long, operation: suspend () -> Unit) {
    checkNotNull(withTimeoutOrNull(timeoutMillis) { operation() }) { "Timed out applying the automatic backup schedule" }
}

internal suspend fun reconcileAutoBackupSchedule(
    settings: SettingsRepository, schedule: suspend (Int, Int) -> Unit, cancel: suspend () -> Unit,
) {
    if (settings.getBoolean("auto_backup_enabled", false)) {
        val hour = settings.getString("auto_backup_hour")?.toIntOrNull() ?: 3
        val minute = settings.getString("auto_backup_minute")?.toIntOrNull() ?: 0
        schedule(hour, minute)
    } else {
        cancel()
    }
}
