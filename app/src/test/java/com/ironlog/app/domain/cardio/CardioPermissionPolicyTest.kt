package com.ironlog.app.domain.cardio

import org.junit.Assert.assertEquals
import org.junit.Test

class CardioPermissionPolicyTest {
    @Test fun `recording starts only through visible permission checked action`() {
        val ready = CardioStartPrerequisites(true, true, true, true, true)
        assertEquals(CardioStartBlocker.NONE, CardioPermissionPolicy.blocker(ready))
        assertEquals(CardioStartBlocker.APP_NOT_VISIBLE, CardioPermissionPolicy.blocker(ready.copy(appVisible = false)))
        assertEquals(CardioStartBlocker.PRECISE_LOCATION_REQUIRED, CardioPermissionPolicy.blocker(ready.copy(fineLocation = false)))
        assertEquals(CardioStartBlocker.LOCATION_PERMISSION_REQUIRED, CardioPermissionPolicy.blocker(ready.copy(fineLocation = false, coarseLocation = false)))
        assertEquals(CardioStartBlocker.LOCATION_SERVICES_DISABLED, CardioPermissionPolicy.blocker(ready.copy(locationEnabled = false)))
        assertEquals(CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE, CardioPermissionPolicy.blocker(ready.copy(playServicesAvailable = false)))
    }
}
