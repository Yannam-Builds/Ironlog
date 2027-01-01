package com.ironlog.app.data.export

/** A bounded export is refused before a backup file is published. Never include private values. */
class BackupLimitExceededException : IllegalArgumentException(
    "This backup is too large to restore safely. No backup file was created. Your data remains on this device."
)
