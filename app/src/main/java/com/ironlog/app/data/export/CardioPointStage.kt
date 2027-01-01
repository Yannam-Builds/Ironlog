package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.CardioTrackPointEntity
import com.ironlog.app.data.objectbox.CardioTrackPointEntity_
import com.ironlog.app.data.objectbox.IRONLOG_DB_MAX_SIZE_KIB
import com.ironlog.app.data.objectbox.MyObjectBox
import io.objectbox.Box
import io.objectbox.BoxStore
import io.objectbox.query.QueryBuilder
import java.io.Closeable
import java.io.File
import java.nio.file.Files

/** A disposable store. The live store is touched only inside the caller's final transaction. */
internal class CardioPointStage private constructor(
    private val folder: File,
    private val store: BoxStore,
) : Closeable {
    private val box = store.boxFor(CardioTrackPointEntity::class.java)
    var bootNumbers: Map<Int, Int> = emptyMap()
    private var keepOnClose = false

    fun preserveForRestart() { keepOnClose = true }

    fun load(read: ((CardioTrackPointEntity) -> Unit) -> Unit) {
        val batch = ArrayList<CardioTrackPointEntity>(BATCH_SIZE)
        val committed = box.count()
        var index = 0L
        read { point ->
            if (index++ >= committed) {
                batch.add(point)
                if (batch.size == BATCH_SIZE) flush(batch, box)
            }
        }
        require(index >= committed) { "The saved restore progress does not match the backup." }
        flush(batch, box)
    }

    fun countMissingFrom(visit: ((String) -> Unit) -> Unit): Int {
        var missing = 0
        store.runInReadTx {
            box.query(CardioTrackPointEntity_.identity.equal("", QueryBuilder.StringOrder.CASE_SENSITIVE)).build().use { query ->
                visit { identity ->
                    query.setParameter(CardioTrackPointEntity_.identity, identity)
                    if (query.findFirstId() == 0L) missing++
                }
            }
        }
        return missing
    }

    fun forEachInRouteOrder(sessionIds: Set<String>, consume: (CardioTrackPointEntity) -> Unit) {
        val condition = CardioTrackPointEntity_.sessionUid.equal("", QueryBuilder.StringOrder.CASE_SENSITIVE)
        store.runInReadTx {
            box.query(condition).order(CardioTrackPointEntity_.sequence).build().use { query ->
                for (sessionUid in sessionIds) {
                    query.setParameter(CardioTrackPointEntity_.sessionUid, sessionUid)
                    query.forEach { consume(it) }
                }
            }
        }
    }

    fun copyTo(destination: Box<CardioTrackPointEntity>, skipSessions: Set<String>, checkCancelled: () -> Unit) {
        val batch = ArrayList<CardioTrackPointEntity>(BATCH_SIZE)
        box.query().order(CardioTrackPointEntity_.objectBoxId).build().use { query ->
            query.forEach { row ->
                if (row.sessionUid in skipSessions) return@forEach
                row.objectBoxId = 0
                row.bootCount = bootNumbers.getValue(row.bootCount)
                batch.add(row)
                if (batch.size == BATCH_SIZE) {
                    checkCancelled()
                    flush(batch, destination)
                }
            }
        }
        checkCancelled()
        flush(batch, destination)
    }

    override fun close() {
        try {
            store.closeThreadResources()
            store.close()
        } finally {
            if (!keepOnClose) folder.deleteRecursively()
        }
    }

    companion object {
        private const val BATCH_SIZE = 1024

        fun create(parent: File, job: java.util.UUID? = null): CardioPointStage {
            Files.createDirectories(parent.toPath())
            val folder = if (job == null) Files.createTempDirectory(parent.toPath(), "route-").toFile()
                else File(parent, "job-$job").also { Files.createDirectories(it.toPath()) }
            try {
                val store = MyObjectBox.builder().directory(folder).maxSizeInKByte(IRONLOG_DB_MAX_SIZE_KIB).build()
                return CardioPointStage(folder, store)
            } catch (failure: Throwable) {
                folder.deleteRecursively()
                throw failure
            }
        }

        private fun flush(batch: MutableList<CardioTrackPointEntity>, destination: Box<CardioTrackPointEntity>) {
            if (batch.isEmpty()) return
            destination.put(batch)
            batch.clear()
        }
    }
}
