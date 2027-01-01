package com.ironlog.app.data.objectbox

import android.content.Context
import io.objectbox.BoxStore

/**
 * ObjectBox store — singleton gateway to the on-device database.
 * Initialised once in IronLogApplication and shared across all repositories.
 */
internal const val IRONLOG_DB_MAX_SIZE_KIB = 2L * 1024 * 1024

object ObjectBox {
    lateinit var filesDirectory: java.io.File
        private set
    lateinit var store: BoxStore
        private set

    @Synchronized
    fun init(context: Context) {
        if (::store.isInitialized) return
        val appCtx = context.applicationContext
        filesDirectory = appCtx.filesDir
        // A killed preview has no pending worker. Its private staging files can be reclaimed.
        java.io.File(filesDirectory, "restore-staging").listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("route-") }
            .forEach { it.deleteRecursively() }
        // Never turn an initialization failure into silent data loss. Schema migrations must
        // preserve the stable IDs in objectbox-models/default.json; disk/corruption failures
        // are surfaced to the caller so recovery can be explicit and backup-aware.
        store = MyObjectBox.builder()
            .androidContext(appCtx)
            .name("ironlog_objectbox")
            // An atomic replace retains the old pages until the new snapshot commits.
            .maxSizeInKByte(IRONLOG_DB_MAX_SIZE_KIB)
            .build()
        // Pooled DB threads release this store's per-thread readers after each task (CLAUDE-PHONE-009).
        ObjectBoxThreads.register(store)
    }
}
