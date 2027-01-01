package com.ironlog.app.domain.intelligence

import com.ironlog.app.ui.model.HistoryExercise

/** Coaching reference sets, distinct from normalized fractional workload used for recovery.
 * Each coarse group receives at most one credit per performed set: primary 1, secondary 0.5.
 * Missing metadata uses the largest resolved exposure as primary; this is an estimate.
 */
internal object TrainingReferenceSetPolicy {
    fun credits(exercise: HistoryExercise): Map<String, Double> {
        val exposure = foldContributions(resolveContribution(exercise), FINE_MUSCLE_TO_RADAR)
        val primary = (exercise.primaryMuscles + listOfNotNull(exercise.primaryMuscle))
            .mapNotNull(::group).toSet().ifEmpty {
                exposure.maxByOrNull { it.value }?.key?.let { setOf(it) }.orEmpty()
            }
        val secondary = exercise.secondaryMuscles.mapNotNull(::group).toSet().ifEmpty {
            // Do not promote tiny incidental stabilizer contributions into reference sets.
            exposure.filterValues { it >= 0.10 }.keys - primary
        }
        return (primary + secondary).associateWith { if (it in primary) 1.0 else 0.5 }
    }

    private fun group(value: String): String? {
        FINE_MUSCLE_TO_RADAR.entries.firstOrNull { it.key.equals(value, true) }?.let { return it.value }
        val name = value.lowercase().replace(Regex("[^a-z]"), "")
        return when {
            name.contains("chest") || name.contains("pectoral") -> "Chest"
            name in setOf("back", "lats", "traps", "trapezius", "spinalerectors", "lowerback", "upperback") -> "Back"
            name.contains("shoulder") || name.contains("delt") -> "Shoulders"
            name.contains("bicep") || name.contains("tricep") || name in setOf("arms", "forearms", "brachialis") -> "Arms"
            name.contains("quad") || name.contains("hamstring") || name.contains("glute") ||
                name in setOf("legs", "calves", "calf", "adductors", "abductors") -> "Legs"
            name.contains("abs") || name in setOf("core", "abdominals", "obliques") -> "Core"
            else -> null
        }
    }
}
