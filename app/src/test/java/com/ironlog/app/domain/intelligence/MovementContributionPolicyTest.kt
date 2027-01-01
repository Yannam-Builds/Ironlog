package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryExercise
import org.junit.Assert.*
import org.junit.Test

class MovementContributionPolicyTest {
    @Test fun specificMovementRulesBeatGenericPressRowSquatAndFly() {
        mapOf("Bulgarian split squat" to "lunge", "Dumbbell upright row" to "lateral_raise",
            "JM press" to "triceps_overhead", "Tate press" to "triceps_overhead",
            "French press" to "triceps_overhead", "Pallof press" to "plank",
            "Back extension" to "hinge", "Hyperextension" to "hinge", "Hip extension" to "hinge",
            "Reverse fly" to "rear_delt", "Cable rear delt fly" to "rear_delt").forEach { (name, family) ->
            assertEquals(name, family, detectFamily(name))
        }
    }

    @Test fun fallbackIsolationAndAnchorsDoNotCreditUnrelatedMuscles() {
        listOf("Leg extension", "Single leg extension").forEach { name ->
            assertEquals(mapOf("quads" to 1.0), resolveContribution(HistoryExercise(name = name)))
            assertEquals(mapOf("quads" to 1.0), resolveContribution(HistoryExercise(name = name, primaryMuscle = "quadriceps")))
        }
        listOf("Chest fly", "Reverse fly", "Cable rear delt fly").forEach { name ->
            assertFalse(name, resolveContribution(HistoryExercise(name = name)).keys.any { it.startsWith("biceps") })
        }
        listOf("Standing calf raise", "Seated calf raise", "Donkey calf raise").forEach { name ->
            assertFalse(name, resolveContribution(HistoryExercise(name = name)).containsKey("quads"))
        }
    }

    @Test fun persistedPerformedContributionsRemainAuthoritative() {
        assertEquals(mapOf("calves" to 1.0), resolveContribution(HistoryExercise(name = "Leg extension",
            muscleContributions = mapOf("calves" to 1.0))))
    }
}
