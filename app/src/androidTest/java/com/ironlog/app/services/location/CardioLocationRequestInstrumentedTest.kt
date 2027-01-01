package com.ironlog.app.services.location

import androidx.test.platform.app.InstrumentationRegistry
import android.os.Build
import com.google.android.gms.location.Priority
import org.junit.Assert.*
import org.junit.Test

class CardioLocationRequestInstrumentedTest {
    @Test fun realFusedRequestUsesHighAccuracyOneHzWithoutHistoricalFixOrBatching() {
        check(InstrumentationRegistry.getInstrumentation().targetContext.packageName == "com.ironlogpro.app.debug")
        check(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val request = liveCardioLocationRequest(CardioLocationConfig())
        assertEquals(Priority.PRIORITY_HIGH_ACCURACY, request.priority)
        assertEquals(1000L, request.intervalMillis)
        assertEquals(1000L, request.minUpdateIntervalMillis)
        // Google normalizes a no-batch delay to at least the interval, so zero is not returned here.
        assertTrue(request.maxUpdateDelayMillis < 2 * request.intervalMillis)
        assertEquals(0L, request.maxUpdateAgeMillis)
        assertFalse(request.isWaitForAccurateLocation)
    }
}
