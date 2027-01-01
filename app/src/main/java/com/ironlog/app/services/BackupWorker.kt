package com.ironlog.app.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.data.repository.SettingsRepository
import java.io.File

/** Native replacement target for AppRegistry.registerHeadlessTask('IronlogBackupTask', ...). */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings by lazy { SettingsRepository() }
        val outcome = runAutoBackupAttempt(
            attemptCount = runAttemptCount,
            onFailure = { code -> settings.setString(AUTO_BACKUP_ERROR_KEY, code) },
        ) {
            // Initialize inside the guarded attempt: database startup failures need retries too.
            val backupSettings = settings
            if (!backupSettings.getBoolean("auto_backup_enabled")) return@runAutoBackupAttempt
            val routeCache = File(applicationContext.cacheDir, "auto-backup-routes")
            val payload = ImportExportRepository().exportDatabase(routeCache = routeCache).toString()
            AutoBackupMutationCoordinator.runSerialized {
                if (!backupSettings.getBoolean("auto_backup_enabled")) return@runSerialized
                val dir = File(applicationContext.filesDir, "backups")
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.US).format(java.util.Date())
                val out = File(dir, "ironlog_backup_auto_$stamp.json")
                writeAutoBackupAtomically(out, payload)
                pruneOldAutoBackups(dir, backupSettings)
                val completedAt = System.currentTimeMillis().toString()
                backupSettings.setString(AUTO_BACKUP_ERROR_KEY, "")
                backupSettings.setString("last_auto_backup_ms", completedAt)
                backupSettings.setString("last_successful_backup_ms", completedAt)
                WorkoutNotificationBridge.cancelReminderAfterDataMutation(applicationContext)
            }
        }
        return when (outcome) {
            AutoBackupAttempt.SUCCESS -> Result.success()
            AutoBackupAttempt.RETRY -> Result.retry()
            AutoBackupAttempt.FAILURE -> Result.failure()
        }
    }

    private suspend fun pruneOldAutoBackups(dir: File, settings: SettingsRepository) {
        if (!settings.getBoolean("auto_backup_enabled")) return
        val keep = settings.getSettingNumber("auto_backup_retention")?.toInt()?.coerceIn(1, 60) ?: 14
        val all = completedAutoBackups(dir)
        all.drop(keep).forEach { runCatching { it.delete() } }
    }
}
