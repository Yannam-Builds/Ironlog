package com.ironlog.app.data.objectbox

import io.objectbox.BoxStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Same-thread ObjectBox resource ownership (CLAUDE-PHONE-009).
 *
 * ObjectBox caches a read transaction per thread for implicit reads (Box.get/query without an explicit
 * transaction). When a pooled thread such as a Dispatchers.IO worker later retires, the finalizer aborts that
 * transaction on FinalizerDaemon and logs "Aborting a read transaction in a non-creator thread". ObjectBox's
 * supported fix is BoxStore.closeThreadResources() on the owning thread after each unit of work; its own
 * ObjectBoxThreadPoolExecutor does exactly this in afterExecute (objectbox-java 5.4.2, issue #1190).
 *
 * [DatabaseIo] applies the same rule for every registered store: each coroutine segment is one executor task,
 * and afterExecute runs on that same worker thread after the segment finishes. Transaction lambdas are not
 * suspending, so no transaction can be open across a segment boundary when cleanup runs.
 */
object ObjectBoxThreads {
    private val stores = CopyOnWriteArraySet<BoxStore>()

    fun register(store: BoxStore) { stores += store }
    fun unregister(store: BoxStore) { stores -= store }

    internal fun isRegistered(store: BoxStore): Boolean = store in stores

    /** Test seam: observes which thread performed a release. Never set in production. */
    @Volatile internal var releaseObserver: ((Thread) -> Unit)? = null

    /** Releases the calling thread's cached ObjectBox resources for every open registered store. */
    fun releaseCurrentThread() {
        for (store in stores) {
            if (store.isClosed) { stores -= store; continue }
            try { store.closeThreadResources() } catch (_: IllegalStateException) { /* store closed concurrently */ }
        }
        releaseObserver?.invoke(Thread.currentThread())
    }

    private val poolSize = (Runtime.getRuntime().availableProcessors() * 2).coerceIn(4, 16)
    private val threadIds = AtomicInteger()
    private val factory = ThreadFactory { task ->
        Thread(task, "ironlog-db-${threadIds.incrementAndGet()}").apply { isDaemon = true }
    }

    /** Exposed for lifecycle tests; production code uses [DatabaseIo]. */
    internal val executor: ThreadPoolExecutor = object : ThreadPoolExecutor(
        poolSize, poolSize, 30L, TimeUnit.SECONDS, LinkedBlockingQueue(), factory,
    ) {
        override fun afterExecute(r: Runnable?, t: Throwable?) {
            super.afterExecute(r, t)
            releaseCurrentThread()
        }
    }.apply { allowCoreThreadTimeOut(true) }

    val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()
}

/** Use instead of Dispatchers.IO for any work that reads or writes ObjectBox. */
val DatabaseIo: CoroutineDispatcher get() = ObjectBoxThreads.dispatcher

/** For plain threads that touch ObjectBox: run [block] and release this thread's cached resources afterwards. */
inline fun <T> withObjectBoxThreadRelease(block: () -> T): T =
    try { block() } finally { ObjectBoxThreads.releaseCurrentThread() }
