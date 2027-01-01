package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.training.WarmupPreset
import com.ironlog.app.domain.training.WarmupRounding
import com.ironlog.app.domain.training.WarmupStep
import com.ironlog.app.util.convertUnitToKg

internal fun warmupPresetFromDraft(steps: List<WarmupStep>, rounding: WarmupRounding, increment: String, weightUnit: String): WarmupPreset {
    require(steps.size in 1..12) { "Choose 1 to 12 warm-up steps." }
    require(steps.all { it.percent.isFinite() && it.percent > 0 && it.percent < 100 }) { "Each percentage must be above 0 and below 100." }
    require(steps.all { it.reps in 1..100 }) { "Reps must be between 1 and 100." }
    require(steps.zipWithNext().all { (a, b) -> a.percent < b.percent }) { "Increase the percentage at each step." }
    val displayIncrement = increment.trim().replace(',', '.').toDoubleOrNull()
    require(displayIncrement != null && displayIncrement.isFinite() && displayIncrement > 0) { "Enter a positive load increment." }
    val kg = convertUnitToKg(displayIncrement, weightUnit)
    require(kg.isFinite() && kg in 0.001..100.0) { "Load increment must be between 0.001 and 100 kg." }
    return WarmupPreset(steps, rounding, kg).validated()
}

internal fun adjustWarmupStep(steps: List<WarmupStep>, index: Int, percentDelta: Double = 0.0, repsDelta: Int = 0): List<WarmupStep>? {
    val step = steps.getOrNull(index) ?: return null
    val adjusted = steps.toMutableList().apply { this[index] = step.copy(percent = step.percent + percentDelta, reps = step.reps + repsDelta) }
    return adjusted.takeIf { runCatching { WarmupPreset(steps = it).validated() }.isSuccess }
}

internal fun appendWarmupStep(steps: List<WarmupStep>): List<WarmupStep>? {
    if (steps.size >= 12) return null
    val percent = steps.lastOrNull()?.percent?.let { (it + 100.0) / 2.0 } ?: 40.0
    val result = steps + WarmupStep(percent, steps.lastOrNull()?.reps ?: 8)
    return result.takeIf { runCatching { WarmupPreset(steps = it).validated() }.isSuccess }
}
