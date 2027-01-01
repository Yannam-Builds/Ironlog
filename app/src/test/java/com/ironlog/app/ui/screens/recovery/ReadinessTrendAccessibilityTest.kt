package com.ironlog.app.ui.screens.recovery

import org.junit.Assert.*
import org.junit.Test

class ReadinessTrendAccessibilityTest {
    @Test fun missingEstimateAndRealZeroStayDistinct() {
        val description = readinessTrendDescription(listOf("2026-11-10" to null, "2026-11-11" to 0, "2026-11-12" to 85))
        assertTrue(description.contains("2026-11-10: No estimate"))
        assertTrue(description.contains("2026-11-11: 0 out of 100"))
        assertTrue(description.contains("2026-11-12: 85 out of 100"))
    }
}
