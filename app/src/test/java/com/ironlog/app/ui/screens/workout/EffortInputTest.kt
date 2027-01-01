package com.ironlog.app.ui.screens.workout

import com.ironlog.app.ui.components.isValidEffortInput
import com.ironlog.app.ui.components.effortChipValues
import com.ironlog.app.ui.components.parseSetEditValues
import org.junit.Assert.*
import org.junit.Test

class EffortInputTest {
    @Test fun `effort strips cover half step rpe and whole rir without dropping lower values`() {
        assertEquals(listOf(6.0, 6.5, 7.0, 7.5, 8.0, 8.5, 9.0, 9.5, 10.0), effortChipValues("RPE").take(9))
        assertEquals((2..20).map { it / 2.0 }.toSet(), effortChipValues("RPE").toSet())
        assertEquals((0..10).map { it.toDouble() }, effortChipValues("RIR"))
        assertTrue(effortChipValues("RPE").all { isValidEffortInput("RPE", it.toString()) })
    }
    @Test fun `edit parser keeps display units and rejects invalid values instead of recording zero`() {
        assertEquals(100.5 to 8.0, parseSetEditValues("100,5", "8"))
        assertEquals(0.0 to 30.0, parseSetEditValues("0", "30"))
        for ((weight, reps) in listOf("bad" to "8", "NaN" to "8", "100" to "Infinity", "100" to "0", "-1" to "8"))
            assertNull(parseSetEditValues(weight, reps))
    }
    @Test fun `rir accepts whole reps including zero and blank clears`() {
        for (value in listOf("", "0", "2", "10")) assertTrue(value, isValidEffortInput("RIR", value))
        for (value in listOf("-1", "2.5", "11", "NaN", "Infinity", "abc")) assertFalse(value, isValidEffortInput("RIR", value))
    }
    @Test fun `rpe accepts decimal effort within range and blank clears`() {
        for (value in listOf("", "1", "7.5", "7,5", "10")) assertTrue(value, isValidEffortInput("RPE", value))
        for (value in listOf("0", "-1", "10.1", "NaN", "Infinity", "abc")) assertFalse(value, isValidEffortInput("RPE", value))
    }
}
