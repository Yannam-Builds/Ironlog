package com.ironlog.app.ui.components

/** Most-used RPE values first; lower efforts remain available in the same strip. */
internal fun effortChipValues(label: String): List<Double> = if (label == "RIR")
    (0..10).map { it.toDouble() }
else (12..20).map { it / 2.0 } + (2..11).map { it / 2.0 }

/** Display units deliberately remain unchanged here; the persistence owner converts to kg. */
internal fun parseSetEditValues(weight: String, reps: String): Pair<Double, Double>? {
    val load = weight.trim().replace(',', '.').toDoubleOrNull() ?: return null
    val count = reps.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return if (load.isFinite() && load >= 0 && count.isFinite() && count > 0) load to count else null
}
