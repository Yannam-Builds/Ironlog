package com.ironlog.app.ui.screens.recovery

import org.junit.Assert.*
import org.junit.Test

class RecoveryCircuitContentTest {
    @Test fun `gentle circuits preserve durable IDs without conditioning workouts`() {
        assertEquals(setOf("push_basic", "pull_basic", "core_basic", "fullbody_basic"), RECOVERY_CIRCUITS.map { it.id }.toSet())
        RECOVERY_CIRCUITS.forEach { circuit ->
            val text = circuit.exercises.joinToString(" ").lowercase()
            assertFalse(text.contains("pull-up")); assertFalse(text.contains("burpee")); assertFalse(text.contains("push-up"))
            assertTrue(circuit.instructions.startsWith("One easy round"))
        }
    }
}
