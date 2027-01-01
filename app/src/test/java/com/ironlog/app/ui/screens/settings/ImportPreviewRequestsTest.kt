package com.ironlog.app.ui.screens.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ImportPreviewRequestsTest {
    @Test
    fun `older parse cannot publish after a newer pick finishes`() = runTest {
        val requests = ImportPreviewRequests()
        val first = requests.begin("strong_csv", "kg")
        val release = CompletableDeferred<Unit>()
        var published = ""
        val oldJob = launch {
            release.await()
            if (requests.isCurrent(first, "strong_csv", "kg")) published = "old"
        }
        val second = requests.begin("strong_csv", "kg")
        if (requests.isCurrent(second, "strong_csv", "kg")) published = "new"
        release.complete(Unit)
        oldJob.join()
        assertEquals("new", published)
        assertFalse(requests.owns(first))
        assertTrue(requests.owns(second))
    }

    @Test
    fun `changed source or units and explicit invalidation reject late results`() {
        val requests = ImportPreviewRequests()
        val request = requests.begin("hevy_csv", "lbs")
        assertEquals("lbs", request.weightUnit)
        assertEquals("hevy_csv", request.source)
        assertFalse(requests.isCurrent(request, "hevy_csv", "kg"))
        assertFalse(requests.isCurrent(request, "strong_csv", "lbs"))
        requests.invalidate()
        assertFalse(requests.isCurrent(request, "hevy_csv", "lbs"))
    }
}
