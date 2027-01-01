package com.ironlog.app.ui.screens.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryVolumeDeltaTest {
    @Test
    fun `decreased volume keeps a minus sign in kilograms and pounds`() {
        assertEquals("-100 kg vs prev", formatHistoryVolumeDelta(-100.0, "kg"))
        assertEquals("-220 lb vs prev", formatHistoryVolumeDelta(-100.0, "lbs"))
    }

    @Test
    fun `increased and unchanged volume retain their explicit positive sign`() {
        assertEquals("+100 kg vs prev", formatHistoryVolumeDelta(100.0, "kg"))
        assertEquals("+0 kg vs prev", formatHistoryVolumeDelta(0.0, "kg"))
    }
}
