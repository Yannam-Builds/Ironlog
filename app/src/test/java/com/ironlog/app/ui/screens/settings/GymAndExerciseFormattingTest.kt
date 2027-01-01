package com.ironlog.app.ui.screens.settings

import org.junit.Assert.*
import org.junit.Test

class GymAndExerciseFormattingTest {
    @Test fun `gym summaries convert canonical kg and label pounds`() {
        assertEquals("44.09 lbs", formatGymWeight(20.0, "lbs"))
        assertEquals("20.0 kg", formatGymWeight(20.0, "kg"))
    }
    @Test fun `inventory actions tolerate round trip precision without merging different plates`() {
        assertTrue(samePlateWeight(20.0, 20.0005))
        assertFalse(samePlateWeight(20.0, 20.01))
        assertFalse(samePlateWeight(20.0, Double.NaN))
    }
    @Test fun `exact persisted plate identity wins over a nearby imported weight`() {
        val plates = listOf(PlateDto(20.0005, 2), PlateDto(20.0, 4))
        assertEquals(1, plateInventoryIndex(plates, 20.0))
        assertEquals(0, plateInventoryIndex(plates, 20.0004))
        assertEquals(-1, plateInventoryIndex(plates, 15.0))
    }
    @Test fun `copy names identify a custom copy without repeated suffixes`() {
        assertEquals("Bench (Custom)", customExerciseCopyName("Bench"))
        assertEquals("Bench (Custom)", customExerciseCopyName("Bench (Custom)"))
    }
}
