package com.ironlog.app.ui.screens.plans

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AiPlanImportSupportTest {
    @Test fun promptUsesCanonicalTrackingTypes() {
        val prompt = buildAiPlanPrompt(3, "Strength", "60", "No dedicated cardio needed.", "Barbell", "Catalog")
        val schemaLine = prompt.lineSequence().single { it.contains("\"trackingType\":") }
        assertTrue(schemaLine.contains("weight_reps | duration | duration_distance | duration_weight"))
        assertFalse(schemaLine.contains("reps_only"))
        assertFalse(schemaLine.contains("weight_duration"))
        assertTrue(prompt.contains("3-day-per-week"))
        assertTrue(prompt.contains("AVAILABLE EQUIPMENT: Barbell"))
        assertTrue(prompt.contains("Catalog"))
        assertTrue(prompt.contains("Do not add warmup exercises or warmup sets"))
    }

    @Test fun authoredWarmupFlagAndPrescriptionSurviveJsonParsingAndRematching() {
        val json = JSONObject().put("exerciseName", "Coach Bench Ramp").put("sets", 2)
            .put("reps", "5").put("restSeconds", 60).put("isWarmup", true)
            .put("notes", "Light then moderate").put("supersetGroup", JSONObject.NULL)
        val unresolved = parseAiPlanExercise(json, null)
        val resolved = parseAiPlanExercise(json, "new-bench")
        assertEquals(true, unresolved.isWarmup)
        assertEquals(unresolved.copy(exerciseId = "new-bench"), resolved)
        assertEquals(2, resolved.sets)
        assertEquals("5", resolved.reps)
        assertEquals("Light then moderate", resolved.notes)
        assertNull(resolved.supersetGroup)
    }

    @Test fun ordinaryJsonRowsDefaultToWorkingSets() {
        val row = parseAiPlanExercise(JSONObject().put("exerciseName", "Bench"), "bench")
        assertEquals(false, row.isWarmup)
        assertEquals(3, row.sets)
        assertEquals("10", row.reps)
    }
}
