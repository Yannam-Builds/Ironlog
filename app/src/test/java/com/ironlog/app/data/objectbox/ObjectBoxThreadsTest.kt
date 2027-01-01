package com.ironlog.app.data.objectbox

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * CLAUDE-PHONE-009 lifecycle checks. Host JVM only: the Android finalizer warning itself cannot be reproduced
 * here, so these tests prove the ownership boundary (cleanup on the SAME worker thread after each task, with
 * exceptions and cancellation) rather than the absence of the phone log line.
 */
class ObjectBoxThreadsTest {
    @get:Rule val temporary = TemporaryFolder()

    @After fun clearObserver() { ObjectBoxThreads.releaseObserver = null }

    @Test fun `every database task releases resources on the thread that ran it`() = runBlocking {
        val ran = Collections.synchronizedList(mutableListOf<Thread>())
        val released = Collections.synchronizedList(mutableListOf<Thread>())
        ObjectBoxThreads.releaseObserver = { released += it }
        (1..40).map { async(DatabaseIo) { ran += Thread.currentThread(); Thread.sleep(2) } }.awaitAll()
        withTimeout(5_000) { while (released.size < ran.size) delay(5) }
        assertTrue(ran.all { it.name.startsWith("ironlog-db-") })
        // Each task is followed by a release on its own thread; no release happens on a foreign thread.
        assertTrue(released.toSet().containsAll(ran.toSet()))
        assertTrue(released.all { it.name.startsWith("ironlog-db-") })
    }

    @Test fun `exceptions propagate and the worker is still released`() = runBlocking {
        val released = CountDownLatch(1)
        lateinit var worker: Thread
        ObjectBoxThreads.releaseObserver = { if (it === worker) released.countDown() }
        try {
            withContext(DatabaseIo) { worker = Thread.currentThread(); error("boom") }
            fail("expected exception")
        } catch (expected: IllegalStateException) {
            assertEquals("boom", expected.message)
        }
        assertTrue(released.await(5, TimeUnit.SECONDS))
    }

    @Test fun `cancellation propagates through the database dispatcher`() = runBlocking {
        val started = CountDownLatch(1)
        var cancelled = false
        val job = launch(DatabaseIo) {
            try { started.countDown(); delay(10_000) } catch (e: CancellationException) { cancelled = true; throw e }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        job.cancel(); job.join()
        assertTrue(cancelled)
    }

    @Test fun `implicit reads on many short tasks keep results and the store closes cleanly`() = runBlocking {
        val store = MyObjectBox.builder().directory(temporary.newFolder("db-threads")).build()
        ObjectBoxThreads.register(store)
        try {
            val box = store.boxFor(AppSettingEntity::class.java)
            box.put((1..20).map { i -> AppSettingEntity().apply { key = "k$i"; value = "$i"; valueType = "string"; updatedAt = i.toLong() } })
            // Box.count()/get() without an explicit transaction use the per-thread cached reader.
            val counts = (1..60).map { async(DatabaseIo) { box.count() } }.awaitAll()
            assertTrue(counts.all { it == 20L })
            val keys = withContext(DatabaseIo) { store.callInReadTx { box.all.map { it.key }.toSet() } }
            assertEquals((1..20).map { "k$it" }.toSet(), keys)
        } finally {
            store.close()
        }
        assertTrue(store.isClosed)
        ObjectBoxThreads.releaseCurrentThread() // closed stores are skipped and dropped, never touched
        assertFalse(ObjectBoxThreads.isRegistered(store))
    }

    @Test fun `plain threads release after their block, including on failure`() {
        val released = CountDownLatch(1)
        val thread = Thread {
            runCatching { withObjectBoxThreadRelease { error("fail inside block") } }
        }
        ObjectBoxThreads.releaseObserver = { if (it === thread) released.countDown() }
        thread.start(); thread.join(5_000)
        assertTrue(released.await(1, TimeUnit.SECONDS))
    }
}
