package com.ironlog.app.domain.training

import com.ironlog.app.ui.screens.settings.PlateDto
import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable enum class WarmupEquipment { BARBELL, DUMBBELL, MACHINE }
@Serializable enum class WarmupRounding { DOWN, NEAREST }
@Serializable data class WarmupStep(val percent: Double, val reps: Int)
@Serializable data class WarmupPreset(
    val steps: List<WarmupStep> = listOf(WarmupStep(40.0,8), WarmupStep(55.0,5), WarmupStep(70.0,3), WarmupStep(85.0,1)),
    val rounding: WarmupRounding = WarmupRounding.DOWN,
    val incrementKg: Double = 2.5,
) {
    fun validated(): WarmupPreset {
        require(steps.size in 1..12 && incrementKg.isFinite() && incrementKg in 0.001..100.0)
        require(steps.all { it.percent.isFinite() && it.percent > 0 && it.percent < 100 && it.reps in 1..100 })
        require(steps.zipWithNext().all { (a,b) -> b.percent > a.percent })
        return this
    }
}
data class WarmupTarget(val weightKg: Double, val reps: Int)

object WarmupPolicy {
    /** Regeneration replaces pending work; a performed load never becomes pending again. */
    fun pendingTargets(generated: List<WarmupTarget>, completedLoadsKg: List<Double>): List<WarmupTarget> =
        generated.filter { target -> completedLoadsKg.none { it.isFinite() && abs(it - target.weightKg) < 0.001 } }

    /** Inventory quantities are plates available on EACH SIDE, matching the existing plate calculator. */
    fun generate(workingWeightKg: Double, preset: WarmupPreset = WarmupPreset(), equipment: WarmupEquipment = WarmupEquipment.BARBELL,
        barWeightKg: Double = 20.0, plates: List<PlateDto> = emptyList()): List<WarmupTarget> {
        preset.validated()
        require(workingWeightKg.isFinite() && workingWeightKg >= 0)
        require(barWeightKg.isFinite() && barWeightKg >= 0)
        require(plates.size <= 100 && plates.all { it.weightKg.isFinite() && it.weightKg > 0 && it.quantity in 0..100 })
        if (workingWeightKg <= 0 || equipment == WarmupEquipment.BARBELL && workingWeightKg <= barWeightKg) return emptyList()
        val reachable = if (equipment == WarmupEquipment.BARBELL) reachable(workingWeightKg,barWeightKg,plates) else emptyList()
        val result = mutableListOf<WarmupTarget>()
        preset.steps.forEach { step ->
            val desired = workingWeightKg * (step.percent / 100.0)
            val weight = if (equipment == WarmupEquipment.BARBELL) {
                if (preset.rounding == WarmupRounding.NEAREST) reachable.minWithOrNull(compareBy<Double> { abs(it-desired) }.thenBy { it }) ?: barWeightKg
                else reachable.lastOrNull { it <= max(barWeightKg, desired) } ?: barWeightKg
            } else {
                val units = desired / preset.incrementKg
                (if (preset.rounding == WarmupRounding.DOWN) floor(units+1e-9) else round(units)) * preset.incrementKg
            }
            if (weight > 0 && weight < workingWeightKg-0.001 && weight > (result.lastOrNull()?.weightKg ?: -1.0)+0.001)
                result.add(WarmupTarget(weight,step.reps))
        }
        return result
    }
    /**
     * Bounded inventory knapsack. Grid costs round UP, so search compression can
     * omit close combinations but cannot invent a load or spend a plate twice.
     * Actual weights are retained separately, including converted pound plates.
     */
    private fun reachable(working: Double, bar: Double, plates: List<PlateDto>): List<Double> {
        val ceiling = (working - bar) / 2.0
        if (ceiling <= 0.0) return listOf(bar)
        val bundles = buildList {
            plates.forEach { plate ->
                // Avoid multiplying huge finite plate weights before checking fit.
                var remaining = minOf(plate.quantity, floor(ceiling / plate.weightKg).coerceAtMost(100.0).toInt())
                var bundle = 1
                while (remaining > 0) {
                    val count = minOf(bundle, remaining)
                    add(plate.weightKg * count)
                    remaining -= count
                    bundle *= 2
                }
            }
        }
        if (bundles.isEmpty()) return listOf(bar)
        // At most 32,769 doubles and four million transitions for any valid stock.
        val capacity = minOf(32_768, 4_000_000 / bundles.size).coerceAtLeast(1)
        val quantum = max(ceiling / capacity, Double.MIN_VALUE)
        val actual = DoubleArray(capacity + 1) { Double.NEGATIVE_INFINITY }
        actual[0] = 0.0
        bundles.forEach { load ->
            val cost = ceil(load / quantum).toInt().coerceAtLeast(1)
            if (cost <= capacity) {
                for (slot in capacity downTo cost) {
                    val previous = actual[slot - cost]
                    if (previous == Double.NEGATIVE_INFINITY) continue
                    val next = previous + load
                    if (next <= ceiling && next > actual[slot]) actual[slot] = next
                }
            }
        }
        return actual.asSequence().filter { it >= 0.0 }.map { bar + 2.0 * it }
            .filter { it < working - 0.001 }.distinct().sorted().toList()
    }
    fun equipment(name: String?): WarmupEquipment = when {
        name.orEmpty().contains("dumbbell",true) || name.orEmpty().contains("kettlebell",true) -> WarmupEquipment.DUMBBELL
        name.orEmpty().contains("barbell",true) || name.isNullOrBlank() -> WarmupEquipment.BARBELL
        else -> WarmupEquipment.MACHINE
    }
}
