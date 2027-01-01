package com.ironlog.app.domain.intelligence

/** Anatomical presentation is separate from the six training/coaching buckets. */
val BODY_RECOVERY_GROUPS = linkedMapOf(
    "chest" to "Push", "upperChest" to "Push", "midChest" to "Push", "lowerChest" to "Push",
    "lats" to "Pull", "upperBack" to "Pull", "traps" to "Pull", "spinalErectors" to "Pull",
    "frontDelts" to "Shoulders", "sideDelts" to "Shoulders", "rearDelts" to "Shoulders",
    "biceps" to "Arms", "triceps" to "Arms", "forearms" to "Arms",
    "bicepsLong" to "Arms", "bicepsShort" to "Arms", "brachialis" to "Arms",
    "tricepsLong" to "Arms", "tricepsLateral" to "Arms", "tricepsMedial" to "Arms",
    "abs" to "Core", "upperAbs" to "Core", "lowerAbs" to "Core", "obliques" to "Core",
    "quads" to "Legs", "hamstrings" to "Legs", "glutes" to "Legs", "calves" to "Legs",
    "adductors" to "Legs", "abductors" to "Legs",
)
val RECOVERY_PAIN_REGIONS = (RECOVERY_REGIONS + BODY_RECOVERY_GROUPS.keys).distinct()

internal val FINE_MUSCLE_TO_BODY = FINE_MUSCLES.associateWith { it }

internal val BODY_MUSCLE_CHILDREN = mapOf(
    "chest" to setOf("upperChest", "midChest", "lowerChest"),
    "abs" to setOf("upperAbs", "lowerAbs"),
    "biceps" to setOf("bicepsLong", "bicepsShort"),
    "triceps" to setOf("tricepsLong", "tricepsLateral", "tricepsMedial"),
)

/** Aggregate modeled workload before decay, never percentages after decay. */
internal fun bodyRecoveryContributions(fine: Map<String, Double>): Map<String, Double> {
    val direct = foldContributions(fine, FINE_MUSCLE_TO_BODY)
    return direct.toMutableMap().apply {
        BODY_MUSCLE_CHILDREN.forEach { (parent, children) ->
            val childDose = children.sumOf { direct[it] ?: 0.0 }
            if (childDose > 0.0) this[parent] = (direct[parent] ?: 0.0) + childDose
        }
    }
}

/** Legacy restrictions remain conservative; a new individual flag never flags its sibling. */
fun bodyRecoveryPainRegions(flags: Set<String>): Set<String> {
    val direct = BODY_RECOVERY_GROUPS.filter { (key, group) -> key in flags || group in flags }.keys
    return direct + BODY_MUSCLE_CHILDREN.filterKeys { it in direct }.values.flatten()
}

internal fun coarseRecoveryPainRegions(flags: Set<String>): Set<String> =
    flags.filter { it in RECOVERY_REGIONS }.toSet() + flags.mapNotNull { BODY_RECOVERY_GROUPS[it] }
