package com.ironlog.app.navigation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingNavigationContractTest {
    @Test fun `notification Tabs route selects existing Home tab instead of pushing Tabs`() {
        assertEquals(0, pendingTabIndex("Tabs"))
        assertEquals(0, pendingTabIndex("Home"))
        assertEquals(1, pendingTabIndex("Plans"))
        assertNull(pendingTabIndex("RecoveryMap"))
    }

    @Test fun `external pending routes are allowlisted before navigation`() {
        assertTrue(isAllowedPendingStackRoute("BodyWeight"))
        assertTrue(isAllowedPendingStackRoute("ActiveWorkout/synthetic-day"))
        assertFalse(isAllowedPendingStackRoute("UnknownRoute"))
        assertFalse(isAllowedPendingStackRoute("ActiveWorkout/"))
        assertFalse(isAllowedPendingStackRoute("ActiveWorkout/day?redirect=Settings"))
        assertFalse(isAllowedPendingStackRoute("../../Settings"))
        assertTrue(isAllowedPendingRoute("Stats"))
        assertTrue(isAllowedPendingRoute("statusWindow"))
        assertFalse(isAllowedPendingRoute("made-up-destination"))
    }

    @Test fun `supported cardio pending routes include walking and reject malformed segments`() {
        for (sport in listOf("RUN", "BIKE", "WALK")) {
            assertTrue(isAllowedPendingRoute("CardioRecording/$sport/session-123"))
            assertTrue(isAllowedPendingRoute("CardioRecording/$sport/session-123?discard=true"))
            assertTrue(isAllowedPendingRoute("CardioRecording/$sport/session-123?discard=false"))
        }
        for (route in listOf("CardioRecording/SWIM/session", "CardioRecording/walk/session",
            "CardioRecording/WALK/", "CardioRecording/WALK/a/b", "CardioRecording/WALK/a#fragment",
            "CardioRecording/WALK/a?discard=yes", "CardioRecording/WALK/a?redirect=Settings",
            "CardioRecording/WALK/%ZZ", "CardioRecording/WALK/%", "CardioDetail/%0Z",
            "CardioRecording/WALK/" + "a".repeat(768))) {
            assertFalse(route, isAllowedPendingRoute(route))
        }
    }

    @Test fun `encoded imported cardio UIDs retain punctuation unicode and full decoded length`() {
        fun encode(uid: String) = java.net.URLEncoder.encode(uid, "UTF-8").replace("+", "%20")
        for (uid in listOf("session!", "session'()*", "é".repeat(128),
            "界".repeat(256), "x" + " ".repeat(255), "a/b?c#d", "plus+sign")) {
            val encoded = encode(uid)
            assertTrue(uid, isAllowedPendingRoute("CardioRecording/WALK/$encoded"))
            assertTrue(uid, isAllowedPendingRoute("CardioDetail/$encoded"))
        }
        assertTrue(isAllowedPendingRoute("CardioRecording/WALK/session!'()*"))
        // Uri.decode keeps '+' literal; it is not a form-encoded blank UID.
        assertTrue(isAllowedPendingRoute("CardioDetail/+"))
        for (segment in listOf("%20".repeat(256), "%20", "a".repeat(257),
            encode("é".repeat(257)), "%", "%2", "%GG", "a/b", "a?x=y", "a#b")) {
            assertFalse(segment, isAllowedPendingRoute("CardioRecording/WALK/$segment"))
            assertFalse(segment, isAllowedPendingRoute("CardioDetail/$segment"))
        }
        assertFalse(isAllowedPendingRoute("CardioDetail/session?discard=true"))
    }

    @Test fun `nested destination is revealed only after durable pending route write`() = runTest {
        val allowWrite = CompletableDeferred<Unit>()
        var persisted: String? = null
        var revealed = false
        val operation = async {
            persistPendingRouteAndRevealTabs(
                route = "Plans",
                persist = { route -> allowWrite.await(); persisted = route },
                revealTabs = { revealed = true },
            )
        }

        runCurrent()
        assertFalse(revealed)
        allowWrite.complete(Unit)
        operation.await()
        assertEquals("Plans", persisted)
        assertTrue(revealed)
    }
}
