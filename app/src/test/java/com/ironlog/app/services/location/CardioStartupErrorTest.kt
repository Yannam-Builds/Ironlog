package com.ironlog.app.services.location

import org.junit.Assert.*
import org.junit.Test

class CardioStartupErrorTest {
    @Test fun `startup failure stays visible only to its attempted session after service ownership ends`() {
        val failed = CardioServiceState(ownerUid = null, failedOwnerUid = "attempt", error = "Could not prepare recording")
        assertEquals("Could not prepare recording", cardioServiceErrorForSession(failed, "attempt"))
        assertNull(cardioServiceErrorForSession(failed, "unrelated"))
        assertEquals("GPS unavailable", cardioServiceErrorForSession(CardioServiceState(ownerUid = "live", error = "GPS unavailable"), "live"))
    }
}
