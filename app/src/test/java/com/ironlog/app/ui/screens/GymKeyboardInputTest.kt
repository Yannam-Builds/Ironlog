package com.ironlog.app.ui.screens

import com.ironlog.app.ui.screens.workout.*
import org.junit.Assert.*
import org.junit.Test

class GymKeyboardInputTest {
    @Test fun bothEffortSettingProvidesBothDraftControls() {
        assertEquals(listOf("RPE", "RIR"), gymEffortModes("both"))
        assertEquals(listOf("RPE"), gymEffortModes("RPE"))
        assertEquals(emptyList<String>(), gymEffortModes("off"))
    }
    @Test fun digitsDecimalAndBackspaceKeepAValidEditableNumber() {
        assertEquals("0.", gymNumberKey("", ".", true))
        assertEquals("12.5", gymNumberKey("12.", "5", true))
        assertEquals("12.5", gymNumberKey("12.5", ".", true))
        assertEquals("12", gymNumberKey("12", ".", false))
        assertEquals("", gymNumberKey("8", "⌫", false))
        assertEquals("3", gymNumberKey("0", "3", false))
    }
    @Test fun plateSteppersNeverProduceNegativeOrInvalidLoads() {
        assertEquals("0", stepGymLoad("1", -2.5))
        assertEquals("101.25", stepGymLoad("100", 1.25))
        assertEquals("wrong", stepGymLoad("wrong", 1.25))
        assertEquals("Infinity", stepGymLoad("Infinity", 1.25))
    }
}
